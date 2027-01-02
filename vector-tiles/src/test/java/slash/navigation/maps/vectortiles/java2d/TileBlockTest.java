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

import org.junit.jupiter.api.Test;
import slash.navigation.maps.vectortiles.java2d.TileBlock.Part;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests for {@link TileBlock}.
 *
 * @author Christian Pesch
 */

public class TileBlockTest {
    private static final double DELTA = 1e-9;

    private static TileBlock block(int zoom, int tileX, int tileY, int tileSize, double displayScale) {
        return TileBlock.of(zoom, tileX, tileY, tileSize, displayScale, 1, 18);
    }

    @Test
    public void testExtentLikeMapLibre() {
        assertEquals(350, TileBlock.getExtent(12, 699, 2.0));
        assertEquals(256, TileBlock.getExtent(12, 256, 1.0));
        assertEquals(256, TileBlock.getExtent(1, 256, 1.0));
        // the zoom of a style cannot be negative
        assertEquals(512, TileBlock.getExtent(0, 256, 1.0));
    }

    @Test
    public void testFourTilesOfAHighResolutionDisplayShareAVectorTile() {
        TileBlock block = block(12, 2163, 1340, 699, 2.0);

        assertEquals(12, block.zoom());
        assertEquals(1081, block.blockX());
        assertEquals(670, block.blockY());
        assertEquals(2, block.count());
        assertEquals(1398, block.size());
        assertEquals(11, block.vectorZoom());
        assertEquals(1081, block.vectorX());
        assertEquals(670, block.vectorY());
        assertEquals(1398.0, block.vectorSize());
        assertEquals(0.0, block.vectorOffsetX());
        assertEquals(0.0, block.vectorOffsetY());
        assertEquals(12 + Math.log(350 / 512.0) / Math.log(2), block.styleZoom(), DELTA);
        assertEquals(11.451, block.styleZoom(), 0.001);
        assertEquals(699 / 350.0, block.pixelRatio(), DELTA);

        assertEquals(1, block.indexOf(2163, 1340));
        assertEquals(0, block.indexOf(2162, 1340));
        assertEquals(2, block.indexOf(2162, 1341));
        assertEquals(3, block.indexOf(2163, 1341));
        // all four belong to the same block
        assertEquals(block, block(12, 2162, 1341, 699, 2.0));
    }

    @Test
    public void testPlainDisplay() {
        TileBlock block = block(12, 2162, 1341, 256, 1.0);

        assertEquals(11.0, block.styleZoom(), DELTA);
        assertEquals(1.0, block.pixelRatio(), DELTA);
        assertEquals(11, block.vectorZoom());
        assertEquals(2, block.count());
        assertEquals(512, block.size());
        assertEquals(1.0, block.patternScale(), DELTA);
    }

    @Test
    public void testLargeTilesHaveAVectorTileEach() {
        // 512 logical pixels: the zoom of the style is the zoom of the tile
        TileBlock block = block(12, 2163, 1341, 1024, 2.0);

        assertEquals(12.0, block.styleZoom(), DELTA);
        assertEquals(12, block.vectorZoom());
        assertEquals(2163, block.vectorX());
        assertEquals(1, block.count());
        assertEquals(1024, block.size());
        assertEquals(0, block.indexOf(2163, 1341));
        assertEquals(1024.0, block.vectorSize());
    }

    @Test
    public void testVectorTileNeverIsSmallerThanTheMapTile() {
        TileBlock block = block(12, 2163, 1341, 2048, 1.0);

        assertEquals(14.0, block.styleZoom(), DELTA);
        assertEquals(12, block.vectorZoom());
        assertEquals(1, block.count());
    }

    @Test
    public void testBeyondTheLastZoomLevelOfTheSource() {
        TileBlock block = block(21, (1081 << 10) + 5, (670 << 10) + 6, 256, 1.0);

        assertEquals(20.0, block.styleZoom(), DELTA);
        assertEquals(18, block.vectorZoom());
        assertEquals((1081 << 7), block.vectorX());
        assertEquals((670 << 7), block.vectorY());
        // the vector tile is eight map tiles wide, the block two of them: the third pair of a row
        assertEquals(2, block.count());
        assertEquals(8 * 256.0, block.vectorSize());
        assertEquals(4 * 256.0, block.vectorOffsetX());
        assertEquals(6 * 256.0, block.vectorOffsetY());
        assertEquals(1, block.indexOf((1081 << 10) + 5, (670 << 10) + 6));
    }

    @Test
    public void testBelowTheFirstZoomLevelOfTheSource() {
        TileBlock block = TileBlock.of(4, 8, 5, 256, 1.0, 5, 18);

        // the server has no such tile: it is asked anyway and the error is reported
        assertEquals(4, block.vectorZoom());
        assertEquals(1, block.count());
    }

    @Test
    public void testLowestZoomLevels() {
        TileBlock block = block(2, 3, 1, 699, 2.0);

        assertEquals(1, block.vectorZoom());
        assertEquals(1, block.vectorX());
        assertEquals(0, block.vectorY());
        assertEquals(1, block.indexOf(3, 0));
        assertEquals(2 + Math.log(350 / 512.0) / Math.log(2), block.styleZoom(), DELTA);
    }

    @Test
    public void testPatternsGrowWithTheFractionOfTheZoom() {
        TileBlock block = block(12, 2163, 1340, 699, 2.0);

        // 1398 pixels show the 512 logical pixels of the vector tile
        assertEquals(1398 / 512.0, block.patternScale(), DELTA);
        // also beyond the last zoom level of the source
        assertEquals(1398 / 512.0, block(21, 5, 6, 699, 2.0).patternScale(), DELTA);
    }

    @Test
    public void testRasterTilesOfTheNextZoomLevel() {
        // style zoom 5.45: MapLibre takes raster tiles of 256 pixels from zoom 6
        TileBlock block = block(6, 33, 21, 699, 2.0);

        List<Part> parts = block.getParts(1, 8, 256);

        assertEquals(List.of(new Part(6, 32, 20, 0, 0, 699), new Part(6, 33, 20, 699, 0, 699),
                new Part(6, 32, 21, 0, 699, 699), new Part(6, 33, 21, 699, 699, 699)), parts);
    }

    @Test
    public void testRasterTilesBeyondTheLastZoomLevelOfTheSource() {
        // style zoom 8.45 asks for zoom 9, the source ends at 8: one tile that is as large as the block
        assertEquals(List.of(new Part(8, 134, 85, 0, 0, 1398)), block(9, 269, 171, 699, 2.0).getParts(1, 8, 256));

        // one zoom level further the block shows the lower right quarter of that tile
        List<Part> parts = block(10, 539, 343, 699, 2.0).getParts(1, 8, 256);

        assertEquals(List.of(new Part(8, 134, 85, -1398, -1398, 2796)), parts);
    }

    @Test
    public void testRasterTilesAtTheEdgeOfTheWorld() {
        TileBlock block = block(2, 3, 3, 256, 1.0);

        List<Part> parts = block.getParts(1, 8, 256);

        // style zoom 1: raster tiles of zoom 2, the same as the map tiles
        assertEquals(List.of(new Part(2, 2, 2, 0, 0, 256), new Part(2, 3, 2, 256, 0, 256),
                new Part(2, 2, 3, 0, 256, 256), new Part(2, 3, 3, 256, 256, 256)), parts);
    }
}
