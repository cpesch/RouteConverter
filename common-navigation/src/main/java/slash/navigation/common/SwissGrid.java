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
 * Converts positions of the Swiss national grid CH1903 / LV03, given by easting and northing in metres,
 * to WGS 84, with an accuracy of a few metres.
 *
 * @author Alan Bleasby, Christian Pesch
 */

public class SwissGrid {
    private static final double LATITUDE_ORIGIN = 46.95240556;
    private static final double LONGITUDE_ORIGIN = 7.43958333;
    private static final double EASTING_ORIGIN = 600000.0;
    private static final double NORTHING_ORIGIN = 200000.0;
    // Bessel 1841
    private static final double A = 6377397.155;
    private static final double INVF = 299.1528128;
    // LV03 eastings and northings are below this; larger values are LV95 or no Swiss grid at all
    private static final double LIMIT = 1000000.0;

    private SwissGrid() {
    }

    /**
     * @return {latitude, longitude} in degrees or null if the values are not LV03 coordinates
     */
    public static double[] toWgs84(double easting, double northing) {
        if (!(easting >= 0.0 && easting < LIMIT) || !(northing >= 0.0 && northing < LIMIT))
            return null;

        double lambda0 = Math.toRadians(LONGITUDE_ORIGIN);
        double phi0 = Math.toRadians(LATITUDE_ORIGIN);
        double b = A * (1.0 - 1.0 / INVF);
        double esq = (A * A - b * b) / (A * A);
        double e = Math.sqrt(esq);
        double po4 = Math.PI / 4.0;

        // GPS_Math_Swiss_EN_To_LatLon()
        double radius = A * Math.sqrt(1.0 - esq) / (1.0 - esq * Math.sin(phi0) * Math.sin(phi0));
        double phid = 2.0 * (Math.atan(Math.exp((northing - NORTHING_ORIGIN) / radius)) - po4);
        double lambdad = (easting - EASTING_ORIGIN) / radius;
        double c = Math.sqrt(1.0 + esq * Math.pow(Math.cos(phi0), 4) / (1.0 - esq));
        double ephi0p = Math.asin(Math.sin(phi0) / c);
        double phi1 = Math.asin(Math.cos(ephi0p) * Math.sin(phid) + Math.sin(ephi0p) * Math.cos(phid) * Math.cos(lambdad));
        double lambda1 = Math.asin(Math.cos(phid) * Math.sin(lambdad) / Math.cos(phi1));
        double longitude = Math.toDegrees(lambda1 / c + lambda0);
        double k = Math.log(Math.tan(po4 + ephi0p / 2.0)) - c * (Math.log(Math.tan(po4 + phi0 / 2.0))
                - e / 2.0 * Math.log((1.0 + e * Math.sin(phi0)) / (1.0 - e * Math.sin(phi0))));
        double constant = (k - Math.log(Math.tan(po4 + phi1 / 2.0))) / c;
        for (int i = 0; i < 100; i++) {
            double correction = (constant + Math.log(Math.tan(po4 + phi1 / 2.0))
                    - e / 2.0 * Math.log((1.0 + e * Math.sin(phi1)) / (1.0 - e * Math.sin(phi1))))
                    * ((1.0 - esq * Math.sin(phi1) * Math.sin(phi1)) * Math.cos(phi1) / (1.0 - esq));
            phi1 -= correction;
            if (Math.abs(correction) <= 1e-11)
                break;
        }

        double[] result = Datums.toWgs84(Math.toDegrees(phi1), longitude, 0.0, Datums.lookupIndex("CH-1903"));
        return new double[]{result[0], result[1]};
    }
}
