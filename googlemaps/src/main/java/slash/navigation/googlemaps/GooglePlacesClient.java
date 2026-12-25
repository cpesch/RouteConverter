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
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.geocoding.CategorizedNavigationPosition;
import slash.navigation.geocoding.SimpleCategorizedNavigationPosition;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.nio.charset.StandardCharsets.UTF_8;
import static slash.common.io.Transfer.trim;

/**
 * Encapsulates REST access to the Google Places API (New).
 *
 * @author Christian Pesch
 */

class GooglePlacesClient {
    private static final String PLACES_URL = "https://places.googleapis.com/v1/places/";
    private static final String SEARCH_TEXT_URL = "https://places.googleapis.com/v1/places:searchText";
    private static final String SEARCH_FIELD_MASK = "places.displayName,places.formattedAddress,places.location,places.primaryType";
    private static final int MAXIMUM_SEARCH_RESULTS = 10;
    // the most that Google returns for one request
    private static final int MAXIMUM_ALONG_ROUTE_RESULTS = 20;
    private static final String SEARCH_NEARBY_URL = "https://places.googleapis.com/v1/places:searchNearby";
    private static final String NEARBY_FIELD_MASK = "places.displayName,places.formattedAddress";
    // farther away, a house would often get the name of the shop next door
    private static final double NEARBY_RADIUS_METERS = 20.0;
    // names would put the request into a more expensive price category
    private static final String LOCATION_FIELD_MASK = "location";

    private final GoogleJsonClient jsonClient;

    GooglePlacesClient() {
        this(new GoogleJsonClient());
    }

    GooglePlacesClient(GoogleJsonClient jsonClient) {
        this.jsonClient = jsonClient;
    }

    /**
     * @return the position of the place, or null if Google does not know the place (any more)
     * @throws IOException if the request fails, also since Google considers the place id malformed
     */
    NavigationPosition getPosition(String placeId) throws IOException {
        JsonNode location;
        try {
            location = jsonClient.get("places", PLACES_URL + URLEncoder.encode(placeId, UTF_8), LOCATION_FIELD_MASK).path("location");
        } catch (FileNotFoundException e) {
            return null;
        }
        return location.isObject() ? new SimpleNavigationPosition(getLongitude(location), getLatitude(location)) : null;
    }

    /**
     * Searches places by name, category or address.
     *
     * @param near the area whose places are preferred, or null if there is none
     */
    List<CategorizedNavigationPosition> searchPlaces(String text, BoundingBox near) throws IOException {
        ObjectNode request = createSearchRequest(text, MAXIMUM_SEARCH_RESULTS);
        addLocationBias(request, near);
        return searchPlaces(request);
    }

    /**
     * Searches places by name or category that are a small detour from the given route.
     *
     * @param route the positions of the route, all with coordinates
     */
    List<CategorizedNavigationPosition> searchPlacesAlongRoute(String text, List<? extends NavigationPosition> route) throws IOException {
        ObjectNode request = createSearchRequest(text, MAXIMUM_ALONG_ROUTE_RESULTS);
        request.putObject("searchAlongRouteParameters").putObject("polyline").put("encodedPolyline", EncodedPolyline.encode(route));
        return searchPlaces(request);
    }

    private static ObjectNode createSearchRequest(String text, int maximumResults) {
        ObjectNode request = JsonNodeFactory.instance.objectNode();
        request.put("textQuery", text);
        request.put("pageSize", maximumResults);
        addLanguage(request);
        return request;
    }

    private List<CategorizedNavigationPosition> searchPlaces(ObjectNode request) throws IOException {
        List<CategorizedNavigationPosition> result = new ArrayList<>();
        for (JsonNode place : jsonClient.post("places", SEARCH_TEXT_URL, SEARCH_FIELD_MASK, request).path("places")) {
            JsonNode location = place.path("location");
            if (location.isObject())
                result.add(new SimpleCategorizedNavigationPosition(getLongitude(location), getLatitude(location), null,
                        asDescription(getText(place.path("displayName").path("text")), getText(place.path("formattedAddress"))),
                        getText(place.path("primaryType"))));
        }
        return result;
    }

    /**
     * @return name and address of the closest place, or null if there is none within a few meters
     */
    String getNearbyPlace(double longitude, double latitude) throws IOException {
        ObjectNode request = JsonNodeFactory.instance.objectNode();
        request.put("maxResultCount", 1);
        request.put("rankPreference", "DISTANCE");
        addLanguage(request);
        ObjectNode circle = request.putObject("locationRestriction").putObject("circle");
        circle.putObject("center").put("latitude", latitude).put("longitude", longitude);
        circle.put("radius", NEARBY_RADIUS_METERS);

        JsonNode place = jsonClient.post("places", SEARCH_NEARBY_URL, NEARBY_FIELD_MASK, request).path("places").path(0);
        return asDescription(getText(place.path("displayName").path("text")), getText(place.path("formattedAddress")));
    }

    private static void addLanguage(ObjectNode request) {
        String language = getLanguage(Locale.getDefault());
        if (!language.isEmpty())
            request.put("languageCode", language);
    }

    // Google rejects unknown languages and lists Norwegian as "no" only
    static String getLanguage(Locale locale) {
        String language = locale.getLanguage();
        return language.equals("nb") || language.equals("nn") ? "no" : language;
    }

    private static void addLocationBias(ObjectNode request, BoundingBox near) {
        if (near == null || !near.southWest().hasCoordinates() || !near.northEast().hasCoordinates())
            return;
        // a map that is zoomed out reaches beyond the poles and the date line, which Google rejects
        double west = max(near.southWest().getLongitude(), -180.0), east = min(near.northEast().getLongitude(), 180.0);
        double south = max(near.southWest().getLatitude(), -90.0), north = min(near.northEast().getLatitude(), 90.0);
        // Google rejects empty areas and those wider than 180 degrees, which would not narrow the search anyway
        if (west > east || south > north || east - west > 180.0)
            return;
        ObjectNode rectangle = request.putObject("locationBias").putObject("rectangle");
        rectangle.putObject("low").put("latitude", south).put("longitude", west);
        rectangle.putObject("high").put("latitude", north).put("longitude", east);
    }

    // RouteConverter descriptions are "name; address"; the address of a town or street already starts with its name
    static String asDescription(String name, String address) {
        if (name == null || address == null)
            return name != null ? name : address;
        return startsWithWords(address, name) ? address : name + "; " + address;
    }

    // "Linden" is no part of "Lindenstraße 5"
    private static boolean startsWithWords(String text, String words) {
        return text.startsWith(words) &&
                (text.length() == words.length() || !Character.isLetterOrDigit(text.codePointAt(words.length())));
    }

    private static String getText(JsonNode node) {
        return node.isTextual() ? trim(node.asText()) : null;
    }

    // Google omits fields that are 0
    private static double getLongitude(JsonNode location) {
        return location.path("longitude").asDouble(0.0);
    }

    private static double getLatitude(JsonNode location) {
        return location.path("latitude").asDouble(0.0);
    }
}
