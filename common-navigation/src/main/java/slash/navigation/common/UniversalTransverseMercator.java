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


    Translated to Java from GPSBabel jeeps/gpsmath.cc (master 9c1e336) for RouteConverter, 2027; modified.
    Copyright (C) 1999 Alan Bleasby
    Copyright (C) 2024 Robert Lipe
*/

package slash.navigation.common;

/**
 * Converts UTM positions to latitude and longitude on the ellipsoid of their datum, with the series of
 * USGS Bulletin 1532.
 *
 * @author Alan Bleasby, Christian Pesch
 */

public class UniversalTransverseMercator {
    private static final double SCALE = 0.9996;
    private static final double FALSE_EASTING = 500000.0;
    private static final double SOUTHERN_FALSE_NORTHING = 10000000.0;

    private UniversalTransverseMercator() {
    }

    /**
     * @param band the latitude band C ... X without I and O; bands up to M are south of the equator
     * @param a    the semi-major axis of the ellipsoid
     * @param invf the inverse flattening of the ellipsoid
     * @return {latitude, longitude} in degrees or null if the zone, band, easting or northing are not valid
     */
    public static double[] toLatitudeLongitude(int zone, char band, double easting, double northing,
                                               double a, double invf) {
        if (zone < 1 || zone > 60 || band < 'C' || band > 'X' || band == 'I' || band == 'O' ||
                !(easting >= 0.0 && easting <= 1000000.0) || !(northing >= 0.0 && northing <= 10000000.0))
            return null;

        double longitudeOrigin = (zone - 31) * 6 + 3;
        double northingOrigin = band > 'M' ? 0.0 : SOUTHERN_FALSE_NORTHING;

        double f = 1 / invf;
        double esq = f * (2.0 - f);
        double e1 = (1 - Math.sqrt(1 - esq)) / (1 + Math.sqrt(1 - esq));
        double x = easting - FALSE_EASTING;
        double y = northing - northingOrigin;
        double primeSq = esq / (1 - esq);

        double mu = y / SCALE / (a * (1 - esq / 4 - 3 * esq * esq / 64 - 5 * esq * esq * esq / 256));
        double phi1 = mu + (3 * e1 / 2 - 27 * e1 * e1 * e1 / 32) * Math.sin(2 * mu) +
                (21 * e1 * e1 / 16 - 55 * e1 * e1 * e1 * e1 / 32) * Math.sin(4 * mu) +
                (151 * e1 * e1 * e1 / 96) * Math.sin(6 * mu);

        double sin = Math.sin(phi1);
        double n1 = a / Math.sqrt(1 - esq * sin * sin);
        double t1 = Math.tan(phi1) * Math.tan(phi1);
        double c1 = primeSq * Math.cos(phi1) * Math.cos(phi1);
        double r1 = a * (1 - esq) / Math.pow(1 - esq * sin * sin, 1.5);
        double d = x / (n1 * SCALE);

        double latitude = phi1 - (n1 * Math.tan(phi1) / r1) * (d * d / 2
                - (5 + 3 * t1 + 10 * c1 - 4 * c1 * c1 - 9 * primeSq) * Math.pow(d, 4) / 24
                + (61 + 90 * t1 + 298 * c1 + 45 * t1 * t1 - 252 * primeSq - 3 * c1 * c1) * Math.pow(d, 6) / 720);
        double longitude = (d - (1 + 2 * t1 + c1) * d * d * d / 6
                + (5 - 2 * c1 + 28 * t1 - 3 * c1 * c1 + 8 * primeSq + 24 * t1 * t1) * Math.pow(d, 5) / 120)
                / Math.cos(phi1);
        return new double[]{Math.toDegrees(latitude), longitudeOrigin + Math.toDegrees(longitude)};
    }
}
