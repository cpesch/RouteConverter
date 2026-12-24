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
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URLEncoder;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Encapsulates REST access to the Google Places API (New).
 *
 * @author Christian Pesch
 */

class GooglePlacesClient {
    private static final String PLACES_URL = "https://places.googleapis.com/v1/places/";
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
        if (!location.isObject())
            return null;
        // Google omits fields that are 0
        return new SimpleNavigationPosition(location.path("longitude").asDouble(0.0), location.path("latitude").asDouble(0.0));
    }
}
