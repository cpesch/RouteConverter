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

import org.junit.jupiter.api.Test;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class EncodedPolylineTest {
    private static void assertPosition(double latitude, double longitude, NavigationPosition position) {
        assertEquals(latitude, position.getLatitude(), 1E-9);
        assertEquals(longitude, position.getLongitude(), 1E-9);
    }

    @Test
    public void decodesTheExampleOfTheSpecification() {
        List<NavigationPosition> positions = EncodedPolyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@");

        assertEquals(3, positions.size());
        assertPosition(38.5, -120.2, positions.get(0));
        assertPosition(40.7, -120.95, positions.get(1));
        assertPosition(43.252, -126.453, positions.get(2));
    }

    @Test
    public void decodesNothing() {
        assertTrue(EncodedPolyline.decode("").isEmpty());
    }

    @Test
    public void rejectsMalformedPolylines() {
        // cut within a number, latitude without longitude, invalid character, endless number
        for (String polyline : new String[]{"_p~", "_p~iF", "_p~iF ", "~~~~~~~~~~~~"})
            assertThrows(IllegalArgumentException.class, () -> EncodedPolyline.decode(polyline), polyline);
    }

    @Test
    public void encodesTheExampleOfTheSpecification() {
        assertEquals("_p~iF~ps|U_ulLnnqC_mqNvxq`@", EncodedPolyline.encode(EncodedPolyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@")));
        assertEquals("", EncodedPolyline.encode(List.of()));
    }

    @Test
    public void roundingErrorsDoNotAddUp() {
        List<NavigationPosition> positions = new ArrayList<>();
        for (int i = 0; i <= 1000; i++)
            positions.add(new SimpleNavigationPosition(-13.0 - i * 0.000014, 52.0 + i * 0.000014));
        NavigationPosition last = EncodedPolyline.decode(EncodedPolyline.encode(positions)).get(1000);
        assertEquals(52.014, last.getLatitude(), 1E-9);
        assertEquals(-13.014, last.getLongitude(), 1E-9);
    }
}
