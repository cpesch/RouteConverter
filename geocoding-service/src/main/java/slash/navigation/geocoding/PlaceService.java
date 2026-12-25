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

package slash.navigation.geocoding;

import slash.navigation.common.NavigationPosition;

import javax.naming.ServiceUnavailableException;
import java.io.IOException;
import java.util.List;

/**
 * Interface for a service that knows shops, restaurants, sights and other places by name.
 * It supplements the {@link GeocodingService}s and is only used if the user enables it, since requests may cost money.
 *
 * @author Christian Pesch
 */

public interface PlaceService {
    String getName();

    /**
     * @return true if the service can be used, for example since the user entered an API key
     */
    boolean isAvailable();

    /**
     * Searches places by name or category.
     * @param text the name or category of the places to search
     * @return a list of {@link GeocodingResult}s
     * @throws ServiceUnavailableException if the service is overloaded
     * @throws IOException if the request fails
     */
    List<GeocodingResult> searchPlaces(String text) throws IOException, ServiceUnavailableException;

    /**
     * Searches places close to a route by name or category.
     * @param text the name or category of the places to search
     * @param route the positions of the route, all with coordinates
     * @return a list of {@link GeocodingResult}s, in no particular order
     * @throws ServiceUnavailableException if the service is overloaded
     * @throws IOException if the request fails
     */
    List<GeocodingResult> searchPlacesAlongRoute(String text, List<NavigationPosition> route) throws IOException, ServiceUnavailableException;

    /**
     * Retrieves the {@link NavigationPosition} of a place in Google Maps.
     * @param identifier the identifier from a Google Maps link, for example 0x47a84e373f035901:0x421b15a26b4a0b0
     * @return the {@link NavigationPosition} of the place or null if the service does not know it or is not available
     * @throws IOException if the request fails
     */
    NavigationPosition getPositionForPlace(String identifier) throws IOException;

    /**
     * Retrieves the name of the place at a given {@link NavigationPosition} and its address.
     * @param position the {@link NavigationPosition} to look up
     * @return "name; address" or only the address if the service does not know a place there
     * @throws ServiceUnavailableException if the service is overloaded
     * @throws IOException if the request fails
     */
    String getNameAndAddressFor(NavigationPosition position) throws IOException, ServiceUnavailableException;
}
