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
import slash.common.prefs.InMemoryPreferences;
import slash.common.type.CompactCalendar;
import slash.navigation.base.BaseRoute;
import slash.navigation.base.Wgs84Position;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.converter.gui.models.PositionsModelImpl;
import slash.navigation.geocoding.BaseGeocodingService;
import slash.navigation.geocoding.GeocodingResult;
import slash.navigation.geocoding.GeocodingService;
import slash.navigation.geocoding.SimpleCategorizedNavigationPosition;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;
import slash.navigation.url.GoogleMapsPlace;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.common.TestCase.calendar;

public class PositionAugmenterTest {
    private final PositionAugmenter augmenter = new PositionAugmenter(null, null, null, null, null);
    private final GpxPosition a = new GpxPosition(null, null, null, null, null, null);
    private final GpxPosition b = new GpxPosition(null, null, null, null, null, null);
    private final GpxPosition c = new GpxPosition(null, null, null, null, null, null);
    private final GpxPosition d = new GpxPosition(null, null, null, null, null, null);
    private final GpxPosition e = new GpxPosition(null, null, null, null, null, null);
    private final BaseRoute route = new GpxRoute(new Gpx11Format(), null, null, null, asList(a, b, c, d, e));
    private final PositionsModelImpl model = new PositionsModelImpl(null);

    @BeforeEach
    public void setUp() {
        model.setRoute(route);
    }

    @Test
    public void testFindPredecessorWithTimeSelectAll() {
        a.setTime(calendar(2017, 8, 15, 12, 0, 0));
        e.setTime(calendar(2017, 8, 15, 13, 0, 0));

        assertEquals(0, augmenter.findPredecessorWithTime(model, 0));
        assertEquals(0, augmenter.findPredecessorWithTime(model, 1));
        assertEquals(0, augmenter.findPredecessorWithTime(model, 2));
        assertEquals(0, augmenter.findPredecessorWithTime(model, 3));
        assertEquals(4, augmenter.findPredecessorWithTime(model, 4));
    }

    @Test
    public void testFindSuccessorWithTimeSelectAll() {
        a.setTime(calendar(2017, 8, 15, 12, 0, 0));
        e.setTime(calendar(2017, 8, 15, 13, 0, 0));

        assertEquals(0, augmenter.findSuccessorWithTime(model, 0));
        assertEquals(4, augmenter.findSuccessorWithTime(model, 1));
        assertEquals(4, augmenter.findSuccessorWithTime(model, 2));
        assertEquals(4, augmenter.findSuccessorWithTime(model, 3));
        assertEquals(4, augmenter.findSuccessorWithTime(model, 4));
    }

    @Test
    public void testFindPredecessorWithTimeNotFirstAndLast() {
        b.setTime(calendar(2017, 8, 15, 12, 0, 0));
        d.setTime(calendar(2017, 8, 15, 13, 0, 0));

        assertEquals(-1, augmenter.findPredecessorWithTime(model, 0));
        assertEquals(1, augmenter.findPredecessorWithTime(model, 1));
        assertEquals(1, augmenter.findPredecessorWithTime(model, 2));
        assertEquals(3, augmenter.findPredecessorWithTime(model, 3));
        assertEquals(3, augmenter.findPredecessorWithTime(model, 4));
    }

    @Test
    public void testFindSuccessorWithTimeNotFirstAndLast() {
        b.setTime(calendar(2017, 8, 15, 12, 0, 0));
        d.setTime(calendar(2017, 8, 15, 13, 0, 0));

        assertEquals(1, augmenter.findSuccessorWithTime(model, 0));
        assertEquals(1, augmenter.findSuccessorWithTime(model, 1));
        assertEquals(3, augmenter.findSuccessorWithTime(model, 2));
        assertEquals(3, augmenter.findSuccessorWithTime(model, 3));
        assertEquals(-1, augmenter.findSuccessorWithTime(model, 4));
    }

    private void setLongitudes(double... longitudes) {
        for (int i = 0; i < longitudes.length; i++) {
            model.getPosition(i).setLongitude(longitudes[i]);
            model.getPosition(i).setLatitude(0.0);
        }
    }

    private void assertTime(CompactCalendar expected, CompactCalendar actual) {
        assertEquals(expected.getTimeInMillis(), actual.getTimeInMillis(), 10);
    }

    @Test
    public void testInterpolateTimesOfInsertedPositionsBetweenNearestTimes() {
        // legs of different length: c is at a quarter of the distance but at half of the time
        setLongitudes(0.0, 0.05, 0.1, 0.25, 0.4);
        a.setTime(calendar(2017, 8, 15, 10, 0, 0));
        c.setTime(calendar(2017, 8, 15, 11, 0, 0));
        e.setTime(calendar(2017, 8, 15, 12, 0, 0));

        Map<NavigationPosition, CompactCalendar> times = augmenter.interpolateTimes(model, new int[]{1, 3});

        assertEquals(2, times.size());
        assertTime(calendar(2017, 8, 15, 10, 30, 0), times.get(b));
        assertTime(calendar(2017, 8, 15, 11, 30, 0), times.get(d));
    }

    @Test
    public void testInterpolateTimesKeepsExistingTimes() {
        setLongitudes(0.0, 0.05, 0.1, 0.25, 0.4);
        a.setTime(calendar(2017, 8, 15, 10, 0, 0));
        c.setTime(calendar(2017, 8, 15, 11, 0, 0));
        e.setTime(calendar(2017, 8, 15, 12, 0, 0));

        Map<NavigationPosition, CompactCalendar> times = augmenter.interpolateTimes(model, new int[]{0, 1, 2, 3, 4});

        assertEquals(2, times.size());
        assertTime(calendar(2017, 8, 15, 10, 30, 0), times.get(b));
        assertTime(calendar(2017, 8, 15, 11, 30, 0), times.get(d));
    }

    @Test
    public void testInterpolateTimesIsProportionalToDistance() {
        setLongitudes(0.0, 0.1, 0.2, 0.3, 0.4);
        a.setTime(calendar(2017, 8, 15, 10, 0, 0));
        e.setTime(calendar(2017, 8, 15, 12, 0, 0));

        Map<NavigationPosition, CompactCalendar> times = augmenter.interpolateTimes(model, new int[]{1, 2, 3});

        assertTime(calendar(2017, 8, 15, 10, 30, 0), times.get(b));
        assertTime(calendar(2017, 8, 15, 11, 0, 0), times.get(c));
        assertTime(calendar(2017, 8, 15, 11, 30, 0), times.get(d));
    }

    @Test
    public void testInterpolateTimesAtSamePlaceAsNeighbours() {
        // routing results start and end at the positions they connect
        setLongitudes(0.0, 0.0, 0.2, 0.4, 0.4);
        a.setTime(calendar(2017, 8, 15, 10, 0, 0));
        e.setTime(calendar(2017, 8, 15, 12, 0, 0));

        Map<NavigationPosition, CompactCalendar> times = augmenter.interpolateTimes(model, new int[]{1, 2, 3});

        assertTime(calendar(2017, 8, 15, 10, 0, 0), times.get(b));
        assertTime(calendar(2017, 8, 15, 11, 0, 0), times.get(c));
        assertTime(calendar(2017, 8, 15, 12, 0, 0), times.get(d));
    }

    @Test
    public void testInterpolateTimesWithoutDistance() {
        setLongitudes(0.1, 0.1, 0.1, 0.1, 0.1);
        a.setTime(calendar(2017, 8, 15, 10, 0, 0));
        e.setTime(calendar(2017, 8, 15, 12, 0, 0));

        assertTime(calendar(2017, 8, 15, 10, 0, 0), augmenter.interpolateTimes(model, new int[]{2}).get(c));
    }

    @Test
    public void testInterpolateTimesSkipsPositionsWithoutTimeOnBothSides() {
        setLongitudes(0.0, 0.1, 0.2, 0.3, 0.4);
        b.setTime(calendar(2017, 8, 15, 10, 0, 0));
        d.setTime(calendar(2017, 8, 15, 12, 0, 0));

        Map<NavigationPosition, CompactCalendar> times = augmenter.interpolateTimes(model, new int[]{0, 1, 2, 3, 4});

        assertEquals(1, times.size());
        assertTime(calendar(2017, 8, 15, 11, 0, 0), times.get(c));
    }

    @Test
    public void testDescribePositionWithDescription() {
        a.setDescription("Summit");

        assertEquals("1: Summit", augmenter.describePosition(0, a));
    }

    @Test
    public void testDescribePositionWithoutDescription() {
        assertEquals("3", augmenter.describePosition(2, b));
    }

    @Test
    public void testIsElevationLookupSkippedForFailedLookup() {
        GpxPosition withCoordinates = new GpxPosition(1.0, 2.0, null, null, null, null);

        assertTrue(augmenter.isElevationLookupSkipped(withCoordinates, null));
    }

    @Test
    public void testIsElevationLookupSkippedForSuccessfulLookup() {
        GpxPosition withCoordinates = new GpxPosition(1.0, 2.0, null, null, null, null);

        assertFalse(augmenter.isElevationLookupSkipped(withCoordinates, "123 m"));
    }

    @Test
    public void testIsElevationLookupSkippedForMissingCoordinates() {
        assertFalse(augmenter.isElevationLookupSkipped(a, null));
    }

    @Test
    public void testNoCoordinatePredicateSkipsPositionWithCoordinates() {
        Wgs84Position position = new Wgs84Position(1.0, 2.0, null, null, null, "description");

        assertFalse(PositionAugmenter.NO_COORDINATE_PREDICATE.shouldOverwrite(position));
    }

    @Test
    public void testNoCoordinatePredicateAcceptsPositionWithoutCoordinates() {
        Wgs84Position position = new Wgs84Position(null, null, null, null, null, "description");

        assertTrue(PositionAugmenter.NO_COORDINATE_PREDICATE.shouldOverwrite(position));
    }

    @Test
    public void testGeocodingQueriesTryDescriptionThenName() {
        assertEquals(asList("Cafe Alpha; Try the soup", "Cafe Alpha"), PositionAugmenter.asGeocodingQueries("Cafe Alpha; Try the soup"));
        assertEquals(asList("Musterstrasse 1, 10115 Berlin"), PositionAugmenter.asGeocodingQueries(" Musterstrasse 1, 10115 Berlin "));
        assertEquals(asList("; only a note"), PositionAugmenter.asGeocodingQueries("; only a note"));
        assertTrue(PositionAugmenter.asGeocodingQueries(null).isEmpty());
        assertTrue(PositionAugmenter.asGeocodingQueries("  ").isEmpty());
    }

    private final List<String> requests = new ArrayList<>();

    private GeocodingServiceFacade facade(NavigationPosition placePosition, IOException placeFailure) {
        GeocodingService service = new BaseGeocodingService() {
            public String getName() {
                return "Test";
            }

            public boolean isDownload() {
                return false;
            }

            public boolean isOverQueryLimit() {
                return false;
            }

            public List<GeocodingResult> getPositionsFor(String address) {
                requests.add(address);
                return asGeocodingResults(List.of(new SimpleCategorizedNavigationPosition(1.0, 2.0, null, address, null)));
            }

            public NavigationPosition getPositionForPlace(String identifier) throws IOException {
                requests.add(identifier);
                if (placeFailure != null)
                    throw placeFailure;
                return placePosition;
            }

            public String getAddressFor(NavigationPosition position) {
                return null;
            }
        };
        GeocodingServiceFacade facade = new GeocodingServiceFacade(new InMemoryPreferences());
        facade.addGeocodingService(service);
        facade.setPreferredGeocodingService(service);
        return facade;
    }

    private static Wgs84Position place(String description, Object origin) {
        return new Wgs84Position(null, null, null, null, null, description, origin);
    }

    @Test
    public void testFindCoordinatesOfThePlaceBeforeItsName() throws Exception {
        NavigationPosition result = PositionAugmenter.findCoordinates(place("Cafe Alpha", new GoogleMapsPlace("0x1:0x2")),
                facade(new SimpleNavigationPosition(13.25, 52.5), null));
        assertEquals(13.25, result.getLongitude());
        assertEquals(asList("0x1:0x2"), requests);
    }

    @Test
    public void testFindCoordinatesByNameIfThePlaceIsUnknownOrFails() throws Exception {
        Wgs84Position position = place("Cafe Alpha", new GoogleMapsPlace("0x1:0x2"));
        assertEquals(1.0, PositionAugmenter.findCoordinates(position, facade(null, null)).getLongitude());
        assertEquals(1.0, PositionAugmenter.findCoordinates(position, facade(null, new IOException("invented"))).getLongitude());
        assertEquals(asList("0x1:0x2", "Cafe Alpha", "0x1:0x2", "Cafe Alpha"), requests);
    }

    @Test
    public void testFindCoordinatesByNameWithoutPlace() throws Exception {
        assertEquals(1.0, PositionAugmenter.findCoordinates(place("Cafe Alpha", null), facade(null, null)).getLongitude());
        assertEquals(asList("Cafe Alpha"), requests);
    }

    private static GeocodingService service(boolean usedByAutomatic) {
        return new BaseGeocodingService() {
            public String getName() {
                return "Test";
            }

            public boolean isDownload() {
                return false;
            }

            public boolean isOverQueryLimit() {
                return false;
            }

            public boolean isUsedByAutomatic() {
                return usedByAutomatic;
            }

            public List<GeocodingResult> getPositionsFor(String address) {
                return List.of();
            }

            public String getAddressFor(NavigationPosition position) {
                return "Beispielweg 1, Berlin";
            }
        };
    }

    @Test
    public void testConfirmationIsRequiredOnlyForManyRequestsThatCostMoney() {
        assertFalse(PositionAugmenter.isConfirmationRequired(service(false), 100));
        assertTrue(PositionAugmenter.isConfirmationRequired(service(false), 101));
        assertFalse(PositionAugmenter.isConfirmationRequired(service(true), 5000));
    }

    @Test
    public void testOnlyPositionsForServicesThatCostMoneyAreGrouped() {
        for (GpxPosition position : asList(a, c)) {
            position.setLongitude(13.25);
            position.setLatitude(52.5);
        }
        NearbyPositions grouped = PositionAugmenter.groupPositions(service(false), model, new int[]{0, 1, 2, 3});
        assertEquals(1, grouped.getGroupCount());
        assertEquals(2, grouped.getPositionCount());

        NearbyPositions separate = PositionAugmenter.groupPositions(service(true), model, new int[]{0, 1, 2, 3});
        assertSame(a, separate.getRepresentative(a));
        assertSame(c, separate.getRepresentative(c));
    }

    @Test
    public void testServicesWithoutNamesReturnTheAddress() throws Exception {
        assertEquals("Beispielweg 1, Berlin", service(true).getNameAndAddressFor(a));
    }
}
