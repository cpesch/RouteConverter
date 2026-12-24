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

import java.nio.ByteBuffer;
import java.util.Base64;

import static java.nio.ByteOrder.LITTLE_ENDIAN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class GooglePlaceIdTest {
    @Test
    public void convertsTheExampleOfGooglesDocumentation() {
        assertEquals("ChIJN1t_tDeuEmsRUsoyG83frY4", GooglePlaceId.fromHexPair("0x6b12ae37b47f5b37:0x8eaddfcd1b32ca52"));
    }

    @Test
    public void convertsShortNumbers() {
        ByteBuffer buffer = ByteBuffer.wrap(Base64.getUrlDecoder().decode(GooglePlaceId.fromHexPair("0x0:0x421"))).order(LITTLE_ENDIAN);
        assertEquals(20, buffer.capacity());
        assertEquals(0L, buffer.getLong(3));
        assertEquals(0x421L, buffer.getLong(12));
    }

    @Test
    public void rejectsOtherTexts() {
        for (String text : new String[]{"", "0x1", "0x1:", "1:2", "0x1:0xg", "0x1:0x12345678901234567", " 0x1:0x2", "ChIJN1t_tDeuEmsRUsoyG83frY4"})
            assertNull(GooglePlaceId.fromHexPair(text), text);
    }
}
