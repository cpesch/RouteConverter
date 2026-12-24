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

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.ByteOrder.LITTLE_ENDIAN;

/**
 * Converts the identifier of a place in Google Maps links and exports to the place id of the Places API.
 * <p>
 * Links carry two hexadecimal numbers, for example 0x47a84e373f035901:0x421b15a26b4a0b0, the second one being the
 * CID. A place id starting with ChIJ is the Base64 of a small Protocol Buffers message with the same two numbers.
 * Google does not document this and could change it, so callers need a fallback.
 *
 * @author Christian Pesch
 */

class GooglePlaceId {
    private static final Pattern HEX_PAIR = Pattern.compile("0x(\\p{XDigit}{1,16}):0x(\\p{XDigit}{1,16})");
    // field 1 with a message of 18 bytes, which consists of the 64 bit fields 1 and 2
    private static final byte MESSAGE = 0x0A, MESSAGE_LENGTH = 0x12, FIRST_NUMBER = 0x09, SECOND_NUMBER = 0x11;

    private GooglePlaceId() {
    }

    /**
     * @return the place id, or null if the text is not such a pair of numbers
     */
    static String fromHexPair(String hexPair) {
        Matcher matcher = HEX_PAIR.matcher(hexPair);
        if (!matcher.matches())
            return null;

        ByteBuffer buffer = ByteBuffer.allocate(2 + MESSAGE_LENGTH).order(LITTLE_ENDIAN).
                put(MESSAGE).put(MESSAGE_LENGTH).
                put(FIRST_NUMBER).putLong(Long.parseUnsignedLong(matcher.group(1), 16)).
                put(SECOND_NUMBER).putLong(Long.parseUnsignedLong(matcher.group(2), 16));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer.array());
    }
}
