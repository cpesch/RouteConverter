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
package slash.navigation.maps.vectortiles;

import java.awt.image.BufferedImage;
import java.io.IOException;

/**
 * Renders the tiles of one {@link VectorMapStyle} to images.
 * Implementations are thread safe: the workers of a map layer call them concurrently.
 *
 * @author Christian Pesch
 */

public interface VectorTileRenderer extends AutoCloseable {
    /**
     * Renders one tile in the usual web mercator tile scheme. Blocks until the tile is complete.
     *
     * @param zoom     the zoom level of the tile, a zoom level z has 2^z tiles in each direction
     * @param tileSize the edge length of the returned image in pixels
     * @return an opaque or transparent image with tileSize x tileSize pixels
     * @throws IOException if the tile cannot be rendered or the renderer is closed
     */
    BufferedImage renderTile(int zoom, int tileX, int tileY, int tileSize) throws IOException;

    /**
     * Tells which tiles are going to be asked for, so that what they need can be downloaded ahead and at the
     * same time. Does not block. A later call replaces the earlier ones.
     *
     * @param firstX the first column of the tiles
     * @param firstY the first row of the tiles
     * @param lastX  the last column of the tiles
     * @param lastY  the last row of the tiles
     */
    default void preload(int zoom, int firstX, int firstY, int lastX, int lastY, int tileSize) {
    }

    /**
     * Stops loading ahead and forgets the tiles in memory. Calls after the first one do nothing.
     */
    void close();
}
