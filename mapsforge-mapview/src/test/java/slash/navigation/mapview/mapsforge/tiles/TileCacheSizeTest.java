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
package slash.navigation.mapview.mapsforge.tiles;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.mapview.mapsforge.tiles.TileCacheSize.MAXIMUM_TILES;
import static slash.navigation.mapview.mapsforge.tiles.TileCacheSize.getTileCount;
import static slash.navigation.mapview.mapsforge.tiles.TileCacheSize.getTileCountForArea;

public class TileCacheSizeTest {
    private static final long GIGABYTE = 1024L * 1024 * 1024;
    private static final int RETINA_TILE_SIZE = 704;

    @Test
    public void plainDisplayKeepsTheMaximum() {
        assertEquals(MAXIMUM_TILES, getTileCount(256, GIGABYTE, 1));
        assertEquals(MAXIMUM_TILES, getTileCount(256, 12 * GIGABYTE, 1));
    }

    @Test
    public void largeTilesAreLimitedByMemory() {
        assertEquals(67, getTileCount(RETINA_TILE_SIZE, GIGABYTE, 1));
        assertEquals(135, getTileCount(RETINA_TILE_SIZE, 2 * GIGABYTE, 1));
        assertEquals(MAXIMUM_TILES, getTileCount(RETINA_TILE_SIZE, 12 * GIGABYTE, 1));
    }

    @Test
    public void mapBackgroundAndThreeOverlaysLeaveRoomInAHeapOfOneGigabyte() {
        long bytes = 5L * getTileCount(RETINA_TILE_SIZE, GIGABYTE, 1) * RETINA_TILE_SIZE * RETINA_TILE_SIZE * 4;
        assertTrue(bytes < GIGABYTE * 2 / 3, bytes + " bytes");
    }

    @Test
    public void visibleTilesAlwaysFit() {
        assertEquals(40, getTileCount(RETINA_TILE_SIZE, GIGABYTE / 4, 40));
        assertEquals(400, getTileCount(256, GIGABYTE, 400));
    }

    @Test
    public void tilesForAreaCountPartlyVisibleOnes() {
        // 100 pixels drawn at 120: up to 2 tiles of 100 pixels plus a partly visible one
        assertEquals(9, getTileCountForArea(100, 100, 100));
        // 3456 x 2234 are the device pixels of a 16 inch MacBook Pro
        assertEquals(35, getTileCountForArea(3456, 2234, RETINA_TILE_SIZE));
    }
}
