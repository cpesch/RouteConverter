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

import slash.navigation.common.BoundingBox;
import slash.navigation.common.NavigationPosition;
import slash.navigation.geocoding.CategorizedNavigationPosition;
import slash.navigation.geocoding.GeocodingResult;
import slash.navigation.geocoding.GeocodingService;
import slash.navigation.geocoding.PlaceService;

import javax.naming.ServiceUnavailableException;
import java.io.IOException;
import java.util.List;
import java.util.function.Supplier;

import static java.util.Collections.emptyList;
import static slash.common.io.Transfer.trim;

/**
 * Searches shops, restaurants, sights and other places with the Google Places API (New).
 *
 * @author Christian Pesch
 */

public class GooglePlacesService implements PlaceService {
    // Google requires that its places are shown with this source
    private static final String ATTRIBUTION = "Google Maps";

    private final GoogleApiClient apiClient;
    private final GooglePlacesClient placesClient;
    private final GeocodingService addressService;
    private final Supplier<BoundingBox> mapBoundingBox;

    public GooglePlacesService(Supplier<BoundingBox> mapBoundingBox) {
        this(new GoogleApiClient(), new GooglePlacesClient(), new GoogleGeocodingService(), mapBoundingBox);
    }

    GooglePlacesService(GoogleApiClient apiClient, GooglePlacesClient placesClient, GeocodingService addressService,
                        Supplier<BoundingBox> mapBoundingBox) {
        this.apiClient = apiClient;
        this.placesClient = placesClient;
        this.addressService = addressService;
        this.mapBoundingBox = mapBoundingBox;
    }

    public String getName() {
        return "Google Places";
    }

    public boolean isAvailable() {
        return apiClient.hasApiKey();
    }

    public List<GeocodingResult> searchPlaces(String address) throws IOException {
        String text = trim(address);
        if (text == null)
            return emptyList();
        checkApiKey();
        return asGeocodingResults(placesClient.searchPlaces(text, mapBoundingBox.get()));
    }

    public List<GeocodingResult> searchPlacesAlongRoute(String address, List<NavigationPosition> route) throws IOException {
        String text = trim(address);
        if (text == null)
            return emptyList();
        checkApiKey();
        return asGeocodingResults(placesClient.searchPlacesAlongRoute(text, route));
    }

    public NavigationPosition getPositionForPlace(String identifier) throws IOException {
        String placeId = GooglePlaceId.fromHexPair(identifier);
        return placeId != null && isAvailable() ? placesClient.getPosition(placeId) : null;
    }

    public String getNameAndAddressFor(NavigationPosition position) throws IOException, ServiceUnavailableException {
        checkApiKey();
        String place = placesClient.getNearbyPlace(position.getLongitude(), position.getLatitude());
        return place != null ? place : addressService.getAddressFor(position);
    }

    private void checkApiKey() throws IOException {
        if (!isAvailable())
            throw new slash.navigation.rest.exception.ServiceUnavailableException(getName(), "https://places.googleapis.com/", "no Google API key");
    }

    private static List<GeocodingResult> asGeocodingResults(List<CategorizedNavigationPosition> positions) {
        return positions.stream().map(position -> new GeocodingResult(position, ATTRIBUTION)).toList();
    }
}
