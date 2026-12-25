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

package slash.navigation.converter.gui.helpers;

import slash.navigation.common.NavigationPosition;
import slash.navigation.geocoding.GeocodingResult;
import slash.navigation.geocoding.PlaceService;
import slash.navigation.geocoding.SimpleCategorizedNavigationPosition;

import java.io.IOException;
import java.util.List;

/**
 * A {@link PlaceService} that names every place after the request.
 */
class TestPlaceService implements PlaceService {
    private boolean available = true;

    void setAvailable(boolean available) {
        this.available = available;
    }

    public String getName() {
        return "Test Places";
    }

    public boolean isAvailable() {
        return available;
    }

    public List<GeocodingResult> searchPlaces(String text) {
        return List.of(result("place " + text));
    }

    public List<GeocodingResult> searchPlacesAlongRoute(String text, List<NavigationPosition> route) {
        return List.of(result("place " + text + " along " + route.size()));
    }

    public NavigationPosition getPositionForPlace(String identifier) throws IOException {
        return new SimpleCategorizedNavigationPosition(3.0, 4.0, null, identifier, null);
    }

    public String getNameAndAddressFor(NavigationPosition position) {
        return "Cafe Alpha; Beispielweg 2, Berlin";
    }

    private GeocodingResult result(String description) {
        return new GeocodingResult(new SimpleCategorizedNavigationPosition(1.0, 2.0, null, description, null), getName());
    }
}
