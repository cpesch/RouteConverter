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

package slash.navigation.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class GridsTest {

    private static double degrees(double degrees, double minutes, double seconds) {
        return degrees + minutes / 60.0 + seconds / 3600.0;
    }

    // meters between two positions that are close to each other
    private static double distance(double latitude, double longitude, double expectedLatitude, double expectedLongitude) {
        double north = (latitude - expectedLatitude) * 111200.0;
        double east = (longitude - expectedLongitude) * 111200.0 * Math.cos(Math.toRadians(expectedLatitude));
        return Math.hypot(north, east);
    }

    private static void assertWithin(double meters, double[] actual, double latitude, double longitude) {
        assertEquals(0.0, distance(actual[0], actual[1], latitude, longitude), meters,
                "got " + actual[0] + "," + actual[1]);
    }

    // Ordnance Survey, A guide to coordinate systems in Great Britain, worked example of the conversion
    // from eastings and northings to latitude and longitude on the Airy 1830 ellipsoid
    @Test
    public void testTransverseMercatorAgainstOrdnanceSurveyExample() {
        double a = 6377563.396, b = a * (1 - 1 / 299.3249646);
        double[] result = TransverseMercator.toLatitudeLongitude(651409.903, 313177.270, -100000, 400000,
                49, -2, 0.9996012717, a, b);
        assertEquals(degrees(52, 39, 27.2531), result[0], 1e-7);
        assertEquals(degrees(1, 43, 4.5177), result[1], 1e-7);
    }

    // Ordnance Survey, same guide, worked example of the Helmert transformation: the ETRS89 position
    // 53 36 43.1653 N 1 39 51.9920 W is the National Grid position 422297.792 E 412878.741 N,
    // that is SE 22297.792 12878.741
    @Test
    public void testBritishNationalGridAgainstOrdnanceSurveyExample() {
        assertWithin(1.0, BritishNationalGrid.toWgs84("SE", 22297.792, 12878.741),
                degrees(53, 36, 43.1653), -degrees(1, 39, 51.9920));
    }

    @Test
    public void testBritishNationalGridSquares() {
        assertNull(BritishNationalGrid.toWgs84("ZZ", 1, 1));
        assertNull(BritishNationalGrid.toWgs84("SE", 100001, 1));
        assertNull(BritishNationalGrid.toWgs84("SE", -1, 1));
        assertNull(BritishNationalGrid.toWgs84("SE", Double.NaN, 1));
    }

    // swisstopo, Formulas and constants for the calculation of the Swiss conformal cylindrical projection,
    // numerical example 7.1: LV03 coordinates and their ETRS89 positions of five reference points
    @Test
    public void testSwissGridAgainstSwisstopoExample() {
        double[][] points = {
                {602030.680, 191775.030, 46, 52, 37.540562, 7, 27, 54.983506},
                {617306.300, 268507.300, 47, 34, 1.385301, 7, 40, 6.983077},
                {776668.105, 265372.681, 47, 30, 55.172797, 9, 47, 3.697723},
                {497313.292, 145625.438, 46, 27, 14.690021, 6, 6, 7.326361},
                {722758.810, 87649.670, 45, 55, 45.438020, 9, 1, 16.389053}
        };
        for (double[] point : points)
            assertWithin(2.5, SwissGrid.toWgs84(point[0], point[1]),
                    degrees(point[2], point[3], point[4]), degrees(point[5], point[6], point[7]));
    }

    @Test
    public void testSwissGridRejectsLv95() {
        assertNull(SwissGrid.toWgs84(2600000, 1200000));
    }

    // Snyder, Map Projections: A Working Manual, USGS Professional Paper 1395, numerical example of the
    // transverse Mercator projection on the Clarke 1866 ellipsoid, which is UTM zone 18
    @Test
    public void testUniversalTransverseMercatorAgainstSnyderExample() {
        double[] result = UniversalTransverseMercator.toLatitudeLongitude(18, 'T', 627106.5, 4484124.4,
                6378206.4, 294.9786982);
        assertWithin(0.2, result, 40.5, -73.5);
    }

    @Test
    public void testUniversalTransverseMercatorSouthAndInvalid() {
        double[] north = UniversalTransverseMercator.toLatitudeLongitude(33, 'U', 500000, 5000000,
                6378137, 298.257223563);
        double[] south = UniversalTransverseMercator.toLatitudeLongitude(33, 'H', 500000, 5000000,
                6378137, 298.257223563);
        assertEquals(15.0, north[1], 1e-9);
        assertEquals(-north[0], south[0], 1e-9);
        assertNull(UniversalTransverseMercator.toLatitudeLongitude(61, 'U', 500000, 0, 6378137, 298.25));
        assertNull(UniversalTransverseMercator.toLatitudeLongitude(33, 'I', 500000, 0, 6378137, 298.25));
    }
}
