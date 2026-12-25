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

import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;

import java.util.ArrayList;
import java.util.List;

/**
 * Encodes and decodes Google's
 * <a href="https://developers.google.com/maps/documentation/utilities/polylinealgorithm">encoded polylines</a>.
 *
 * @author Christian Pesch
 */

final class EncodedPolyline {
    private static final double PRECISION = 1E5;

    private EncodedPolyline() {
    }

    /**
     * @param positions the positions to encode, all with coordinates
     */
    static String encode(List<? extends NavigationPosition> positions) {
        StringBuilder result = new StringBuilder();
        long previousLatitude = 0, previousLongitude = 0;
        for (NavigationPosition position : positions) {
            // rounds the coordinates and not the differences, since those errors would add up
            long latitude = Math.round(position.getLatitude() * PRECISION);
            long longitude = Math.round(position.getLongitude() * PRECISION);
            encodeDelta(result, latitude - previousLatitude);
            encodeDelta(result, longitude - previousLongitude);
            previousLatitude = latitude;
            previousLongitude = longitude;
        }
        return result.toString();
    }

    private static void encodeDelta(StringBuilder result, long delta) {
        long value = delta < 0 ? ~(delta << 1) : delta << 1;
        while (value >= 0x20) {
            result.append((char) ((value & 0x1F | 0x20) + 63));
            value >>= 5;
        }
        result.append((char) (value + 63));
    }

    /**
     * @throws IllegalArgumentException if the polyline is malformed
     */
    static List<NavigationPosition> decode(String polyline) {
        List<NavigationPosition> result = new ArrayList<>();
        int[] index = {0};
        long latitude = 0, longitude = 0;
        while (index[0] < polyline.length()) {
            latitude += decodeDelta(polyline, index);
            longitude += decodeDelta(polyline, index);
            result.add(new SimpleNavigationPosition(longitude / PRECISION, latitude / PRECISION));
        }
        return result;
    }

    // chunks of 5 bits, lowest first; bit 6 announces another chunk, the lowest bit of the value is the sign
    private static long decodeDelta(String polyline, int[] index) {
        long value = 0;
        for (int shift = 0; shift <= 30; shift += 5) {
            int chunk = index[0] < polyline.length() ? polyline.charAt(index[0]++) - 63 : -1;
            if (chunk < 0 || chunk > 63)
                throw new IllegalArgumentException("Malformed polyline");
            value |= (long) (chunk & 0x1F) << shift;
            if (chunk < 0x20)
                return (value & 1) != 0 ? ~(value >> 1) : value >> 1;
        }
        throw new IllegalArgumentException("Malformed polyline");
    }
}
