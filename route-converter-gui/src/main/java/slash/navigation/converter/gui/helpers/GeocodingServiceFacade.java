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
import slash.navigation.geocoding.GeocodingService;
import slash.navigation.geocoding.PlaceService;
import slash.navigation.url.GoogleMapsPlace;

import javax.naming.ServiceUnavailableException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static slash.common.helpers.ExceptionHelper.getMessageWithCauses;

/**
 * Helps to convert addresses into geographic coordinates.
 *
 * @author Christian Pesch
 */

public class GeocodingServiceFacade {
    private static final Logger log = Logger.getLogger(GeocodingServiceFacade.class.getName());
    private static final String GEOCODING_SERVICE = "geocodingService-3.0"; // versioned preference

    private static final String PLACE_SERVICE_ENABLED = "placeServiceEnabled";

    private final Preferences preferences;
    private final List<GeocodingService> geocodingServices = new ArrayList<>();
    private GeocodingService preferredGeocodingService;
    private PlaceService placeService;
    private boolean loggedFailedWarning;

    public GeocodingServiceFacade() {
        this(Preferences.userNodeForPackage(GeocodingServiceFacade.class));
    }

    GeocodingServiceFacade(Preferences preferences) {
        this.preferences = preferences;
    }

    public void addGeocodingService(GeocodingService geocodingService) {
        GeocodingService previous = findGeocodingService(geocodingService.getName());
        if(previous != null) {
            geocodingServices.set(geocodingServices.indexOf(previous), geocodingService);
        } else {
            geocodingServices.add(geocodingService);
            log.info(format("Added geocoding service '%s'", geocodingService.getName()));
        }
    }

    public void setPreferredGeocodingService(GeocodingService preferredGeocodingService) {
        this.preferredGeocodingService = preferredGeocodingService;
    }

    public List<GeocodingService> getGeocodingServices() {
        return geocodingServices;
    }

    public GeocodingService findGeocodingService(String geocodingServiceName) {
        for (GeocodingService service : getGeocodingServices()) {
            if (geocodingServiceName.endsWith(service.getName()))
                return service;
        }
        return null;
    }

    public GeocodingService getGeocodingService() {
        String lookupServiceName = preferences.get(GEOCODING_SERVICE, preferredGeocodingService.getName());
        GeocodingService service = findGeocodingService(lookupServiceName);
        if (service != null)
            return service;

        if (!loggedFailedWarning) {
            log.warning(format("Failed to find geocoding service %s; using preferred %s", lookupServiceName, preferredGeocodingService.getName()));
            loggedFailedWarning = true;
        }
        return preferredGeocodingService;
    }

    public void setGeocodingService(GeocodingService service) {
        preferences.put(GEOCODING_SERVICE, service.getName());
    }

    public PlaceService getPlaceService() {
        return placeService;
    }

    public void setPlaceService(PlaceService placeService) {
        this.placeService = placeService;
    }

    public boolean isPlaceServiceEnabled() {
        return preferences.getBoolean(PLACE_SERVICE_ENABLED, false);
    }

    public void setPlaceServiceEnabled(boolean enabled) {
        preferences.putBoolean(PLACE_SERVICE_ENABLED, enabled);
    }

    /**
     * @return true if the user enabled the place service and it can be used
     */
    public boolean isUsingPlaceService() {
        return isPlaceServiceEnabled() && placeService != null && placeService.isAvailable();
    }

    private interface Search {
        List<GeocodingResult> run() throws IOException, ServiceUnavailableException;
    }

    public List<GeocodingResult> getPositionsFor(String address) throws IOException, ServiceUnavailableException {
        GeocodingService service = getGeocodingService();
        return search(address, service.getName(), () -> service.getPositionsFor(address));
    }

    /**
     * Searches with the place service if it is used, else with the selected geocoding service.
     */
    public List<GeocodingResult> searchPlaces(String text) throws IOException, ServiceUnavailableException {
        return isUsingPlaceService() ? search(text, placeService.getName(), () -> placeService.searchPlaces(text)) : getPositionsFor(text);
    }

    public List<GeocodingResult> searchPlacesAlongRoute(String text, List<NavigationPosition> route) throws IOException, ServiceUnavailableException {
        return search(text, placeService.getName(), () -> placeService.searchPlacesAlongRoute(text, route));
    }

    private List<GeocodingResult> search(String address, String serviceName, Search search) throws IOException, ServiceUnavailableException {
        long start = currentTimeMillis();
        try {
            List<GeocodingResult> results = search.run();
            log.info(format("Searched '%s' with %s: %d result(s) in %d ms", address, serviceName,
                    results != null ? results.size() : 0, currentTimeMillis() - start));
            return results;
        } catch (IOException | ServiceUnavailableException | RuntimeException e) {
            log.warning(format("Searching '%s' with %s failed after %d ms: %s", address, serviceName,
                    currentTimeMillis() - start, getMessageWithCauses(e)));
            throw e;
        }
    }

    public String getAddressFor(NavigationPosition position) throws IOException, ServiceUnavailableException {
        GeocodingService service = getGeocodingService();
        return service.getAddressFor(position);
    }

    public String getNameAndAddressFor(NavigationPosition position) throws IOException, ServiceUnavailableException {
        return isUsingPlaceService() ? placeService.getNameAndAddressFor(position) : getAddressFor(position);
    }

    public NavigationPosition getPositionFor(String address) throws IOException, ServiceUnavailableException {
        List<GeocodingResult> results = getPositionsFor(address);
        return results != null && !results.isEmpty() ? results.get(0).getPosition() : null;
    }

    /**
     * Looks up a place from a Google Maps link, whether the user enabled the place service or not.
     *
     * @return the position, or null if the place service does not know the place or is not available, so that the caller can search for its name
     */
    public NavigationPosition getPositionForPlace(GoogleMapsPlace place) {
        if (placeService == null)
            return null;
        try {
            return placeService.getPositionForPlace(place.identifier());
        } catch (IOException e) {
            log.warning(format("Looking up place %s with %s failed: %s", place.identifier(), placeService.getName(), getMessageWithCauses(e)));
            return null;
        }
    }
}
