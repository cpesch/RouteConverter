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

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.line;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.point;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.polygon;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.LINE;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POINT;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POLYGON;

/**
 * Draws a small map that is made here and compares it with stored images, to notice when the look of
 * the map changes.
 * <p>
 * The map has everything but texts, as their letters depend on the fonts of the system. When a change
 * is wanted, run the test with <code>-DupdateReferenceImages=true</code>, look at the new images in
 * <code>src/test/resources</code> and commit them.
 *
 * @author Christian Pesch
 */

public class ReferenceImageTest {
    private static final String DIRECTORY = "src/test/resources/slash/navigation/maps/vectortiles/java2d/";
    // a pixel may differ this much in each color, for the rounding of other processors
    private static final int TOLERANCE = 6;

    private static final String LAYERS =
            "{\"id\":\"background\",\"type\":\"background\",\"paint\":{\"background-color\":\"#f8f8f8\"}}," +
                    "{\"id\":\"relief\",\"type\":\"raster\",\"source\":\"relief\",\"paint\":{\"raster-opacity\":0.5}}" +
                    layer("water", "fill", "area", "water", "\"paint\":{\"fill-color\":\"#c2e2ff\",\"fill-antialias\":false}") +
                    layer("wood", "fill", "area", "wood", "\"paint\":{\"fill-color\":\"#d0ebc8\",\"fill-opacity\":0.8}") +
                    layer("wood-pattern", "fill", "area", "wood", "\"paint\":{\"fill-pattern\":\"tree\"}") +
                    layer("ferry", "line", "road", "ferry", "\"paint\":{\"line-color\":\"#4c7ed4\",\"line-width\":1.5,\"line-dasharray\":[4,3]}") +
                    layer("tunnel-casing", "line", "road", "tunnel", "\"layout\":{\"line-join\":\"round\"}," +
                            "\"paint\":{\"line-color\":\"#8a8a8a\",\"line-width\":1,\"line-gap-width\":6,\"line-opacity\":0.5,\"line-dasharray\":[3,2]}") +
                    layer("road-casing", "line", "road", "main", "\"layout\":{\"line-cap\":\"round\",\"line-join\":\"round\"}," +
                            "\"paint\":{\"line-color\":\"#b5884a\",\"line-width\":1,\"line-gap-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],8,2,14,10]}") +
                    layer("road", "line", "road", "main", "\"layout\":{\"line-cap\":\"round\",\"line-join\":\"round\"}," +
                            "\"paint\":{\"line-color\":\"#f8c56c\",\"line-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],8,2,14,10]}") +
                    layer("scenic", "line", "road", "main", "\"layout\":{\"line-join\":\"round\"}," +
                            "\"paint\":{\"line-color\":\"#84ab3c\",\"line-width\":3,\"line-offset\":7}") +
                    layer("path", "line", "road", "path", "\"layout\":{\"line-join\":\"miter\"},\"paint\":{\"line-color\":\"#7a7a7a\",\"line-width\":1}") +
                    ",{\"id\":\"sight\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"sight\"," +
                    "\"layout\":{\"icon-image\":[\"get\",\"kind\"],\"icon-anchor\":\"bottom\",\"icon-padding\":2}}";

    private static String layer(String id, String type, String sourceLayer, String kind, String rest) {
        return ",{\"id\":\"" + id + "\",\"type\":\"" + type + "\",\"source\":\"map\",\"source-layer\":\"" + sourceLayer + "\"," +
                "\"filter\":[\"==\",[\"get\",\"kind\"],\"" + kind + "\"]," + rest + "}";
    }

    private static Map<String, Object> kind(String kind) {
        return Map.of("kind", kind);
    }

    private static VectorTile createTile() throws IOException {
        return VectorTile.decode(new TileBuilder()
                .layer("area", 4096)
                .feature(POLYGON, kind("water"), polygon(0, 2600, 900, 2500, 1700, 2900, 2600, 2700, 4096, 3100, 4096, 4096, 0, 4096))
                .feature(POLYGON, kind("wood"), polygon(300, 300, 1900, 200, 2300, 1300, 1200, 2100, 200, 1500))
                .feature(POLYGON, kind("wood"), polygon(2900, 400, 3900, 500, 3700, 1500, 2800, 1300))
                .layer("road", 4096)
                .feature(LINE, kind("main"), line(-200, 1900, 700, 1700, 1500, 2300, 2400, 1700, 3300, 2000, 4300, 1500))
                .feature(LINE, kind("main"), line(2400, 1700, 2500, 900, 3100, 100, 3000, -200))
                .feature(LINE, kind("tunnel"), line(700, 1700, 900, 900, 1600, 500, 2500, 900))
                .feature(LINE, kind("path"), line(300, 3900, 600, 3300, 1100, 3600, 1500, 3100, 2100, 3500, 2500, 3000))
                .feature(LINE, kind("ferry"), line(900, 2500, 1600, 3300, 2900, 3700, 4096, 3600))
                .layer("sight", 4096)
                .feature(POINT, kind("tower"), point(1000, 1000))
                .feature(POINT, kind("tower"), point(3300, 900))
                // too close to the one before
                .feature(POINT, kind("tower"), point(3320, 920))
                .build());
    }

    private static BufferedImage createImage(int size, PixelColor color) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++)
                image.setRGB(x, y, color.at(x, y));
        }
        return image;
    }

    private interface PixelColor {
        int at(int x, int y);
    }

    private static TilePainter.Resources createResources(TileBlock block) {
        // a small tree on nothing, a red tower, and hills that get lighter to the right
        BufferedImage sheet = new BufferedImage(32, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = sheet.createGraphics();
        graphics.drawImage(createImage(16, (x, y) -> Math.hypot(x - 8, y - 8) < 3 ? 0xff7fbf6f : 0), 0, 0, null);
        graphics.drawImage(createImage(16, (x, y) -> x >= 5 && x < 11 ? 0xffc03020 : 0), 16, 0, null);
        graphics.dispose();
        Sprite sprite = new Sprite(Map.of("tree", Map.of("x", 0, "y", 0, "width", 16, "height", 16, "pixelRatio", 1),
                "tower", Map.of("x", 16, "y", 0, "width", 16, "height", 16, "pixelRatio", 1)), sheet);
        BufferedImage relief = createImage(64, (x, y) -> new Color(120 + 2 * x, 120 + 2 * x, 100 + y).getRGB());
        return new TilePainter.Resources() {
            public Sprite.Image getImage(String name) {
                return sprite.getImage(name);
            }

            public List<TilePainter.Raster> getRasters(Style.Source source) {
                return List.of(new TilePainter.Raster(relief, 0, 0, block.size()));
            }
        };
    }

    private static BufferedImage paint(TileBlock block, int bands) throws IOException {
        Style style = StyleTest.parse(LAYERS);
        TilePainter painter = new TilePainter(style);
        BufferedImage image = new BufferedImage(block.size(), block.size(), BufferedImage.TYPE_INT_RGB);
        List<TilePainter.Command> commands = painter.prepare(block, style.getSource("map"), createTile(), createResources(block));
        painter.paint(image, commands, bands);
        return image;
    }

    /**
     * @return how many pixels differ by more than the tolerance
     */
    private static int compare(BufferedImage expected, BufferedImage actual) {
        assertEquals(expected.getWidth(), actual.getWidth());
        assertEquals(expected.getHeight(), actual.getHeight());
        int result = 0;
        for (int y = 0; y < expected.getHeight(); y++) {
            for (int x = 0; x < expected.getWidth(); x++) {
                int first = expected.getRGB(x, y), second = actual.getRGB(x, y);
                for (int shift = 0; shift <= 16; shift += 8) {
                    if (Math.abs((first >> shift & 0xff) - (second >> shift & 0xff)) > TOLERANCE) {
                        result++;
                        break;
                    }
                }
            }
        }
        return result;
    }

    private void assertLooksLike(String name, TileBlock block) throws IOException {
        BufferedImage actual = paint(block, 1);
        File file = new File(DIRECTORY + name);
        if (Boolean.getBoolean("updateReferenceImages")) {
            assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
            ImageIO.write(actual, "png", file);
            return;
        }

        BufferedImage expected;
        try (InputStream inputStream = getClass().getResourceAsStream(name)) {
            assertNotNull(inputStream, "no reference image " + name);
            expected = ImageIO.read(inputStream);
        }
        int different = compare(expected, actual);
        if (different > 0) {
            File directory = new File("target");
            File written = new File(directory.isDirectory() ? directory : new File(System.getProperty("java.io.tmpdir")), "actual-" + name);
            ImageIO.write(actual, "png", written);
            assertEquals(0, different, "pixels differ from " + name + ", see " + written.getAbsolutePath());
        }
    }

    @Test
    public void testMapAtLargeScale() throws IOException {
        // one vector tile for four map tiles of 256 pixels at style zoom 11
        assertLooksLike("reference-zoom12.png", TileBlock.of(12, 2162, 1340, 256, 1.0, 1, 18));
    }

    @Test
    public void testMapAtHighResolution() throws IOException {
        // twice the pixels for each logical pixel
        assertLooksLike("reference-zoom9-2x.png", TileBlock.of(9, 270, 167, 512, 2.0, 1, 18));
    }

    @Test
    public void testPartOfAVectorTileBeyondItsLastZoom() throws IOException {
        // a quarter of the vector tile of zoom 18
        assertLooksLike("reference-zoom20.png", TileBlock.of(20, 553473, 343041, 256, 1.0, 1, 18));
    }

    @Test
    public void testBandsGiveTheSameImage() throws IOException {
        TileBlock block = TileBlock.of(12, 2162, 1340, 256, 1.0, 1, 18);
        BufferedImage whole = paint(block, 1);

        for (int bands : new int[]{2, 3, 4, 7}) {
            BufferedImage banded = paint(block, bands);
            for (int y = 0; y < whole.getHeight(); y++) {
                for (int x = 0; x < whole.getWidth(); x++)
                    assertEquals(whole.getRGB(x, y), banded.getRGB(x, y), bands + " bands differ at " + x + "/" + y);
            }
        }
    }
}
