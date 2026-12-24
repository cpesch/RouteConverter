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
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.googlemaps.GoogleJsonClient.Response;
import slash.navigation.googlemaps.GoogleJsonClient.Transport;
import slash.navigation.rest.exception.ServiceUnavailableException;
import slash.navigation.routing.RoutingResult;
import slash.navigation.routing.TravelMode;
import slash.navigation.routing.TravelRestrictions;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static slash.navigation.routing.RoutingResult.Validity.*;

public class GoogleRoutingServiceTest {
    private static final NavigationPosition FROM = new SimpleNavigationPosition(-120.2, 38.5);
    private static final NavigationPosition TO = new SimpleNavigationPosition(-126.453, 43.252);
    private static final TravelRestrictions NO_FERRIES = new TravelRestrictions(false, true, false, false, false);
    private static final String KEY = "secret-api-key";

    private final List<String> requests = new ArrayList<>();

    private GoogleRoutingService service(Transport transport) {
        return new GoogleRoutingService(new GoogleApiClient(() -> true), new GoogleJsonClient(transport, apiType -> KEY));
    }

    private GoogleRoutingService service(int statusCode, String response) {
        return service((url, apiKey, fieldMask, body) -> {
            requests.addAll(Arrays.asList(url, apiKey, fieldMask, body));
            return new Response(statusCode, response);
        });
    }

    private RoutingResult route(GoogleRoutingService service, String travelMode) {
        return service.getRouteBetween(FROM, TO, new TravelMode(travelMode), NO_FERRIES);
    }

    @Test
    public void routeFollowsThePolyline() {
        RoutingResult result = route(service(200, """
                {"routes": [{"distanceMeters": 772, "duration": "165.5s",
                             "polyline": {"encodedPolyline": "_p~iF~ps|U_ulLnnqC_mqNvxq`@"}}]}"""), "car");

        assertEquals(Valid, result.validity());
        assertEquals(3, result.positions().size());
        assertEquals(40.7, result.positions().get(1).getLatitude(), 1E-9);
        assertEquals(772.0, result.distanceAndTime().distance());
        assertEquals(165500L, result.distanceAndTime().timeInMillis());
    }

    @Test
    public void requestCarriesTheKeyAsHeaderOnly() throws IOException {
        route(service(200, "{}"), "car");

        assertEquals("https://routes.googleapis.com/directions/v2:computeRoutes", requests.get(0));
        assertEquals(KEY, requests.get(1));
        assertEquals("routes.distanceMeters,routes.duration,routes.polyline.encodedPolyline", requests.get(2));
        assertFalse(requests.get(3).contains(KEY));

        JsonNode expected = new ObjectMapper().readTree("""
                {"origin": {"location": {"latLng": {"latitude": 38.5, "longitude": -120.2}}},
                 "destination": {"location": {"latLng": {"latitude": 43.252, "longitude": -126.453}}},
                 "travelMode": "DRIVE", "polylineQuality": "HIGH_QUALITY",
                 "routeModifiers": {"avoidTolls": false, "avoidHighways": false, "avoidFerries": true}}""");
        assertEquals(expected, new ObjectMapper().readTree(requests.get(3)));
    }

    @Test
    public void bikeAndFootAreSentWithoutRestrictions() {
        GoogleRoutingService service = service(200, "{}");
        assertEquals("BICYCLE", service.createRequest(FROM, TO, new TravelMode("bike"), NO_FERRIES).path("travelMode").asText());
        assertEquals("WALK", service.createRequest(FROM, TO, new TravelMode("foot"), NO_FERRIES).path("travelMode").asText());
        assertFalse(service.createRequest(FROM, TO, new TravelMode("foot"), NO_FERRIES).has("routeModifiers"));
        assertEquals("DRIVE", service.createRequest(FROM, TO, null, null).path("travelMode").asText());
    }

    @Test
    public void missingRouteIsPointNotFound() {
        assertEquals(PointNotFound, route(service(200, "{}"), "car").validity());
        assertEquals(PointNotFound, route(service(200, "{\"routes\": []}"), "car").validity());
    }

    @Test
    public void failuresAreInvalid() {
        assertEquals(Invalid, route(service(500, "<html>"), "car").validity());
        assertEquals(Invalid, route(service(200, "no json"), "car").validity());
        assertEquals(Invalid, route(service(200, "{\"routes\": [{\"polyline\": {\"encodedPolyline\": \"_p~\"}}]}"), "car").validity());
        assertEquals(Invalid, route(service((url, apiKey, fieldMask, body) -> {
            throw new IOException("connect timed out");
        }), "car").validity());
    }

    @Test
    public void noRequestWithoutApiKey() {
        GoogleRoutingService service = new GoogleRoutingService(new GoogleApiClient(() -> false),
                new GoogleJsonClient((url, apiKey, fieldMask, body) -> fail("must not be called"), apiType -> null));
        assertEquals(Invalid, route(service, "car").validity());
    }

    @Test
    public void rejectedKeyAndQuotaAreServiceUnavailableWithoutTheKey() {
        String message = "\"message\": \"Consumer 'api_key:" + KEY + "' is unknown\"";
        assertUnavailable(400, "{\"error\": {" + message + ", \"status\": \"INVALID_ARGUMENT\", \"details\": [{\"reason\": \"API_KEY_INVALID\"}]}}", "API_KEY_INVALID");
        assertUnavailable(403, "{\"error\": {" + message + ", \"status\": \"PERMISSION_DENIED\"}}", "PERMISSION_DENIED");
        assertUnavailable(429, "", "HTTP 429");
    }

    private void assertUnavailable(int statusCode, String response, String reason) {
        GoogleJsonClient client = new GoogleJsonClient((url, apiKey, fieldMask, body) -> new Response(statusCode, response), apiType -> KEY);
        ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class,
                () -> client.post("routes", "https://example.org", "routes", new ObjectMapper().createObjectNode()));
        assertTrue(e.toString().contains(reason), e.toString());
        assertFalse(e.toString().contains(KEY), e.toString());
    }

    @Test
    public void malformedRequestIsNotAKeyProblem() {
        GoogleJsonClient client = new GoogleJsonClient((url, apiKey, fieldMask, body) ->
                new Response(400, "{\"error\": {\"status\": \"INVALID_ARGUMENT\"}}"), apiType -> KEY);
        IOException e = assertThrows(IOException.class,
                () -> client.post("routes", "https://example.org", "routes", new ObjectMapper().createObjectNode()));
        assertFalse(e instanceof ServiceUnavailableException);
    }

    private NavigationPosition snap(GoogleRoutingService service, String travelMode) {
        return service.getSnapToRoadPosition(new SimpleNavigationPosition(13.405, 52.52), new TravelMode(travelMode));
    }

    private static String snappedPoint(double latitude, double longitude) {
        return "{\"location\": {\"latitude\": " + latitude + ", \"longitude\": " + longitude + "}, \"placeId\": \"invented\"}";
    }

    @Test
    public void snapsToTheNearestRoad() {
        NavigationPosition position = snap(service(200, "{\"snappedPoints\": [" + snappedPoint(52.5205, 13.405) + "," +
                snappedPoint(52.5201, 13.4051) + "," + snappedPoint(52.5196, 13.405) + "]}"), "car");

        assertEquals(52.5201, position.getLatitude());
        assertEquals(13.4051, position.getLongitude());
        // a GET request with the key as header only
        assertEquals(Arrays.asList("https://roads.googleapis.com/v1/nearestRoads?points=52.5200000,13.4050000", KEY, null, null), requests);
    }

    @Test
    public void doesNotSnapToFarOrMissingRoads() {
        // about 222 meters away
        assertNull(snap(service(200, "{\"snappedPoints\": [" + snappedPoint(52.522, 13.405) + "]}"), "car"));
        assertNull(snap(service(200, "{}"), "car"));
    }

    @Test
    public void doesNotSnapIfGoogleFails() {
        assertNull(snap(service(403, "{\"error\": {\"status\": \"PERMISSION_DENIED\"}}"), "car"));
        assertNull(snap(service(500, "<html>"), "car"));
    }

    @Test
    public void snapSendsNoRequestForBikeFootAndMissingCoordinates() {
        GoogleRoutingService service = service(200, "{\"snappedPoints\": [" + snappedPoint(52.5201, 13.4051) + "]}");
        assertNull(snap(service, "bike"));
        assertNull(snap(service, "foot"));
        assertNull(service.getSnapToRoadPosition(new SimpleNavigationPosition(null, null), new TravelMode("car")));
        assertTrue(requests.isEmpty());
    }

    @Test
    public void snapSendsCoordinatesWithoutScientificNotation() {
        service(200, "{}").getSnapToRoadPosition(new SimpleNavigationPosition(0.00001, -0.00002), null);
        assertEquals("https://roads.googleapis.com/v1/nearestRoads?points=-0.0000200,0.0000100", requests.get(0));
    }

    @Test
    public void sameRouteIsRequestedOnce() {
        GoogleRoutingService service = service(200, """
                {"routes": [{"distanceMeters": 772, "polyline": {"encodedPolyline": "_p~iF~ps|U_ulLnnqC"}}]}""");

        RoutingResult first = route(service, "car");
        assertEquals(Valid, first.validity());
        // new position objects with the same coordinates, as after a changed description
        assertEquals(first, service.getRouteBetween(new SimpleNavigationPosition(-120.2, 38.5),
                new SimpleNavigationPosition(-126.453, 43.252), new TravelMode("car"), NO_FERRIES));
        assertEquals(4, requests.size());

        // another travel mode, direction and restriction are other routes
        route(service, "bike");
        service.getRouteBetween(TO, FROM, new TravelMode("car"), NO_FERRIES);
        service.getRouteBetween(FROM, TO, new TravelMode("car"), new TravelRestrictions(false, false, false, false, false));
        assertEquals(16, requests.size());
    }

    @Test
    public void failedRequestIsRepeated() {
        GoogleRoutingService service = service(500, "<html>");
        route(service, "car");
        route(service, "car");
        assertEquals(8, requests.size());
    }
}
