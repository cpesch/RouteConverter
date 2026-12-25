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

import org.junit.jupiter.api.Test;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class RoutePathTest {
    private final NavigationPosition a = position(13.0, 52.0), b = position(14.0, 52.0), c = position(14.0, 53.0);

    private static NavigationPosition position(Double longitude, Double latitude) {
        return new SimpleNavigationPosition(longitude, latitude);
    }

    private static RoutePath straight(NavigationPosition... positions) {
        return new RoutePath(List.of(positions), List.of());
    }

    @Test
    public void routeNeedsTwoPositionsWithCoordinates() {
        assertFalse(straight().isRoute());
        assertFalse(straight(a, position(null, null)).isRoute());
        assertTrue(straight(a, position(null, null), b).isRoute());
    }

    @Test
    public void positionsAreInsertedBetweenTheClosestOnes() {
        RoutePath path = straight(a, b, c);
        assertEquals(1, path.getInsertRow(position(13.5, 52.1)));
        assertEquals(2, path.getInsertRow(position(13.9, 52.5)));
        // before the start and behind the end
        assertEquals(1, path.getInsertRow(position(12.0, 52.0)));
        assertEquals(2, path.getInsertRow(position(14.0, 54.0)));
    }

    @Test
    public void rowsWithoutCoordinatesCount() {
        RoutePath path = straight(position(null, null), a, position(null, null), b, c);
        assertEquals(2, path.getInsertRow(position(13.5, 52.1)));
        assertEquals(4, path.getInsertRow(position(13.9, 52.5)));
    }

    @Test
    public void positionsAreSortedAlongTheRoute() {
        NavigationPosition first = position(13.2, 51.9), second = position(13.8, 52.1), third = position(14.1, 52.9);
        List<NavigationPosition> sorted = straight(a, b, c).sort(List.of(third, first, second), Function.identity());
        assertSame(first, sorted.get(0));
        assertSame(second, sorted.get(1));
        assertSame(third, sorted.get(2));
    }

    @Test
    public void calculatedWayIsPreferredToTheStraightLine() throws InterruptedException {
        // the way from a to b passes c, thus close to a position that is next to the line from b to d
        NavigationPosition d = position(15.0, 53.0), nearC = position(14.0, 53.01);
        assertEquals(2, straight(a, b, d).getInsertRow(nearC));

        RoutePath path = new RoutePath(List.of(a, b, d), List.of(List.of(a, c, b), List.of(a, position(0.0, 0.0), d)));
        assertEquals(1, path.getInsertRow(nearC));
        assertEquals(List.of(a, c, b, d), path.simplify());
    }

    @Test
    public void calculatedWayToleratesRoundingOfItsEndpoints() throws InterruptedException {
        // the map library rounds a drawn route's coordinates to microdegree precision, so a leg's
        // endpoints are practically never exactly equal to the positions that produced them
        NavigationPosition roundedA = position(a.getLongitude() + 0.0000001, a.getLatitude() - 0.0000001);
        NavigationPosition roundedB = position(b.getLongitude() - 0.0000001, b.getLatitude() + 0.0000001);
        RoutePath path = new RoutePath(List.of(a, b), List.of(List.of(roundedA, c, roundedB)));
        assertEquals(List.of(a, c, b), path.simplify());
    }

    @Test
    public void routeAcrossTheDateLine() {
        RoutePath path = straight(position(178.0, 10.0), position(-179.0, 10.0), position(-175.0, 10.0));
        assertEquals(1, path.getInsertRow(position(179.9, 10.1)));
        assertEquals(1, path.getInsertRow(position(-179.9, 10.1)));
        assertEquals(2, path.getInsertRow(position(-176.0, 10.1)));
    }

    @Test
    public void longRoutesAreSimplified() throws InterruptedException {
        List<NavigationPosition> zigzag = new ArrayList<>();
        for (int i = 0; i < 20000; i++)
            zigzag.add(position(13.0 + i * 0.001, 52.0 + (i % 2) * 0.001 + (i % 100 == 0 ? 0.05 : 0.0)));
        List<NavigationPosition> simplified = new RoutePath(zigzag, List.of()).simplify();
        assertTrue(simplified.size() > 2 && simplified.size() <= 500, "" + simplified.size());
        assertSame(zigzag.getFirst(), simplified.getFirst());
        assertSame(zigzag.getLast(), simplified.getLast());
    }

    @Test
    public void straightRouteKeepsOnlyItsEnds() throws InterruptedException {
        assertEquals(List.of(a, b), straight(a, position(13.5, 52.0), b).simplify());
    }
}
