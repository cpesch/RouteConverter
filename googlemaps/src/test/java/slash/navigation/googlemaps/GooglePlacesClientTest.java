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

import org.junit.jupiter.api.Test;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.geocoding.SimpleCategorizedNavigationPosition;
import slash.navigation.googlemaps.GoogleJsonClient.Response;
import slash.navigation.rest.exception.ServiceUnavailableException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GooglePlacesClientTest {
    private static final String KEY = "secret-api-key";
    private final List<String> requests = new ArrayList<>();

    private GooglePlacesClient client(int statusCode, String response) {
        return new GooglePlacesClient(new GoogleJsonClient((url, apiKey, fieldMask, body) -> {
            requests.addAll(Arrays.asList(url, apiKey, fieldMask, body));
            return new Response(statusCode, response);
        }, apiType -> KEY));
    }

    @Test
    public void positionOfAPlace() throws IOException {
        NavigationPosition position = client(200, "{\"location\": {\"latitude\": 52.5, \"longitude\": 13.25}}").getPosition("ChIJinvented");

        assertEquals(52.5, position.getLatitude());
        assertEquals(13.25, position.getLongitude());
        assertEquals(Arrays.asList("https://places.googleapis.com/v1/places/ChIJinvented", KEY, "location", null), requests);
    }

    @Test
    public void omittedCoordinateIsZero() throws IOException {
        NavigationPosition position = client(200, "{\"location\": {\"longitude\": 13.25}}").getPosition("ChIJinvented");
        assertEquals(0.0, position.getLatitude());
        assertEquals(13.25, position.getLongitude());
    }

    @Test
    public void unknownPlaceHasNoPosition() throws IOException {
        assertNull(client(404, "{\"error\": {\"status\": \"NOT_FOUND\"}}").getPosition("ChIJinvented"));
        assertNull(client(200, "{}").getPosition("ChIJinvented"));
    }

    @Test
    public void placeIdCannotChangeTheRequest() throws IOException {
        client(200, "{}").getPosition("a/../b?key=1");
        assertEquals("https://places.googleapis.com/v1/places/a%2F..%2Fb%3Fkey%3D1", requests.get(0));
    }

    @Test
    public void searchedPlacesHaveNameAddressAndCategory() throws IOException {
        assertEquals(List.of(
                new SimpleCategorizedNavigationPosition(13.25, 52.5, null, "Cafe Alpha; Beispielweg 1, Berlin", "cafe"),
                new SimpleCategorizedNavigationPosition(13.5, 0.0, null, "Berlin, Germany", null)),
                client(200, "{\"places\": [" +
                        "{\"displayName\": {\"text\": \"Cafe Alpha\", \"languageCode\": \"de\"}, \"formattedAddress\": \"Beispielweg 1, Berlin\"," +
                        " \"location\": {\"latitude\": 52.5, \"longitude\": 13.25}, \"primaryType\": \"cafe\"}," +
                        "{\"displayName\": {\"text\": \"Berlin\"}, \"formattedAddress\": \"Berlin, Germany\", \"location\": {\"longitude\": 13.5}}," +
                        "{\"displayName\": {\"text\": \"Without location\"}}]}").searchPlaces("cafe", null));
        assertEquals(Arrays.asList("https://places.googleapis.com/v1/places:searchText", KEY,
                "places.displayName,places.formattedAddress,places.location,places.primaryType"), requests.subList(0, 3));
        assertTrue(requests.get(3).startsWith("{\"textQuery\":\"cafe\",\"pageSize\":10"), requests.get(3));
        assertFalse(requests.get(3).contains("locationBias"));
    }

    @Test
    public void nameIsOmittedOnlyIfTheAddressStartsWithItsWords() {
        assertEquals("Berlin, Germany", GooglePlacesClient.asDescription("Berlin", "Berlin, Germany"));
        assertEquals("Berlin", GooglePlacesClient.asDescription("Berlin", "Berlin"));
        assertEquals("Beispielweg 1, Berlin", GooglePlacesClient.asDescription("Beispielweg", "Beispielweg 1, Berlin"));
        assertEquals("Linden; Lindenstraße 5, Berlin", GooglePlacesClient.asDescription("Linden", "Lindenstraße 5, Berlin"));
    }

    @Test
    public void nearbyPlaceHasNameAndAddress() throws IOException {
        assertEquals("Cafe Alpha; Beispielweg 1, Berlin", client(200, "{\"places\": [{\"displayName\": {\"text\": \"Cafe Alpha\"}," +
                " \"formattedAddress\": \"Beispielweg 1, Berlin\"}]}").getNearbyPlace(13.25, 52.5));
        assertEquals(Arrays.asList("https://places.googleapis.com/v1/places:searchNearby", KEY,
                "places.displayName,places.formattedAddress"), requests.subList(0, 3));
        String body = requests.get(3);
        assertTrue(body.startsWith("{\"maxResultCount\":1,\"rankPreference\":\"DISTANCE\""), body);
        assertTrue(body.endsWith("\"locationRestriction\":{\"circle\":{\"center\":{\"latitude\":52.5,\"longitude\":13.25},\"radius\":20.0}}}"), body);
    }

    @Test
    public void nothingNearbyIsNoPlace() throws IOException {
        assertNull(client(200, "{}").getNearbyPlace(13.25, 52.5));
        assertNull(client(200, "{\"places\": []}").getNearbyPlace(13.25, 52.5));
    }

    @Test
    public void searchWithoutMatchesIsEmpty() throws IOException {
        assertTrue(client(200, "{}").searchPlaces("nothing", null).isEmpty());
    }

    private String locationBias(BoundingBox near) throws IOException {
        requests.clear();
        client(200, "{}").searchPlaces("cafe", near);
        String body = requests.get(3);
        int index = body.indexOf("\"locationBias\"");
        return index != -1 ? body.substring(index, body.length() - 1) : null;
    }

    @Test
    public void searchPrefersTheVisibleMap() throws IOException {
        assertEquals("\"locationBias\":{\"rectangle\":{\"low\":{\"latitude\":52.0,\"longitude\":13.0},\"high\":{\"latitude\":53.0,\"longitude\":14.0}}}",
                locationBias(new BoundingBox(14.0, 53.0, 13.0, 52.0)));
        assertEquals("\"locationBias\":{\"rectangle\":{\"low\":{\"latitude\":52.0,\"longitude\":170.0},\"high\":{\"latitude\":90.0,\"longitude\":180.0}}}",
                locationBias(new BoundingBox(190.0, 95.0, 170.0, 52.0)));
        assertNull(locationBias(new BoundingBox(180.0, 85.0, -180.0, -85.0)));
    }

    @Test
    public void norwegianIsNamedAsGoogleKnowsIt() {
        assertEquals("no", GooglePlacesClient.getLanguage(Locale.of("nb", "NO")));
        assertEquals("de", GooglePlacesClient.getLanguage(Locale.GERMANY));
    }

    @Test
    public void failuresAreReported() {
        IOException malformed = assertThrows(IOException.class, () -> client(400, "{\"error\": {\"status\": \"INVALID_ARGUMENT\"}}").getPosition("ChIJinvented"));
        assertFalse(malformed instanceof ServiceUnavailableException);
        ServiceUnavailableException denied = assertThrows(ServiceUnavailableException.class, () -> client(403,
                "{\"error\": {\"message\": \"" + KEY + "\", \"status\": \"PERMISSION_DENIED\"}}").getPosition("ChIJinvented"));
        assertFalse(denied.toString().contains(KEY));
    }

    @Test
    public void searchAlongRouteSendsThePolylineOnly() throws IOException {
        List<NavigationPosition> route = List.of(new SimpleNavigationPosition(-120.2, 38.5), new SimpleNavigationPosition(-120.95, 40.7));
        assertEquals(1, client(200, "{\"places\": [{\"displayName\": {\"text\": \"Cafe Alpha\"}," +
                " \"location\": {\"latitude\": 39.5, \"longitude\": -120.5}}]}").searchPlacesAlongRoute("cafe", route).size());
        String body = requests.get(3);
        assertTrue(body.startsWith("{\"textQuery\":\"cafe\",\"pageSize\":20"), body);
        assertTrue(body.endsWith("\"searchAlongRouteParameters\":{\"polyline\":{\"encodedPolyline\":\"_p~iF~ps|U_ulLnnqC\"}}}"), body);
        assertFalse(body.contains("locationBias"), body);
        assertEquals("places.displayName,places.formattedAddress,places.location,places.primaryType", requests.get(2));
    }
}
