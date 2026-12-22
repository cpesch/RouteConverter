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

import java.awt.*;
import java.awt.geom.AffineTransform;

import static java.lang.Math.ceil;
import static java.lang.Math.clamp;
import static java.lang.Math.max;

/**
 * How many tiles a layer keeps in memory. A tile takes 4 bytes per pixel, so 256 tiles are 64 MB on a
 * plain display but 500 MB at 704 pixels tile size on a Retina display. The displayed map, the world map
 * behind it and every overlay have a cache of their own; two full ones used up a heap of 1 GB, which ended
 * the thread that draws the map.
 *
 * @author Christian Pesch
 */

class TileCacheSize {
    static final int MAXIMUM_TILES = 256;
    private static final int BYTES_PER_PIXEL = 4;
    // the share of the heap the tiles of a single layer may take
    private static final int HEAP_SHARE = 8;
    // the default overdraw factor of mapsforge's FrameBufferModel: the area drawn is that much larger than the map view
    private static final double OVERDRAW_FACTOR = 1.2;

    private TileCacheSize() {
    }

    static int getTileCount(int tileSize) {
        return getTileCount(tileSize, Runtime.getRuntime().maxMemory(), getTileCountForScreens(tileSize));
    }

    /**
     * @param minimumTiles the tiles needed to fill the screen, granted even if they take more than the share
     *                     of the heap: mapsforge loads all visible tiles into the cache on every redraw, with
     *                     less room they would push each other out and trigger redraws endlessly
     */
    static int getTileCount(int tileSize, long maximumMemory, int minimumTiles) {
        long bytesPerTile = (long) tileSize * tileSize * BYTES_PER_PIXEL;
        return max(minimumTiles, clamp(maximumMemory / HEAP_SHARE / bytesPerTile, 1, MAXIMUM_TILES));
    }

    /**
     * The most tiles that are visible, at least in part, when the map fills an area of the given device pixels.
     */
    static int getTileCountForArea(double width, double height, int tileSize) {
        return getTileCountForLength(width, tileSize) * getTileCountForLength(height, tileSize);
    }

    private static int getTileCountForLength(double length, int tileSize) {
        return (int) ceil(length * OVERDRAW_FACTOR / tileSize) + 1;
    }

    private static int getTileCountForScreens(int tileSize) {
        if (GraphicsEnvironment.isHeadless())
            return 1;

        int result = 1;
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            GraphicsConfiguration configuration = device.getDefaultConfiguration();
            Rectangle bounds = configuration.getBounds();
            // the map is drawn in device pixels
            AffineTransform transform = configuration.getDefaultTransform();
            result = max(result, getTileCountForArea(bounds.width * transform.getScaleX(),
                    bounds.height * transform.getScaleY(), tileSize));
        }
        return result;
    }
}
