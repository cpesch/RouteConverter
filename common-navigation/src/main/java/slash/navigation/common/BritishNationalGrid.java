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


    Translated to Java from GPSBabel jeeps/gpsmath.cc, jeeps/gpsdatum.h (master 9c1e336) for RouteConverter, 2027; modified.
    Copyright (C) 1999 Alan Bleasby
    Copyright (C) 2024 Robert Lipe
*/

package slash.navigation.common;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Converts positions of the British National Grid of the Ordnance Survey, given by the two letters of a
 * 100 km square and the easting and northing in metres within it, to WGS 84. Uses the approximate Helmert
 * transformation of the Ordnance Survey, which is accurate to about 5 metres.
 *
 * @author Alan Bleasby, Christian Pesch
 */

public class BritishNationalGrid {
    // UKNG: the squares row by row, seven to a row, from the south west corner of the grid
    private static final List<String> SQUARES = Arrays.asList((
            "SV SW SX SY SZ TV TW SQ SR SS ST SU TQ TR SL SM SN SO SP TL TM SF SG SH SJ SK TF TG " +
            "SA SB SC SD SE TA TB NV NW NX NY NZ OV OW NQ NR NS NT NU OQ OR NL NM NN NO NP OL OM " +
            "NF NG NH NJ NK OF OG NA NB NC ND NE OA OB HV HW HX HY HZ JV JW HQ HR HS HT HU JQ JR " +
            "HL HM HN HO HP JL JM").split(" "));
    private static final double SQUARE_SIZE = 100000.0;

    // Airy 1830
    private static final double A = 6377563.396;
    private static final double INVF = 299.3249646;
    // WGS 84
    private static final double WGS84_A = 6378137.0;
    private static final double WGS84_INVF = 298.257223563;

    private BritishNationalGrid() {
    }

    /**
     * @return {latitude, longitude} in degrees or null if the square is unknown or a value lies outside of it
     */
    public static double[] toWgs84(String square, double easting, double northing) {
        int index = square != null ? SQUARES.indexOf(square.toUpperCase(Locale.ROOT)) : -1;
        // a value of 100000 is what rounding to whole metres can make of the last half metre of a square
        if (index < 0 || !(easting >= 0.0 && easting <= SQUARE_SIZE) || !(northing >= 0.0 && northing <= SQUARE_SIZE))
            return null;

        double fullEasting = (index % 7) * SQUARE_SIZE + easting;
        int row = index / 7;
        double fullNorthing = row * SQUARE_SIZE + northing;
        double[] osgb36 = TransverseMercator.toLatitudeLongitude(fullEasting, fullNorthing, -100000.0, 400000.0,
                49.0, -2.0, 0.9996012717, A, semiMinorAxis(A, INVF));
        return toWgs84Datum(osgb36[0], osgb36[1]);
    }

    private static double semiMinorAxis(double a, double invf) {
        return a * (1.0 - 1.0 / invf);
    }

    // GPS_Math_UKOSMap_To_WGS84_H(): OSGB36 to WGS 84 with the parameters of the opposite direction negated
    private static double[] toWgs84Datum(double latitude, double longitude) {
        double phi = Math.toRadians(latitude);
        double lambda = Math.toRadians(longitude);
        double b = semiMinorAxis(A, INVF);
        double esq = (A * A - b * b) / (A * A);
        double nu = A / Math.sqrt(1.0 - esq * Math.sin(phi) * Math.sin(phi));
        double x = nu * Math.cos(phi) * Math.cos(lambda);
        double y = nu * Math.cos(phi) * Math.sin(lambda);
        double z = (1.0 - esq) * nu * Math.sin(phi);

        double s = -20.4894e-6;
        double rx = Math.toRadians(0.1502 / 3600.0);
        double ry = Math.toRadians(0.2470 / 3600.0);
        double rz = Math.toRadians(0.8421 / 3600.0);
        double dx = 446.448 + (1 + s) * x - rz * y + ry * z;
        double dy = -125.157 + rz * x + (1 + s) * y - rx * z;
        double dz = 542.060 - ry * x + rx * y + (1 + s) * z;

        double wgsB = semiMinorAxis(WGS84_A, WGS84_INVF);
        double wgsEsq = (WGS84_A * WGS84_A - wgsB * wgsB) / (WGS84_A * WGS84_A);
        double rho = Math.hypot(dx, dy);
        double result = Math.atan(dz / ((1.0 - wgsEsq) * rho));
        for (int i = 0; i < 100; i++) {
            double n = WGS84_A / Math.sqrt(1.0 - wgsEsq * Math.sin(result) * Math.sin(result));
            double next = Math.atan((dz + wgsEsq * n * Math.sin(result)) / rho);
            boolean done = Math.abs(next - result) <= 1e-11;
            result = next;
            if (done)
                break;
        }
        return new double[]{Math.toDegrees(result), Math.toDegrees(Math.atan2(dy, dx))};
    }
}
