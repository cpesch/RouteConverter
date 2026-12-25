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
import slash.navigation.geocoding.BaseGeocodingService;
import slash.navigation.geocoding.GeocodingResult;
import slash.navigation.geocoding.GeocodingService;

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

public class GooglePlacesService extends BaseGeocodingService {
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

    public boolean isDownload() {
        return false;
    }

    public boolean isOverQueryLimit() {
        return addressService.isOverQueryLimit();
    }

    // a search costs the owner of the API key several times as much as one with the Geocoding API
    public boolean isUsedByAutomatic() {
        return false;
    }

    public List<GeocodingResult> getPositionsFor(String address) throws IOException {
        String text = trim(address);
        if (text == null)
            return emptyList();
        checkApiKey();
        return asGeocodingResults(placesClient.searchPlaces(text, mapBoundingBox.get()), ATTRIBUTION);
    }

    public boolean isSearchingAlongRoute() {
        return true;
    }

    public List<GeocodingResult> getPositionsAlongRoute(String address, List<NavigationPosition> route) throws IOException {
        String text = trim(address);
        if (text == null)
            return emptyList();
        checkApiKey();
        return asGeocodingResults(placesClient.searchPlacesAlongRoute(text, route), ATTRIBUTION);
    }

    public NavigationPosition getPositionForPlace(String identifier) throws IOException {
        String placeId = GooglePlaceId.fromHexPair(identifier);
        return placeId != null && apiClient.hasApiKey() ? placesClient.getPosition(placeId) : null;
    }

    private void checkApiKey() throws IOException {
        if (!apiClient.hasApiKey())
            throw new slash.navigation.rest.exception.ServiceUnavailableException(getName(), "https://places.googleapis.com/", "no Google API key");
    }

    public String getNameAndAddressFor(NavigationPosition position) throws IOException, ServiceUnavailableException {
        checkApiKey();
        String place = placesClient.getNearbyPlace(position.getLongitude(), position.getLatitude());
        return place != null ? place : getAddressFor(position);
    }

    // the Places API would name the closest shop, and RouteConverter asks for every position that is inserted
    public String getAddressFor(NavigationPosition position) throws IOException, ServiceUnavailableException {
        return addressService.getAddressFor(position);
    }
}
