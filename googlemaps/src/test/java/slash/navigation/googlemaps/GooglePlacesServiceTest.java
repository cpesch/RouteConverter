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
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.geocoding.BaseGeocodingService;
import slash.navigation.geocoding.GeocodingResult;
import slash.navigation.googlemaps.GoogleJsonClient.Response;
import slash.navigation.rest.exception.ServiceUnavailableException;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GooglePlacesServiceTest {
    private final List<String> urls = new ArrayList<>();

    private GooglePlacesService service(boolean hasApiKey) {
        return service(hasApiKey, "{\"places\": [{\"displayName\": {\"text\": \"Cafe Alpha\"}, \"location\": {\"latitude\": 52.5, \"longitude\": 13.25}}],"
                + " \"location\": {\"latitude\": 48.5, \"longitude\": 2.25}}");
    }

    private GooglePlacesService service(boolean hasApiKey, String response) {
        GooglePlacesClient placesClient = new GooglePlacesClient(new GoogleJsonClient((url, apiKey, fieldMask, body) -> {
            urls.add(url);
            return new Response(200, response);
        }, apiType -> "invented"));
        return new GooglePlacesService(new GoogleApiClient(() -> hasApiKey), placesClient, new BaseGeocodingService() {
            public String getName() {
                return "Addresses";
            }

            public boolean isDownload() {
                return false;
            }

            public boolean isOverQueryLimit() {
                return false;
            }

            public List<GeocodingResult> getPositionsFor(String address) {
                throw new AssertionError("must not search with the Geocoding API");
            }

            public String getAddressFor(NavigationPosition position) {
                return "Beispielweg 1, Berlin";
            }
        }, () -> null);
    }

    @Test
    public void resultsNameGoogleMapsAsTheirSource() throws Exception {
        List<GeocodingResult> results = service(true).getPositionsFor("cafe");
        assertEquals(1, results.size());
        assertEquals("Google Maps", results.get(0).getGeocodingServiceName());
        assertEquals("Cafe Alpha", results.get(0).getPosition().getDescription());
    }

    @Test
    public void nothingIsRequestedWithoutTextOrKey() throws Exception {
        assertTrue(service(true).getPositionsFor("  ").isEmpty());
        assertThrows(ServiceUnavailableException.class, () -> service(false).getPositionsFor("cafe"));
        assertEquals(List.of(), urls);
    }

    @Test
    public void placeOfALinkIsLookedUpByItsPlaceId() throws Exception {
        NavigationPosition position = service(true).getPositionForPlace("0x6b12ae37b47f5b37:0x8eaddfcd1b32ca52");
        assertEquals(2.25, position.getLongitude());
        assertEquals(48.5, position.getLatitude());
        assertEquals(List.of("https://places.googleapis.com/v1/places/ChIJN1t_tDeuEmsRUsoyG83frY4"), urls);
    }

    @Test
    public void placeIsNotLookedUpWithoutKeyOrIdentifier() throws Exception {
        assertNull(service(false).getPositionForPlace("0x6b12ae37b47f5b37:0x8eaddfcd1b32ca52"));
        assertNull(service(true).getPositionForPlace("Cafe Alpha"));
        assertEquals(List.of(), urls);
    }

    @Test
    public void nameAndAddressOfANearbyPlace() throws Exception {
        NavigationPosition position = new SimpleNavigationPosition(13.25, 52.5);
        assertEquals("Cafe Alpha; Beispielweg 2, Berlin", service(true, "{\"places\": [{\"displayName\": {\"text\": \"Cafe Alpha\"}," +
                " \"formattedAddress\": \"Beispielweg 2, Berlin\"}]}").getNameAndAddressFor(position));
        assertEquals("Beispielweg 1, Berlin", service(true, "{}").getNameAndAddressFor(position));
        assertThrows(ServiceUnavailableException.class, () -> service(false).getNameAndAddressFor(position));
        assertEquals(2, urls.size());
    }

    @Test
    public void addressesDoNotComeFromThePlacesApi() throws Exception {
        assertEquals("Beispielweg 1, Berlin", service(true).getAddressFor(new SimpleNavigationPosition(13.25, 52.5)));
        assertEquals(List.of(), urls);
    }

    @Test
    public void isNotPartOfAutomatic() {
        assertFalse(service(true).isUsedByAutomatic());
    }
}
