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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.geocoding.BaseGeocodingService;
import slash.navigation.geocoding.CategorizedNavigationPosition;
import slash.navigation.geocoding.GeocodingResult;
import slash.navigation.geocoding.GeocodingService;
import slash.navigation.geocoding.SimpleCategorizedNavigationPosition;
import slash.common.prefs.InMemoryPreferences;
import slash.navigation.url.GoogleMapsPlace;

import javax.naming.ServiceUnavailableException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GeocodingServiceFacadeTest {
    private Preferences preferences;

    @BeforeEach
    public void setUp() {
        preferences = new InMemoryPreferences();
    }

    @Test
    public void returnsResultsAnnotatedWithTheirServiceName() throws IOException, ServiceUnavailableException {
        GeocodingServiceFacade facade = new GeocodingServiceFacade(preferences);
        GeocodingService nominatim = new TestGeocodingService("Nominatim", singletonPositions("one"));
        GeocodingService photon = new TestGeocodingService("Photon", singletonPositions("two"));
        facade.addGeocodingService(nominatim);
        facade.addGeocodingService(photon);
        facade.setPreferredGeocodingService(nominatim);
        facade.setGeocodingService(nominatim);

        List<GeocodingResult> results = facade.getPositionsFor("Berlin");

        assertEquals(1, results.size());
        assertEquals("Nominatim", results.get(0).getGeocodingServiceName());
        assertEquals("one", results.get(0).getPosition().getDescription());
    }

    @Test
    public void automaticQueriesAllGeocodingServices() throws IOException, ServiceUnavailableException {
        GeocodingServiceFacade facade = new GeocodingServiceFacade(preferences);
        AutomaticGeocodingService automatic = new AutomaticGeocodingService(facade);
        GeocodingService geonames = new TestGeocodingService("GeoNames", singletonPositions("geonames"));
        GeocodingService nominatim = new TestGeocodingService("Nominatim", singletonPositions("nominatim"));
        GeocodingService photon = new TestGeocodingService("Photon", singletonPositions("photon"));
        facade.addGeocodingService(automatic);
        facade.addGeocodingService(geonames);
        facade.addGeocodingService(nominatim);
        facade.addGeocodingService(photon);
        facade.setPreferredGeocodingService(automatic);
        facade.setGeocodingService(automatic);

        List<GeocodingResult> results = facade.getPositionsFor("Berlin");

        assertEquals(3, results.size());
        assertEquals("Nominatim", results.get(0).getGeocodingServiceName());
        assertEquals("Photon", results.get(1).getGeocodingServiceName());
        assertEquals("GeoNames", results.get(2).getGeocodingServiceName());
    }

    @Test
    public void returnsNullWhenNoGeocodingServiceReturnsResults() throws IOException, ServiceUnavailableException {
        GeocodingServiceFacade facade = new GeocodingServiceFacade(preferences);
        GeocodingService nominatim = new TestGeocodingService("Nominatim", null);
        facade.addGeocodingService(nominatim);
        facade.setPreferredGeocodingService(nominatim);
        facade.setGeocodingService(nominatim);

        List<GeocodingResult> results = facade.getPositionsFor("Nowhere");

        assertNull(results);
    }

    @Test
    public void getPositionForReturnsFirstResultFromSelectedService() throws IOException, ServiceUnavailableException {
        GeocodingServiceFacade facade = new GeocodingServiceFacade(preferences);
        GeocodingService nominatim = new TestGeocodingService("Nominatim", singletonPositions("one"));
        GeocodingService photon = new TestGeocodingService("Photon", singletonPositions("two"));
        facade.addGeocodingService(nominatim);
        facade.addGeocodingService(photon);
        facade.setPreferredGeocodingService(nominatim);
        facade.setGeocodingService(nominatim);

        NavigationPosition position = facade.getPositionFor("Berlin");

        assertEquals("one", position.getDescription());
    }

    @Test
    public void logsEverySearchWithServiceAndResultCount() throws IOException, ServiceUnavailableException {
        GeocodingServiceFacade facade = new GeocodingServiceFacade(preferences);
        AutomaticGeocodingService automatic = new AutomaticGeocodingService(facade);
        facade.addGeocodingService(automatic);
        facade.addGeocodingService(new TestGeocodingService("Nominatim", singletonPositions("nominatim")));
        facade.addGeocodingService(new TestGeocodingService("Photon", null));
        facade.setPreferredGeocodingService(automatic);
        facade.setGeocodingService(automatic);

        List<String> messages = recordLogs(() -> facade.getPositionsFor("Wien"));

        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Used Nominatim to retrieve 1 position(s) for Wien in ")), messages.toString());
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Used Photon to retrieve 0 position(s) for Wien in ")), messages.toString());
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Searched 'Wien' with Automatic: 1 result(s) in ")), messages.toString());
    }

    @Test
    public void logsFailedSearches() {
        GeocodingServiceFacade facade = new GeocodingServiceFacade(preferences);
        GeocodingService failing = new TestGeocodingService("Nominatim", null) {
            public List<GeocodingResult> getPositionsFor(String address) throws IOException {
                throw new IOException("Read timed out");
            }
        };
        facade.addGeocodingService(failing);
        facade.setPreferredGeocodingService(failing);
        facade.setGeocodingService(failing);

        List<String> messages = recordLogs(() -> assertThrows(IOException.class, () -> facade.getPositionsFor("Wien")));

        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Searching 'Wien' with Nominatim failed after ") &&
                m.endsWith("IOException: Read timed out")), messages.toString());
    }

    @Test
    public void logsSkippedServicesOverQueryLimit() throws IOException, ServiceUnavailableException {
        GeocodingServiceFacade facade = new GeocodingServiceFacade(preferences);
        AutomaticGeocodingService automatic = new AutomaticGeocodingService(facade);
        GeocodingService overLimit = new TestGeocodingService("GeoNames", singletonPositions("geonames")) {
            public boolean isOverQueryLimit() {
                return true;
            }
        };
        facade.addGeocodingService(automatic);
        facade.addGeocodingService(overLimit);
        facade.setPreferredGeocodingService(automatic);
        facade.setGeocodingService(automatic);

        List<String> messages = recordLogs(() -> facade.getPositionsFor("Wien"));

        assertTrue(messages.stream().anyMatch(m -> m.equals("Skipped GeoNames for Wien: over query limit")), messages.toString());
    }

    private GeocodingServiceFacade facadeWithPlaceService(TestPlaceService placeService) {
        GeocodingServiceFacade facade = new GeocodingServiceFacade(preferences);
        GeocodingService nominatim = new TestGeocodingService("Nominatim", singletonPositions("address"));
        facade.addGeocodingService(nominatim);
        facade.setPreferredGeocodingService(nominatim);
        facade.setPlaceService(placeService);
        return facade;
    }

    private static String firstDescription(List<GeocodingResult> results) {
        return results.get(0).getPosition().getDescription();
    }

    @Test
    public void placeServiceIsOffByDefault() throws IOException, ServiceUnavailableException {
        GeocodingServiceFacade facade = facadeWithPlaceService(new TestPlaceService());

        assertFalse(facade.isUsingPlaceService());
        assertEquals("address", firstDescription(facade.searchPlaces("Cafe")));
        assertEquals("address of 1.0", facade.getNameAndAddressFor(new SimpleNavigationPosition(1.0, 2.0)));
    }

    @Test
    public void enabledPlaceServiceSupplementsTheGeocodingService() throws IOException, ServiceUnavailableException {
        GeocodingServiceFacade facade = facadeWithPlaceService(new TestPlaceService());
        facade.setPlaceServiceEnabled(true);
        NavigationPosition position = new SimpleNavigationPosition(1.0, 2.0);

        assertTrue(facade.isUsingPlaceService());
        assertEquals("place Cafe", firstDescription(facade.searchPlaces("Cafe")));
        assertEquals("place Cafe along 2", firstDescription(facade.searchPlacesAlongRoute("Cafe", List.of(position, position))));
        assertEquals("Cafe Alpha; Beispielweg 2, Berlin", facade.getNameAndAddressFor(position));
        // completing coordinates by name and addresses of new positions stay with the selected geocoding service
        assertEquals("address", facade.getPositionFor("Cafe").getDescription());
        assertEquals("address of 1.0", facade.getAddressFor(position));
        assertEquals(List.of("Nominatim"), facade.getGeocodingServices().stream().map(GeocodingService::getName).toList());
    }

    @Test
    public void unavailablePlaceServiceIsNotUsedButStaysEnabled() throws IOException, ServiceUnavailableException {
        TestPlaceService placeService = new TestPlaceService();
        GeocodingServiceFacade facade = facadeWithPlaceService(placeService);
        facade.setPlaceServiceEnabled(true);
        placeService.setAvailable(false);

        assertFalse(facade.isUsingPlaceService());
        assertTrue(facade.isPlaceServiceEnabled());
        assertEquals("address", firstDescription(facade.searchPlaces("Cafe")));
    }

    @Test
    public void placeOfALinkIsLookedUpEvenIfThePlaceServiceIsOff() {
        assertEquals(3.0, facadeWithPlaceService(new TestPlaceService()).getPositionForPlace(new GoogleMapsPlace("0x1:0x2")).getLongitude());
        assertNull(facadeWithPlaceService(null).getPositionForPlace(new GoogleMapsPlace("0x1:0x2")));
    }

    @Test
    public void formerlySelectedGooglePlacesFallsBackToThePreferredService() {
        preferences.put("geocodingService-3.0", "Google Places");
        GeocodingServiceFacade facade = facadeWithPlaceService(new TestPlaceService());
        facade.addGeocodingService(new TestGeocodingService("Google", null));

        assertEquals("Nominatim", facade.getGeocodingService().getName());
    }

    private interface LoggedCall {
        void run() throws Exception;
    }

    private static List<String> recordLogs(LoggedCall call) {
        List<String> messages = new ArrayList<>();
        Handler handler = new Handler() {
            public void publish(LogRecord record) {
                messages.add(record.getMessage());
            }

            public void flush() {
            }

            public void close() {
            }
        };
        Logger[] loggers = {Logger.getLogger(GeocodingServiceFacade.class.getName()), Logger.getLogger(AutomaticGeocodingService.class.getName())};
        for (Logger logger : loggers)
            logger.addHandler(handler);
        try {
            call.run();
        } catch (Exception e) {
            throw new AssertionError(e);
        } finally {
            for (Logger logger : loggers)
                logger.removeHandler(handler);
        }
        return messages;
    }

    private List<CategorizedNavigationPosition> singletonPositions(String description) {
        List<CategorizedNavigationPosition> positions = new ArrayList<>();
        positions.add(new SimpleCategorizedNavigationPosition(1.0, 2.0, null, description, null));
        return positions;
    }

    private static class TestGeocodingService extends BaseGeocodingService {
        private final String name;
        private final List<CategorizedNavigationPosition> positions;

        private TestGeocodingService(String name, List<CategorizedNavigationPosition> positions) {
            this.name = name;
            this.positions = positions;
        }

        public String getName() {
            return name;
        }

        public boolean isDownload() {
            return false;
        }

        public boolean isOverQueryLimit() {
            return false;
        }

        public List<GeocodingResult> getPositionsFor(String address) throws IOException {
            return asGeocodingResults(positions);
        }

        public String getAddressFor(NavigationPosition position) {
            return "address of " + position.getLongitude();
        }
    }
}

