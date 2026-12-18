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
package slash.navigation.maps.tileserver;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.tileserver.TileServerPreferences.useHiDpiPattern;

public class TileServerPreferencesTest {
    private static final String PATTERN = "https://tiles.example.org/#{zoom}/#{tilex}/#{tiley}@2x.png";

    @Test
    public void noPatternNeverUsesHiDpi() {
        for (int tileSize : new int[]{256, 384, 512, 704}) {
            for (String preference : new String[]{"auto", "always", "never", null}) {
                assertFalse(useHiDpiPattern(null, tileSize, preference));
                assertFalse(useHiDpiPattern("", tileSize, preference));
                assertFalse(useHiDpiPattern("  ", tileSize, preference));
            }
        }
    }

    @Test
    public void autoUsesHiDpiFromATileSizeOf384() {
        assertFalse(useHiDpiPattern(PATTERN, 256, "auto"));
        assertFalse(useHiDpiPattern(PATTERN, 320, "auto"));
        assertTrue(useHiDpiPattern(PATTERN, 384, "auto"));
        assertTrue(useHiDpiPattern(PATTERN, 512, "auto"));
        assertTrue(useHiDpiPattern(PATTERN, 704, "auto"));
    }

    @Test
    public void neverAndAlwaysOverrideTheTileSize() {
        assertFalse(useHiDpiPattern(PATTERN, 512, "never"));
        assertTrue(useHiDpiPattern(PATTERN, 256, "always"));
    }

    @Test
    public void unknownValuesBehaveLikeAuto() {
        for (String preference : new String[]{"sometimes", "", null}) {
            assertFalse(useHiDpiPattern(PATTERN, 256, preference));
            assertTrue(useHiDpiPattern(PATTERN, 512, preference));
        }
    }
}
