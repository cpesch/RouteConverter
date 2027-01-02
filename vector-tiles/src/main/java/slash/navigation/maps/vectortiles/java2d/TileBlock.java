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
package slash.navigation.maps.vectortiles.java2d;

import java.util.ArrayList;
import java.util.List;

/**
 * The map tiles that are drawn together from one vector tile, and how the two fit onto each other.
 * <p>
 * A style measures in logical pixels and its world is 512 * 2^zoom of them wide, a tile of zoom level z that
 * is 256 logical pixels wide shows the style at zoom z - 1. RouteConverter enlarges its tiles on displays
 * with a high resolution: the map grows with them, texts and lines keep their size, and the zoom of the
 * style moves up by a fraction. So one vector tile usually covers two by two map tiles. They are drawn as
 * one image and cut apart.
 *
 * @param zoom          the zoom level of the map tiles
 * @param blockX        the column of the block: the column of its map tiles divided by {@link #count}
 * @param count         the number of map tiles of the block in each direction, 1 or 2
 * @param tileSize      the edge length of a map tile in pixels
 * @param styleZoom     the zoom the expressions and the zoom ranges of the style see
 * @param pixelRatio    the pixels per logical pixel
 * @param vectorZoom    the zoom level of the vector tile
 * @param vectorSize    the edge length of the complete vector tile in pixels
 * @param vectorOffsetX the left edge of the block within the vector tile in pixels
 * @author Christian Pesch
 */

record TileBlock(int zoom, int blockX, int blockY, int count, int tileSize, double styleZoom, double pixelRatio,
                 int vectorZoom, int vectorX, int vectorY, double vectorSize, double vectorOffsetX, double vectorOffsetY) {
    private static final int WORLD_EXTENT = 512;

    /**
     * A tile of another source that covers a part of the block.
     *
     * @param left the left edge within the image of the block in pixels
     * @param size the edge length in pixels
     */
    record Part(int zoom, int x, int y, double left, double top, double size) {
    }

    /**
     * @param displayScale      the pixels per logical pixel of the display
     * @param sourceMinimumZoom the first zoom level the source has vector tiles for
     * @param sourceMaximumZoom the last one, tiles of higher zoom levels are drawn from it
     */
    static TileBlock of(int zoom, int tileX, int tileY, int tileSize, double displayScale,
                        int sourceMinimumZoom, int sourceMaximumZoom) {
        int extent = getExtent(zoom, tileSize, displayScale);
        double styleZoom = Math.max(0.0, zoom + Math.log(extent / (double) WORLD_EXTENT) / Math.log(2));
        // a vector tile never is smaller than the map tile: several of them for one image are not supported
        int vectorZoom = Math.min(zoom, Math.max(sourceMinimumZoom, Math.min(sourceMaximumZoom, (int) Math.floor(styleZoom + 1e-9))));
        int levels = zoom - vectorZoom;
        // more than two by two map tiles would be a huge image: then the block is a part of the vector tile
        int blockLevels = Math.min(levels, 1);
        int blockX = tileX >> blockLevels, blockY = tileY >> blockLevels;
        int vectorX = tileX >> levels, vectorY = tileY >> levels;
        double vectorSize = tileSize * Math.pow(2, levels);
        return new TileBlock(zoom, blockX, blockY, 1 << blockLevels, tileSize, styleZoom, tileSize / (double) extent,
                vectorZoom, vectorX, vectorY, vectorSize,
                (((long) blockX << blockLevels) - ((long) vectorX << levels)) * tileSize,
                (((long) blockY << blockLevels) - ((long) vectorY << levels)) * tileSize);
    }

    /**
     * The edge length of a map tile in logical pixels, as MapLibre is asked to draw it. The zoom of a style
     * cannot be negative, so the tiles of the lowest zoom levels have a minimum.
     */
    static int getExtent(int zoom, int tileSize, double displayScale) {
        return (int) Math.max(Math.round(tileSize / displayScale), Math.max(1, WORLD_EXTENT >> zoom));
    }

    /**
     * @return the edge length of the image of the block in pixels
     */
    int size() {
        return count * tileSize;
    }

    /**
     * @return the position of a map tile within the block: column + row * count
     */
    int indexOf(int tileX, int tileY) {
        return (tileX - blockX * count) + (tileY - blockY * count) * count;
    }

    /**
     * The scale of the images of a pattern: MapLibre ties them to the tiles of a zoom level, so they grow
     * with the fraction of the zoom until the next level starts.
     *
     * @return the pixels per pixel of a pattern image for logical pixels
     */
    double patternScale() {
        return pixelRatio * Math.pow(2, styleZoom - Math.floor(styleZoom + 1e-9));
    }

    /**
     * @param sourceTileSize the edge length of a tile of the source in logical pixels at its own zoom level
     * @return the tiles of a raster source that cover the block, in the zoom level MapLibre chooses for them
     */
    List<Part> getParts(int sourceMinimumZoom, int sourceMaximumZoom, int sourceTileSize) {
        int ideal = (int) Math.floor(styleZoom + Math.log(WORLD_EXTENT / (double) sourceTileSize) / Math.log(2) + 1e-9);
        int partZoom = Math.max(sourceMinimumZoom, Math.min(sourceMaximumZoom, ideal));
        double partSize = tileSize * Math.pow(2, zoom - partZoom);
        double left = (double) blockX * size(), top = (double) blockY * size();
        long maximum = (1L << partZoom) - 1;

        List<Part> result = new ArrayList<>();
        for (long y = clamp(Math.floor(top / partSize), maximum); y <= clamp(Math.ceil((top + size()) / partSize) - 1, maximum); y++) {
            for (long x = clamp(Math.floor(left / partSize), maximum); x <= clamp(Math.ceil((left + size()) / partSize) - 1, maximum); x++)
                result.add(new Part(partZoom, (int) x, (int) y, x * partSize - left, y * partSize - top, partSize));
        }
        return result;
    }

    private static long clamp(double value, long maximum) {
        return Math.max(0, Math.min(maximum, (long) value));
    }
}
