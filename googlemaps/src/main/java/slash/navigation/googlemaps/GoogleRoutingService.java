/*
    This file is part of RouteConverter.

    RouteConverter is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    RouteConverter is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with RouteConverter; if not, write to the Free Software
    Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA  02110-1301  USA

    Copyright (C) 2007 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.googlemaps;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.DistanceAndTime;
import slash.navigation.common.LongitudeAndLatitude;
import slash.navigation.common.MapDescriptor;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.routing.BaseRoutingService;
import slash.navigation.routing.DownloadFuture;
import slash.navigation.routing.RoutingResult;
import slash.navigation.routing.TravelMode;
import slash.navigation.routing.TravelRestrictions;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static java.util.Arrays.asList;
import static java.util.Locale.ROOT;
import static slash.navigation.common.Bearing.calculateBearing;
import static slash.navigation.routing.RoutingResult.Validity.Invalid;
import static slash.navigation.routing.RoutingResult.Validity.PointNotFound;
import static slash.navigation.routing.RoutingResult.Validity.Valid;

/**
 * Encapsulates REST access to the Google Routes and Roads APIs. Used as
 * last resort, after BRouter and GraphHopper -- registered but not
 * preferred; see RouteConverter#initializeRoutingServices().
 *
 * @author Christian Pesch
 */

public class GoogleRoutingService extends BaseRoutingService {
    private static final Logger log = Logger.getLogger(GoogleRoutingService.class.getName());
    private static final TravelMode CAR = new TravelMode("car");
    private static final TravelMode BIKE = new TravelMode("bike");
    private static final TravelMode FOOT = new TravelMode("foot");
    private static final List<TravelMode> TRAVEL_MODES = asList(BIKE, CAR, FOOT);
    private static final String ROUTES_URL = "https://routes.googleapis.com/directions/v2:computeRoutes";
    private static final String ROADS_URL = "https://roads.googleapis.com/v1/nearestRoads?points=";
    // the limit of BRouter and GraphHopper
    private static final double MAXIMUM_SNAP_DISTANCE = 100.0;
    // these fields, no traffic and no intermediate waypoints keep the request in Google's cheapest price category
    private static final String FIELD_MASK = "routes.distanceMeters,routes.duration,routes.polyline.encodedPolyline";

    private static final int MAXIMUM_CACHED_RESULTS = 100;

    // the map calculates a route again when only a description changes, for example since the address
    // of a new position has been found; without this Google would charge the same request twice
    private final Map<ObjectNode, RoutingResult> results = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        protected boolean removeEldestEntry(Map.Entry<ObjectNode, RoutingResult> eldest) {
            return size() > MAXIMUM_CACHED_RESULTS;
        }
    });
    private final GoogleApiClient apiClient;
    private final GoogleJsonClient jsonClient;

    public GoogleRoutingService() {
        this(new GoogleApiClient(), new GoogleJsonClient());
    }

    GoogleRoutingService(GoogleApiClient apiClient, GoogleJsonClient jsonClient) {
        this.apiClient = apiClient;
        this.jsonClient = jsonClient;
    }

    public String getName() {
        return "Google";
    }

    public boolean isInitialized() {
        return true;
    }

    public boolean isDownload() {
        return false;
    }

    public List<TravelMode> getAvailableTravelModes() {
        return TRAVEL_MODES;
    }

    public TravelRestrictions getAvailableTravelRestrictions() {
        // Google Routes API can avoid tolls, highways and ferries, but not
        // bridges or tunnels specifically
        return new TravelRestrictions(false, true, true, true, false);
    }

    public TravelMode getPreferredTravelMode() {
        return CAR;
    }

    public String getPath() {
        throw new UnsupportedOperationException();
    }

    public void setPath(String path) {
        throw new UnsupportedOperationException();
    }

    ObjectNode createRequest(NavigationPosition from, NavigationPosition to,
                             TravelMode travelMode, TravelRestrictions travelRestrictions) {
        ObjectNode request = JsonNodeFactory.instance.objectNode();
        request.set("origin", createWaypoint(from));
        request.set("destination", createWaypoint(to));
        String googleTravelMode = toGoogleTravelMode(travelMode);
        request.put("travelMode", googleTravelMode);
        // the default is an overview, which cuts corners on long routes
        request.put("polylineQuality", "HIGH_QUALITY");
        // Google knows these restrictions for motorized vehicles only
        if (travelRestrictions != null && googleTravelMode.equals("DRIVE")) {
            ObjectNode modifiers = request.putObject("routeModifiers");
            modifiers.put("avoidTolls", travelRestrictions.avoidTolls());
            modifiers.put("avoidHighways", travelRestrictions.avoidMotorways());
            modifiers.put("avoidFerries", travelRestrictions.avoidFerries());
        }
        return request;
    }

    private ObjectNode createWaypoint(NavigationPosition position) {
        ObjectNode waypoint = JsonNodeFactory.instance.objectNode();
        waypoint.putObject("location").putObject("latLng").
                put("latitude", position.getLatitude()).
                put("longitude", position.getLongitude());
        return waypoint;
    }

    private String toGoogleTravelMode(TravelMode travelMode) {
        if (travelMode == null)
            return "DRIVE";
        if (travelMode.name().equals(BIKE.name()))
            return "BICYCLE";
        if (travelMode.name().equals(FOOT.name()))
            return "WALK";
        return "DRIVE";
    }

    public RoutingResult getRouteBetween(NavigationPosition from, NavigationPosition to,
                                          TravelMode travelMode, TravelRestrictions travelRestrictions) {
        if (!apiClient.hasApiKey()) {
            log.warning("Cannot route with Google: no API key");
            return new RoutingResult(null, null, Invalid);
        }

        ObjectNode request = createRequest(from, to, travelMode, travelRestrictions);
        RoutingResult cached = results.get(request);
        if (cached != null)
            return cached;

        log.info("Getting route between " + from + " and " + to);
        try {
            fireRouting(0);
            RoutingResult result = extractRouteResult(jsonClient.post("routes", ROUTES_URL, FIELD_MASK, request));
            results.put(request, result);
            return result;
        } catch (IOException | IllegalArgumentException e) {
            log.severe("Error getting route between " + from + " and " + to + ": " + e);
        }
        return new RoutingResult(null, null, Invalid);
    }

    private RoutingResult extractRouteResult(JsonNode response) {
        // without a route the response is an empty object
        JsonNode route = response.path("routes").path(0);
        List<NavigationPosition> positions = EncodedPolyline.decode(route.path("polyline").path("encodedPolyline").asText(""));
        if (positions.isEmpty())
            return new RoutingResult(null, null, PointNotFound);

        // Google omits fields that are 0
        double distance = route.path("distanceMeters").asDouble(0.0);
        return new RoutingResult(positions, new DistanceAndTime(distance, parseDuration(route.path("duration").asText("0s"))), Valid);
    }

    // seconds with up to nine fractional digits, for example "165s"
    private long parseDuration(String duration) {
        if (!duration.endsWith("s"))
            throw new IllegalArgumentException("Malformed duration " + duration);
        return Math.round(Double.parseDouble(duration.substring(0, duration.length() - 1)) * 1000.0);
    }

    /**
     * Snaps for cars only: the Roads API does not know travel modes, so it could pull a position off a cycleway or
     * footpath onto the adjacent road.
     */
    public NavigationPosition getSnapToRoadPosition(NavigationPosition position, TravelMode travelMode) {
        if (!apiClient.hasApiKey() || !position.hasCoordinates() || !toGoogleTravelMode(travelMode).equals("DRIVE"))
            return null;

        try {
            // Double#toString may use the scientific notation
            String url = ROADS_URL + String.format(ROOT, "%.7f,%.7f", position.getLatitude(), position.getLongitude());
            NavigationPosition snapPosition = extractNearestPosition(position, jsonClient.get("roads", url, null));
            log.info("Found snapping position " + snapPosition + " for " + position);
            return snapPosition;
        } catch (IOException e) {
            log.severe("Snapping position " + position + " failed: " + e);
        }
        return null;
    }

    // Google may return several roads for a position, in no documented order
    private NavigationPosition extractNearestPosition(NavigationPosition position, JsonNode response) {
        NavigationPosition nearest = null;
        double nearestDistance = MAXIMUM_SNAP_DISTANCE;
        for (JsonNode snappedPoint : response.path("snappedPoints")) {
            JsonNode location = snappedPoint.path("location");
            // Google omits fields that are 0
            NavigationPosition candidate = new SimpleNavigationPosition(location.path("longitude").asDouble(0.0),
                    location.path("latitude").asDouble(0.0));
            double distance = calculateBearing(position.getLongitude(), position.getLatitude(),
                    candidate.getLongitude(), candidate.getLatitude()).getDistance();
            if (distance < nearestDistance) {
                nearest = candidate;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    public DownloadFuture downloadRoutingDataFor(String mapIdentifier, List<LongitudeAndLatitude> longitudeAndLatitudes) {
        throw new UnsupportedOperationException();
    }

    public long calculateRemainingDownloadSize(List<MapDescriptor> mapDescriptors) {
        throw new UnsupportedOperationException();
    }

    public void downloadRoutingData(List<MapDescriptor> mapDescriptors) {
        throw new UnsupportedOperationException();
    }

    // a remote API call, not downloadable data -- there is no coverage to report and nothing
    // to be "available" locally, see isDownload(). The empty map also makes the
    // isRoutingDataAvailable() default answer false.
    public Map<BoundingBox, Boolean> getCoverageTiles(BoundingBox area) {
        return Collections.emptyMap();
    }
}
