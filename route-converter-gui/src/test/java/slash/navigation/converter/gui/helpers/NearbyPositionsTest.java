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
import slash.navigation.base.Wgs84Position;
import slash.navigation.common.NavigationPosition;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

public class NearbyPositionsTest {
    private static final double METERS_PER_DEGREE = 111195.0;

    private static NavigationPosition north(double meters) {
        return new Wgs84Position(13.25, 52.5 + meters / METERS_PER_DEGREE, null, null, null, null);
    }

    @Test
    public void positionsWithinTenMetersShareTheFirstOne() {
        NavigationPosition first = north(0), same = north(0), near = north(9), far = north(11);
        NearbyPositions positions = new NearbyPositions(List.of(first, same, near, far));
        assertEquals(4, positions.getPositionCount());
        assertEquals(2, positions.getGroupCount());
        assertSame(first, positions.getRepresentative(same));
        assertSame(first, positions.getRepresentative(near));
        assertSame(far, positions.getRepresentative(far));
    }

    @Test
    public void positionsAtTheSameLatitudeButFarApartAreSeparate() {
        NavigationPosition west = new Wgs84Position(13.25, 52.5, null, null, null, null);
        NavigationPosition east = new Wgs84Position(13.26, 52.5, null, null, null, null);
        assertEquals(2, new NearbyPositions(List.of(west, east)).getGroupCount());
    }

    @Test
    public void wayBackSharesTheRequestsOfTheWayThere() {
        List<NavigationPosition> track = new ArrayList<>();
        for (int i = 0; i < 300; i++)
            track.add(north(i * 4.0));
        int oneWay = new NearbyPositions(track).getGroupCount();
        assertEquals(100, oneWay);
        for (int i = 299; i >= 0; i--)
            track.add(north(i * 4.0));
        assertEquals(oneWay, new NearbyPositions(track).getGroupCount());
    }

    @Test
    public void changedAndUnknownPositions() {
        NavigationPosition first = north(0), near = north(5), unknown = north(0);
        NearbyPositions positions = new NearbyPositions(List.of(first, near));
        first.setDescription("changed");
        near.setDescription("changed, too");
        assertSame(first, positions.getRepresentative(near));
        assertSame(unknown, positions.getRepresentative(unknown));
    }
}
