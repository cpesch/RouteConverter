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

import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.line;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.point;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.polygon;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.LINE;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POINT;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POLYGON;

/**
 * Tests for {@link TilePainter}: draws tiles that are made here and looks at single pixels.
 * <p>
 * Unless said otherwise the block is 512 pixels wide and shows a vector tile with 512 coordinates
 * at style zoom 11, so that coordinates, logical pixels and pixels are the same.
 *
 * @author Christian Pesch
 */

public class TilePainterTest {
    private static final int BLUE = 0x0000ff, RED = 0xff0000, GREEN = 0x00ff00, WHITE = 0xffffff, BLACK = 0x000000;
    private static final String BACKGROUND = "{\"id\":\"background\",\"type\":\"background\",\"paint\":{\"background-color\":\"#0000ff\"}}";
    private static final TileBlock BLOCK = TileBlock.of(12, 2162, 1340, 256, 1.0, 1, 18);

    private Sprite sprite;
    private final List<TilePainter.Raster> rasters = new ArrayList<>();

    private static String layer(String type, String rest) {
        return ",{\"id\":\"l" + rest.hashCode() + "\",\"type\":\"" + type + "\",\"source\":\"map\",\"source-layer\":\"data\"," + rest + "}";
    }

    private BufferedImage paint(TileBlock block, String layers, TileBuilder tile) throws IOException {
        Style style = StyleTest.parse(BACKGROUND + layers);
        BufferedImage image = new BufferedImage(block.size(), block.size(), BufferedImage.TYPE_INT_RGB);
        new TilePainter(style).paint(image, block, style.getSource("map"), VectorTile.decode(tile.build()), new TilePainter.Resources() {
            public Sprite.Image getImage(String name) {
                return sprite != null ? sprite.getImage(name) : null;
            }

            public List<TilePainter.Raster> getRasters(Style.Source source) {
                return rasters;
            }
        });
        return image;
    }

    private BufferedImage paint(String layers, TileBuilder tile) throws IOException {
        return paint(BLOCK, layers, tile);
    }

    private static TileBuilder data() {
        return new TileBuilder().layer("data", 512);
    }

    private static int pixel(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xffffff;
    }

    private static void assertPixel(int expected, BufferedImage image, int x, int y) {
        assertEquals(Integer.toHexString(expected), Integer.toHexString(pixel(image, x, y)), "pixel " + x + "/" + y);
    }

    private static void assertPixelNear(int expected, BufferedImage image, int x, int y) {
        int actual = pixel(image, x, y);
        for (int shift = 0; shift <= 16; shift += 8)
            assertTrue(Math.abs((expected >> shift & 0xff) - (actual >> shift & 0xff)) <= 2,
                    "pixel " + x + "/" + y + " is " + Integer.toHexString(actual) + " instead of " + Integer.toHexString(expected));
    }

    @Test
    public void testBackground() throws IOException {
        BufferedImage image = paint("", data());

        assertEquals(512, image.getWidth());
        assertPixel(BLUE, image, 0, 0);
        assertPixel(BLUE, image, 511, 511);
    }

    @Test
    public void testFill() throws IOException {
        BufferedImage image = paint(layer("fill", "\"filter\":[\"==\",[\"get\",\"type\"],\"park\"],\"paint\":{\"fill-color\":\"#ff0000\"}"),
                data().feature(POLYGON, Map.of("type", "park"), polygon(100, 100, 200, 100, 200, 200, 100, 200))
                        .feature(POLYGON, Map.of("type", "wood"), polygon(300, 300, 400, 300, 400, 400, 300, 400))
                        // lines and points are no areas
                        .feature(LINE, Map.of("type", "park"), line(0, 450, 100, 450, 100, 500))
                        .feature(POINT, Map.of("type", "park"), point(450, 50)));

        assertPixel(RED, image, 150, 150);
        assertPixel(RED, image, 101, 101);
        assertPixel(RED, image, 198, 198);
        assertPixel(BLUE, image, 98, 150);
        assertPixel(BLUE, image, 202, 150);
        assertPixel(BLUE, image, 350, 350);
        assertPixel(BLUE, image, 80, 480);
        assertPixel(BLUE, image, 450, 50);
    }

    @Test
    public void testFillWithOutlineAndShift() throws IOException {
        TileBuilder tile = data().feature(POLYGON, Map.of(), polygon(100, 100, 200, 100, 200, 200, 100, 200));
        BufferedImage outline = paint(layer("fill", "\"paint\":{\"fill-color\":\"#ff0000\",\"fill-outline-color\":\"#00ff00\"}"), tile);
        assertPixel(RED, outline, 150, 150);
        // a line of one pixel on the edge, half of it on each side
        assertTrue((pixel(outline, 150, 100) >> 8 & 0xff) > 100, Integer.toHexString(pixel(outline, 150, 100)));
        assertTrue((pixel(outline, 100, 150) >> 8 & 0xff) > 100, Integer.toHexString(pixel(outline, 100, 150)));
        assertPixel(BLUE, outline, 150, 97);

        // without smooth edges there is no outline
        BufferedImage rough = paint(layer("fill", "\"paint\":{\"fill-color\":\"#ff0000\",\"fill-antialias\":false," +
                "\"fill-outline-color\":\"#00ff00\"}"), tile);
        assertPixel(RED, rough, 150, 100);

        BufferedImage shifted = paint(layer("fill", "\"paint\":{\"fill-color\":\"#ff0000\",\"fill-translate\":[20,-10]}"), tile);
        assertPixel(RED, shifted, 215, 95);
        assertPixel(BLUE, shifted, 110, 150);
        assertPixel(BLUE, shifted, 150, 195);
    }

    @Test
    public void testBuildingsWithAHeightAreDrawnFlat() throws IOException {
        BufferedImage image = paint(layer("fill-extrusion", "\"paint\":{\"fill-extrusion-color\":\"#ff0000\"," +
                        "\"fill-extrusion-height\":[\"get\",\"height\"]}"),
                data().feature(POLYGON, Map.of("height", 30), polygon(100, 100, 200, 100, 200, 200, 100, 200)));

        assertPixel(RED, image, 150, 150);
        assertPixel(BLUE, image, 150, 90);
    }

    @Test
    public void testFillWithAHole() throws IOException {
        // the outside clockwise, the hole the other way round
        int[] ring = TileBuilder.concat(polygon(0, 0, 300, 0, 300, 300, 0, 300),
                TileBuilder.polygonAfter(0, 300, 100, 100, 100, 200, 200, 200, 200, 100));
        BufferedImage image = paint(layer("fill", "\"paint\":{\"fill-color\":\"#ff0000\"}"), data().feature(POLYGON, Map.of(), ring));

        assertPixel(RED, image, 50, 20);
        assertPixel(RED, image, 250, 250);
        assertPixel(BLUE, image, 150, 150);
        assertPixel(BLUE, image, 102, 198);
        assertPixel(RED, image, 98, 150);
    }

    @Test
    public void testFillOpacityAndZoomRange() throws IOException {
        TileBuilder tile = data().feature(POLYGON, Map.of(), polygon(100, 100, 200, 100, 200, 200, 100, 200));

        // style zoom 11: half way between 10 and 12
        BufferedImage image = paint(layer("fill", "\"paint\":{\"fill-color\":\"#ff0000\"," +
                "\"fill-opacity\":[\"interpolate\",[\"linear\"],[\"zoom\"],10,0,12,1]}"), tile);
        assertPixelNear(0x800080, image, 150, 150);

        assertPixel(BLUE, paint(layer("fill", "\"paint\":{\"fill-color\":\"#ff0000\",\"fill-opacity\":0}"), tile), 150, 150);
        assertPixel(BLUE, paint(layer("fill", "\"minzoom\":11.5,\"paint\":{\"fill-color\":\"#ff0000\"}"), tile), 150, 150);
        assertPixel(BLUE, paint(layer("fill", "\"maxzoom\":11,\"paint\":{\"fill-color\":\"#ff0000\"}"), tile), 150, 150);
        assertPixel(RED, paint(layer("fill", "\"minzoom\":11,\"maxzoom\":11.5,\"paint\":{\"fill-color\":\"#ff0000\"}"), tile), 150, 150);
    }

    @Test
    public void testFillColorsAndOrderPerFeature() throws IOException {
        String paint = "\"paint\":{\"fill-color\":[\"match\",[\"get\",\"kind\"],1,\"#ff0000\",2,\"#00ff00\",\"#ffffff\"]}";
        TileBuilder tile = data()
                .feature(POLYGON, Map.of("kind", 1, "order", 5), polygon(100, 100, 300, 100, 300, 300, 100, 300))
                .feature(POLYGON, Map.of("kind", 2, "order", 3), polygon(200, 200, 400, 200, 400, 400, 200, 400))
                .feature(POLYGON, Map.of("kind", 3, "order", 4), polygon(250, 50, 450, 50, 450, 250, 250, 250));

        // in the order of the tile: the later one on top
        BufferedImage image = paint(layer("fill", paint), tile);
        assertPixel(RED, image, 150, 150);
        assertPixel(GREEN, image, 220, 280);
        assertPixel(WHITE, image, 280, 220);
        assertPixel(WHITE, image, 280, 150);

        // sorted: green (3) below white (4) below red (5)
        image = paint(layer("fill", "\"layout\":{\"fill-sort-key\":[\"to-number\",[\"get\",\"order\"]]}," + paint), tile);
        assertPixel(RED, image, 220, 280);
        assertPixel(RED, image, 280, 220);
        assertPixel(WHITE, image, 350, 220);
        assertPixel(GREEN, image, 350, 350);
    }

    @Test
    public void testFillPattern() throws IOException {
        // a chessboard with fields of two by two pixels, red in the upper left corner
        BufferedImage sheet = new BufferedImage(6, 4, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++)
                sheet.setRGB(2 + x, y, (x < 2) == (y < 2) ? 0xffff0000 : 0xff00ff00);
        }
        sprite = new Sprite(JavaTileRenderer.parseJson("{\"checks\":{\"x\":2,\"y\":0,\"width\":4,\"height\":4,\"pixelRatio\":1}}"), sheet);
        TileBuilder tile = data().feature(POLYGON, Map.of(), polygon(100, 100, 200, 100, 200, 200, 100, 200));
        String pattern = layer("fill", "\"paint\":{\"fill-pattern\":\"checks\"}");

        // the pattern starts at the corner of the tile and repeats every four pixels
        BufferedImage image = paint(pattern, tile);
        assertPixel(RED, image, 152, 152);
        assertPixel(RED, image, 153, 153);
        assertPixel(GREEN, image, 154, 152);
        assertPixel(GREEN, image, 152, 155);
        assertPixel(RED, image, 154, 154);
        assertPixel(BLUE, image, 50, 50);

        // twice the resolution: every field becomes four by four pixels, with soft edges
        image = paint(TileBlock.of(12, 2162, 1340, 512, 2.0, 1, 18), pattern, tile);
        assertPixel(RED, image, 305, 305);
        assertPixel(RED, image, 306, 306);
        assertPixel(GREEN, image, 309, 305);
        assertPixel(GREEN, image, 306, 310);
        assertPixel(RED, image, 310, 309);

        // without the image nothing is drawn, a color is no replacement
        assertPixel(BLUE, paint(layer("fill", "\"paint\":{\"fill-pattern\":\"missing\",\"fill-color\":\"#ff0000\"}"), tile), 150, 150);
        sprite = null;
        assertPixel(BLUE, paint(pattern, tile), 150, 150);
    }

    @Test
    public void testLineWidth() throws IOException {
        TileBuilder tile = data().feature(LINE, Map.of(), line(50, 100, 450, 100));
        String line = layer("line", "\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":10}");

        BufferedImage image = paint(line, tile);
        assertPixel(RED, image, 250, 96);
        assertPixel(RED, image, 250, 100);
        assertPixel(RED, image, 250, 104);
        assertPixel(BLUE, image, 250, 94);
        assertPixel(BLUE, image, 250, 106);
        // ends flat
        assertPixel(BLUE, image, 48, 100);
        assertPixel(RED, image, 51, 100);

        // twice the resolution: the map and the line are twice as large
        image = paint(TileBlock.of(12, 2162, 1340, 512, 2.0, 1, 18), line, tile);
        assertEquals(1024, image.getWidth());
        assertPixel(RED, image, 500, 191);
        assertPixel(RED, image, 500, 209);
        assertPixel(BLUE, image, 500, 188);
        assertPixel(BLUE, image, 500, 212);
    }

    @Test
    public void testLineDefaultsAndCaps() throws IOException {
        TileBuilder tile = data().feature(LINE, Map.of(), line(50, 100, 450, 100));

        // black and one pixel wide
        BufferedImage image = paint(layer("line", "\"paint\":{}"), tile);
        assertPixelNear(0x000080, image, 250, 100);
        assertPixelNear(0x000080, image, 250, 99);
        assertPixel(BLUE, image, 250, 98);
        assertPixel(BLUE, image, 250, 101);

        image = paint(layer("line", "\"layout\":{\"line-cap\":\"round\"},\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":10}"), tile);
        assertPixel(RED, image, 47, 100);
        assertPixel(BLUE, image, 45, 95);
        assertPixel(BLUE, image, 44, 100);

        image = paint(layer("line", "\"layout\":{\"line-cap\":\"square\"},\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":10}"), tile);
        assertPixel(RED, image, 45, 95);
        assertPixel(BLUE, image, 44, 100);
    }

    @Test
    public void testLineWidthPerFeatureAndFilter() throws IOException {
        BufferedImage image = paint(layer("line", "\"filter\":[\"!\",[\"in\",\"_t1\",[\"get\",\"tags\"]]]," +
                        "\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":[\"match\",[\"get\",\"class\"],1,10,2,4,0]}"),
                data().feature(LINE, Map.of("class", 1, "tags", ""), line(50, 100, 450, 100))
                        .feature(LINE, Map.of("class", 2, "tags", ""), line(50, 200, 450, 200))
                        .feature(LINE, Map.of("class", 3, "tags", ""), line(50, 300, 450, 300))
                        .feature(LINE, Map.of("class", 1, "tags", "_t1"), line(50, 400, 450, 400))
                        .feature(POINT, Map.of("class", 1, "tags", ""), point(250, 450))
                        // the outline of an area is a line as well
                        .feature(POLYGON, Map.of("class", 2, "tags", ""), polygon(20, 20, 40, 20, 40, 40, 20, 40)));

        assertPixel(RED, image, 250, 96);
        assertPixel(RED, image, 250, 199);
        assertPixel(BLUE, image, 250, 196);
        assertPixel(BLUE, image, 250, 300);
        assertPixel(BLUE, image, 250, 400);
        assertPixel(BLUE, image, 250, 450);
        assertPixel(RED, image, 30, 20);
        assertPixel(RED, image, 20, 30);
        assertPixel(BLUE, image, 30, 30);
    }

    @Test
    public void testLineOpacity() throws IOException {
        // two lines that cross: the crossing is not darker than the rest
        BufferedImage image = paint(layer("line", "\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":20,\"line-opacity\":0.5}"),
                data().feature(LINE, Map.of(), line(50, 100, 450, 100)).feature(LINE, Map.of(), line(250, 20, 250, 180)));

        assertPixelNear(0x800080, image, 100, 100);
        assertPixelNear(0x800080, image, 250, 40);
        assertPixelNear(0x800080, image, 250, 100);
    }

    @Test
    public void testDashes() throws IOException {
        // in line widths: 30 pixels on, 20 off
        BufferedImage image = paint(layer("line", "\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":10,\"line-dasharray\":[3,2]}"),
                data().feature(LINE, Map.of(), line(100, 100, 400, 100)));

        assertPixel(RED, image, 102, 100);
        assertPixel(RED, image, 128, 100);
        assertPixel(BLUE, image, 132, 100);
        assertPixel(BLUE, image, 148, 100);
        assertPixel(RED, image, 152, 100);
        assertPixel(RED, image, 178, 100);
        assertPixel(BLUE, image, 182, 100);
    }

    @Test
    public void testEdgesWithACoveredGap() throws IOException {
        // the edge of a road and the road itself, as wide as the gap
        String filter = "\"filter\":[\"==\",[\"get\",\"class\"],\"road\"],";
        BufferedImage image = paint(
                layer("line", filter + "\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":2,\"line-gap-width\":10}") +
                        layer("line", filter + "\"paint\":{\"line-color\":\"#ffffff\",\"line-width\":10}"),
                data().feature(LINE, Map.of("class", "road"), line(50, 100, 450, 100)));

        assertPixel(WHITE, image, 250, 100);
        assertPixel(WHITE, image, 250, 96);
        assertPixel(WHITE, image, 250, 104);
        assertPixel(RED, image, 250, 94);
        assertPixel(RED, image, 250, 105);
        assertPixel(RED, image, 250, 106);
        assertPixel(BLUE, image, 250, 92);
        assertPixel(BLUE, image, 250, 107);
    }

    @Test
    public void testEdgesWithAGapThatShowsWhatIsBelow() throws IOException {
        // no layer covers the gap: the area below must stay visible between the two edges
        BufferedImage image = paint(
                layer("fill", "\"filter\":[\"==\",[\"get\",\"class\"],\"land\"],\"paint\":{\"fill-color\":\"#00ff00\"}") +
                        layer("line", "\"filter\":[\"==\",[\"get\",\"class\"],\"tunnel\"]," +
                                "\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":2,\"line-gap-width\":10}"),
                data().feature(POLYGON, Map.of("class", "land"), polygon(0, 0, 300, 0, 300, 300, 0, 300))
                        .feature(LINE, Map.of("class", "tunnel"), line(50, 100, 450, 100)));

        assertPixel(GREEN, image, 250, 100);
        assertPixel(GREEN, image, 250, 96);
        assertPixel(GREEN, image, 250, 104);
        assertPixel(RED, image, 250, 94);
        assertPixel(RED, image, 250, 105);
        assertPixel(GREEN, image, 250, 92);
        assertPixel(GREEN, image, 250, 108);
        assertPixel(BLUE, image, 400, 100);
        assertPixel(RED, image, 400, 94);
        assertPixel(GREEN, image, 20, 100);
    }

    @Test
    public void testHalfTransparentEdgesWithDashes() throws IOException {
        BufferedImage image = paint(layer("line", "\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":2,\"line-gap-width\":10," +
                        "\"line-opacity\":0.5,\"line-dasharray\":[10,10]}"),
                data().feature(LINE, Map.of(), line(100, 100, 400, 100)));

        // 20 pixels on, 20 off
        assertPixelNear(0x800080, image, 110, 94);
        assertPixelNear(0x800080, image, 110, 105);
        assertPixel(BLUE, image, 110, 100);
        assertPixel(BLUE, image, 130, 94);
        assertPixelNear(0x800080, image, 150, 94);
    }

    @Test
    public void testLineOffset() throws IOException {
        TileBuilder tile = data().feature(LINE, Map.of(), line(50, 100, 450, 100));

        // positive is to the right in the direction of the line: below a line that runs east
        BufferedImage image = paint(layer("line", "\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":4,\"line-offset\":10}"), tile);
        assertPixel(RED, image, 250, 110);
        assertPixel(BLUE, image, 250, 100);
        assertPixel(BLUE, image, 250, 90);

        image = paint(layer("line", "\"paint\":{\"line-color\":\"#ff0000\",\"line-width\":4,\"line-offset\":-10}"), tile);
        assertPixel(RED, image, 250, 90);
        assertPixel(BLUE, image, 250, 100);
        assertPixel(BLUE, image, 250, 110);
    }

    private static List<String> describe(Path2D path) {
        List<String> result = new ArrayList<>();
        double[] coordinates = new double[6];
        for (PathIterator iterator = path.getPathIterator(null); !iterator.isDone(); iterator.next()) {
            int type = iterator.currentSegment(coordinates);
            result.add((type == PathIterator.SEG_MOVETO ? "M" : "L") + Math.round(coordinates[0] * 100) / 100.0 + "," + Math.round(coordinates[1] * 100) / 100.0);
        }
        return result;
    }

    @Test
    public void testOffsetAroundCorners() {
        // east, then south: the right side is the inner side of the turn
        Path2D path = new Path2D.Double();
        TilePainter.appendOffset(path, new double[]{0, 0, 100, 0, 100, 0, 100, 100}, 10);
        assertEquals(List.of("M0.0,10.0", "L90.0,10.0", "L90.0,100.0"), describe(path));

        path = new Path2D.Double();
        TilePainter.appendOffset(path, new double[]{0, 0, 100, 0, 100, 100}, -10);
        assertEquals(List.of("M0.0,-10.0", "L110.0,-10.0", "L110.0,100.0"), describe(path));

        // a turn back gets a flat corner instead of a long tip
        path = new Path2D.Double();
        TilePainter.appendOffset(path, new double[]{0, 0, 100, 0, 0, 0}, 10);
        assertEquals(List.of("M0.0,10.0", "L100.0,10.0", "L100.0,-10.0", "L0.0,-10.0"), describe(path));

        // nothing to draw beside a single point
        path = new Path2D.Double();
        TilePainter.appendOffset(path, new double[]{5, 5, 5, 5}, 10);
        assertEquals(List.of(), describe(path));
    }

    @Test
    public void testRaster() throws IOException {
        BufferedImage red = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 4; i++)
            red.setRGB(i % 2, i / 2, 0xffff0000);
        rasters.add(new TilePainter.Raster(red, 256, 0, 256));
        String relief = ",{\"id\":\"relief\",\"type\":\"raster\",\"source\":\"relief\",\"paint\":{\"raster-opacity\":%s}}";

        BufferedImage image = paint(relief.formatted("1"), data());
        assertPixel(RED, image, 258, 2);
        assertPixel(RED, image, 510, 254);
        assertPixel(BLUE, image, 254, 2);
        assertPixel(BLUE, image, 258, 258);

        assertPixelNear(0x4000bf, paint(relief.formatted("0.25"), data()), 300, 100);
        assertPixel(BLUE, paint(relief.formatted("0"), data()), 300, 100);
        // the layers above cover it
        image = paint(relief.formatted("1") + layer("fill", "\"paint\":{\"fill-color\":\"#00ff00\"}"),
                data().feature(POLYGON, Map.of(), polygon(300, 50, 400, 50, 400, 150, 300, 150)));
        assertPixel(GREEN, image, 350, 100);
        assertPixel(RED, image, 450, 100);
    }

    @Test
    public void testBlockThatIsAPartOfTheVectorTile() throws IOException {
        // three zoom levels beyond the source: the vector tile is 8 map tiles of 256 pixels wide
        TileBlock block = TileBlock.of(21, (1081 << 10) + 5, (670 << 10) + 6, 256, 1.0, 1, 18);
        // in a tile with 512 coordinates the block shows 128 of them from 256/384 on, four times as large
        BufferedImage image = paint(block, layer("fill", "\"paint\":{\"fill-color\":\"#ff0000\"}") +
                        layer("line", "\"paint\":{\"line-color\":\"#00ff00\",\"line-width\":8}"),
                data().feature(POLYGON, Map.of(), polygon(266, 394, 276, 394, 276, 404, 266, 404))
                        .feature(POLYGON, Map.of(), polygon(0, 0, 250, 0, 250, 380, 0, 380))
                        .feature(LINE, Map.of(), line(0, 500, 512, 500)));

        assertEquals(512, image.getWidth());
        // the area from 40 to 80, with its outline as a line around it
        assertPixel(RED, image, 50, 50);
        assertPixel(RED, image, 70, 70);
        assertPixel(GREEN, image, 42, 60);
        assertPixel(BLUE, image, 30, 60);
        assertPixel(BLUE, image, 90, 60);
        assertPixel(BLUE, image, 2, 2);
        // the line at coordinate 500 is at pixel (500 - 384) * 4, and as wide as everywhere
        assertPixel(GREEN, image, 300, 464);
        assertPixel(GREEN, image, 300, 461);
        assertPixel(GREEN, image, 300, 467);
        assertPixel(BLUE, image, 300, 458);
        assertPixel(BLUE, image, 300, 470);
    }

    @Test
    public void testLayerOrderAndUnknownSourceLayer() throws IOException {
        TileBuilder tile = data().feature(POLYGON, Map.of(), polygon(100, 100, 200, 100, 200, 200, 100, 200));

        BufferedImage image = paint(layer("fill", "\"paint\":{\"fill-color\":\"#ff0000\"}") +
                ",{\"id\":\"other\",\"type\":\"fill\",\"source\":\"map\",\"source-layer\":\"missing\",\"paint\":{\"fill-color\":\"#ffffff\"}}" +
                layer("fill", "\"paint\":{\"fill-color\":\"#00ff00\"},\"filter\":[\"has\",\"top\"]"), tile);
        assertPixel(RED, image, 150, 150);

        image = paint(layer("fill", "\"paint\":{\"fill-color\":\"#ff0000\"}") +
                layer("fill", "\"paint\":{\"fill-color\":\"#00ff00\"}"), tile);
        assertPixel(GREEN, image, 150, 150);
        assertEquals(BLACK, pixel(paint("", data()), 0, 0) & 0xffff00);
    }
}
