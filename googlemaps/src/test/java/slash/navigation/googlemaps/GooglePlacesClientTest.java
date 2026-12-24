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
import slash.navigation.common.NavigationPosition;
import slash.navigation.googlemaps.GoogleJsonClient.Response;
import slash.navigation.rest.exception.ServiceUnavailableException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
    public void failuresAreReported() {
        IOException malformed = assertThrows(IOException.class, () -> client(400, "{\"error\": {\"status\": \"INVALID_ARGUMENT\"}}").getPosition("ChIJinvented"));
        assertFalse(malformed instanceof ServiceUnavailableException);
        ServiceUnavailableException denied = assertThrows(ServiceUnavailableException.class, () -> client(403,
                "{\"error\": {\"message\": \"" + KEY + "\", \"status\": \"PERMISSION_DENIED\"}}").getPosition("ChIJinvented"));
        assertFalse(denied.toString().contains(KEY));
    }
}
