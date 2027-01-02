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
 * The inverse transverse Mercator projection of the British National Grid, from eastings and northings to
 * latitude and longitude on the ellipsoid of the grid, as in the Ordnance Survey's guide to coordinate
 * systems in Great Britain.
 *
 * @author Alan Bleasby, Christian Pesch
 */

class TransverseMercator {
    // enough for the Newton like iteration, which converges in a few steps for any coordinate near the grid
    private static final int MAXIMUM_ITERATIONS = 100;

    private TransverseMercator() {
    }

    /**
     * GPS_Math_EN_To_LatLon(), but with the radii of curvature taken at the footpoint latitude, as the
     * Ordnance Survey's guide does it, and not at the first estimate of it.
     *
     * @return {latitude, longitude} in degrees
     */
    static double[] toLatitudeLongitude(double easting, double northing, double northingOrigin, double eastingOrigin,
                                        double latitudeOrigin, double longitudeOrigin, double scale,
                                        double a, double b) {
        double phi0 = Math.toRadians(latitudeOrigin);
        double lambda0 = Math.toRadians(longitudeOrigin);
        double n = (a - b) / (a + b);
        double esq = (a * a - b * b) / (a * a);

        double phi = (northing - northingOrigin) / (a * scale) + phi0;
        for (int i = 0; i < MAXIMUM_ITERATIONS; i++) {
            double residual = northing - northingOrigin - meridionalArc(phi, phi0, n, b * scale);
            if (Math.abs(residual) <= 0.000001)
                break;
            phi += residual / (a * scale);
        }

        double sin = Math.sin(phi);
        double tan = Math.tan(phi);
        double tan2 = tan * tan;
        double tmp = 1.0 - esq * sin * sin;
        double nu = a * scale * Math.pow(tmp, -0.5);
        double rho = a * scale * (1.0 - esq) * Math.pow(tmp, -1.5);
        double etasq = nu / rho - 1.0;
        double sec = 1.0 / Math.cos(phi);

        double vii = tan / (2.0 * rho * nu);
        double viii = tan / (24.0 * rho * Math.pow(nu, 3)) * (5.0 + 3.0 * tan2 + etasq - 9.0 * tan2 * etasq);
        double ix = tan / (720.0 * rho * Math.pow(nu, 5)) * (61.0 + 90.0 * tan2 + 45.0 * tan2 * tan2);
        double x = sec / nu;
        double xi = sec / (6.0 * Math.pow(nu, 3)) * (nu / rho + 2.0 * tan2);
        double xii = sec / (120.0 * Math.pow(nu, 5)) * (5.0 + 28.0 * tan2 + 24.0 * tan2 * tan2);
        double xiia = sec / (5040.0 * Math.pow(nu, 7)) *
                (61.0 + 662.0 * tan2 + 1320.0 * tan2 * tan2 + 720.0 * Math.pow(tan, 6));

        double e = easting - eastingOrigin;
        double latitude = phi - vii * Math.pow(e, 2) + viii * Math.pow(e, 4) - ix * Math.pow(e, 6);
        double longitude = lambda0 + x * e - xi * Math.pow(e, 3) + xii * Math.pow(e, 5) - xiia * Math.pow(e, 7);
        return new double[]{Math.toDegrees(latitude), Math.toDegrees(longitude)};
    }

    private static double meridionalArc(double phi, double phi0, double n, double bScaled) {
        double result = (1.0 + n + 5.0 / 4.0 * n * n + 5.0 / 4.0 * n * n * n) * (phi - phi0);
        result -= (3.0 * n + 3.0 * n * n + 21.0 / 8.0 * n * n * n) * Math.sin(phi - phi0) * Math.cos(phi + phi0);
        result += (15.0 / 8.0 * n * n + 15.0 / 8.0 * n * n * n) * Math.sin(2.0 * (phi - phi0)) * Math.cos(2.0 * (phi + phi0));
        result -= 35.0 / 24.0 * n * n * n * Math.sin(3.0 * (phi - phi0)) * Math.cos(3.0 * (phi + phi0));
        return bScaled * result;
    }
}
