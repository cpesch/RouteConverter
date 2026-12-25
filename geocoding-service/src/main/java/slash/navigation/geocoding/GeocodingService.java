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
 * Interface for a service that translates addresses into geographic coordinates
 * and a geographic coordinate to an address.
 *
 * @author Christian Pesch
 */

public interface GeocodingService {
    String getName();
    boolean isDownload();
    boolean isOverQueryLimit();

    /**
     * @return false if the service is only used when the user selects it, for example since each request costs money
     */
    default boolean isUsedByAutomatic() {
        return true;
    }

    /**
     * Retrieves a list of {@link GeocodingResult}s for a given address.
     * @param address the address to geocode
     * @return a list of {@link GeocodingResult}s for the given address
     * @throws ServiceUnavailableException if the service is overloaded
     * @throws IOException if the request fails
     */
    List<GeocodingResult> getPositionsFor(String address) throws IOException, ServiceUnavailableException;

    /**
     * @return true if {@link #getPositionsAlongRoute} prefers places close to the route
     */
    default boolean isSearchingAlongRoute() {
        return false;
    }

    /**
     * Retrieves a list of {@link GeocodingResult}s close to a route.
     * @param address the name or category of the places to search
     * @param route the positions of the route, all with coordinates
     * @return a list of {@link GeocodingResult}s, in no particular order
     * @throws ServiceUnavailableException if the service is overloaded
     * @throws IOException if the request fails
     */
    default List<GeocodingResult> getPositionsAlongRoute(String address, List<NavigationPosition> route) throws IOException, ServiceUnavailableException {
        return getPositionsFor(address);
    }

    /**
     * Retrieves the {@link NavigationPosition} of a place in Google Maps.
     * @param identifier the identifier from a Google Maps link, for example 0x47a84e373f035901:0x421b15a26b4a0b0
     * @return the {@link NavigationPosition} of the place or null if the service does not know it or cannot look up places
     * @throws IOException if the request fails
     */
    default NavigationPosition getPositionForPlace(String identifier) throws IOException {
        return null;
    }

    /**
     * Retrieves an address for a given {@link NavigationPosition}.
     * @param position the {@link NavigationPosition} to reverse geocode the address
     * @return an address for the given {@link NavigationPosition}
     * @throws ServiceUnavailableException if the service is overloaded
     * @throws IOException if the request fails
     */
    String getAddressFor(NavigationPosition position) throws IOException, ServiceUnavailableException;

    /**
     * Retrieves the name of the place at a given {@link NavigationPosition} and its address, if the user asks for it.
     * @param position the {@link NavigationPosition} to look up
     * @return "name; address" or only the address if the service does not know a place there or does not know names
     * @throws ServiceUnavailableException if the service is overloaded
     * @throws IOException if the request fails
     */
    default String getNameAndAddressFor(NavigationPosition position) throws IOException, ServiceUnavailableException {
        return getAddressFor(position);
    }
}
