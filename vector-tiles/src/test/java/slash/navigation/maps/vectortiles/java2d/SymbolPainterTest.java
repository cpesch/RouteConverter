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

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.line;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.point;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.polygon;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.LINE;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POINT;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POLYGON;

/**
 * Tests for {@link SymbolPainter}: draws tiles that are made here and looks where the colors of texts
 * and icons are.
 * <p>
 * The block is 512 pixels wide and shows a vector tile with 512 coordinates, so that coordinates,
 * logical pixels and pixels are the same. The background is blue.
 *
 * @author Christian Pesch
 */

public class SymbolPainterTest {
    private static final int RED = 0xff0000, GREEN = 0x00ff00, WHITE = 0xffffff, BLACK = 0x000000;
    private static final String BACKGROUND = "{\"id\":\"background\",\"type\":\"background\",\"paint\":{\"background-color\":\"#0000ff\"}}";
    private static final TileBlock BLOCK = TileBlock.of(12, 2162, 1340, 256, 1.0, 1, 18);
    private static final String RED_TEXT = "\"paint\":{\"text-color\":\"#ff0000\"}";
    private static final String COLORED_TEXT = "\"paint\":{\"text-color\":[\"match\",[\"get\",\"color\"],\"green\",\"#00ff00\",\"#ff0000\"]}";

    private Sprite sprite;

    private static String symbols(String id, String layout, String paint) {
        return ",{\"id\":\"" + id + "\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"data\"," +
                "\"layout\":{\"text-field\":[\"get\",\"name\"],\"text-font\":[\"Noto Sans Bold\"],\"text-size\":24" +
                (layout.isEmpty() ? "" : "," + layout) + "}," + paint + "}";
    }

    private BufferedImage paint(String layers, TileBuilder tile) throws IOException {
        Style style = StyleTest.parse(BACKGROUND + layers);
        BufferedImage image = new BufferedImage(BLOCK.size(), BLOCK.size(), BufferedImage.TYPE_INT_RGB);
        new TilePainter(style).paint(image, BLOCK, style.getSource("map"), VectorTile.decode(tile.build()), new TilePainter.Resources() {
            public Sprite.Image getImage(String name) {
                return sprite != null ? sprite.getImage(name) : null;
            }

            public List<TilePainter.Raster> getRasters(Style.Source source) {
                return List.of();
            }
        });
        return image;
    }

    private static TileBuilder data() {
        return new TileBuilder().layer("data", 512);
    }

    private static Map<String, Object> name(String name) {
        return Map.of("name", name);
    }

    /**
     * @return the smallest rectangle around all pixels of the color, null if there is none
     */
    private static Rectangle find(BufferedImage image, int color) {
        Rectangle result = null;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xffffff) == color) {
                    if (result == null)
                        result = new Rectangle(x, y, 1, 1);
                    else
                        result.add(new Rectangle(x, y, 1, 1));
                }
            }
        }
        return result;
    }

    private void createSprite(int width, int height) {
        BufferedImage sheet = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = sheet.createGraphics();
        graphics.setColor(new java.awt.Color(GREEN));
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        // a name that parsers of JSON take for a number
        sprite = new Sprite(Map.of(33, Map.of("x", 0, "y", 0, "width", width, "height", height, "pixelRatio", 1)), sheet);
    }

    @Test
    public void testTextAtAPoint() throws IOException {
        BufferedImage image = paint(symbols("label", "", RED_TEXT), data().feature(POINT, name("HIH"), point(256, 200)));

        Rectangle text = find(image, RED);
        assertNotNull(text);
        // around the point, about as high as capital letters
        assertEquals(256, text.getCenterX(), 3);
        assertEquals(200, text.getCenterY(), 4);
        assertTrue(text.height > 12 && text.height < 24, text.toString());
        assertTrue(text.width > 30 && text.width < 70, text.toString());
    }

    @Test
    public void testNumbersUppercaseAndNoText() throws IOException {
        BufferedImage number = paint(symbols("label", "", RED_TEXT), data().feature(POINT, Map.of("name", 7), point(256, 200)));
        BufferedImage text = paint(symbols("label", "", RED_TEXT), data().feature(POINT, name("7"), point(256, 200)));
        assertEquals(find(text, RED), find(number, RED));

        BufferedImage upper = paint(symbols("label", "\"text-transform\":\"uppercase\"", RED_TEXT), data().feature(POINT, name("hih"), point(256, 200)));
        BufferedImage capitals = paint(symbols("label", "", RED_TEXT), data().feature(POINT, name("HIH"), point(256, 200)));
        assertEquals(find(capitals, RED), find(upper, RED));

        assertNull(find(paint(symbols("label", "", RED_TEXT), data().feature(POINT, Map.of("other", "x"), point(256, 200))), RED));
    }

    @Test
    public void testHalo() throws IOException {
        BufferedImage image = paint(symbols("label", "", "\"paint\":{\"text-color\":\"#ff0000\",\"text-halo-color\":\"#ffffff\",\"text-halo-width\":3}"),
                data().feature(POINT, name("HIH"), point(256, 200)));

        Rectangle text = find(image, RED), halo = find(image, WHITE);
        assertNotNull(halo);
        assertTrue(halo.contains(text), halo + " around " + text);
        assertEquals(text.width + 6, halo.width, 2);
    }

    @Test
    public void testTextInSeveralLines() throws IOException {
        // 2 text sizes wide at most: narrower than two of the words in every font
        BufferedImage image = paint(symbols("label", "\"text-max-width\":2", RED_TEXT), data().feature(POINT, name("HIH HIH HIH"), point(256, 200)));

        Rectangle text = find(image, RED);
        assertEquals(200, text.getCenterY(), 5);
        // three lines of 1.2 text sizes
        assertTrue(text.height > 60 && text.height < 3 * 1.2 * 24, text.toString());
        assertTrue(text.width < 72, text.toString());
    }

    @Test
    public void testDirectionOfALetterInABend() {
        // to the right, then down
        SymbolPainter.Track track = new SymbolPainter.Track(new double[]{0, 0, 100, 0, 100, 100}, 0, 0);

        assertEquals(0, track.getDirection(50, 20, 9), 0.001);
        assertEquals(Math.PI / 2, track.getDirection(150, 20, 9), 0.001);
        // across the corner: in between, and not one of the two
        assertEquals(Math.PI / 4, track.getDirection(100, 20, 9), 0.001);
        assertEquals(Math.atan2(5, 15), track.getDirection(95, 20, 9), 0.001);
        // cut at the ends of the line
        assertEquals(0, track.getDirection(0, 20, 9), 0.001);
        assertEquals(9, new SymbolPainter.Track(new double[]{5, 5, 5, 5}, 0, 0).getDirection(0, 20, 9), 0.001);
    }

    @Test
    public void testLayoutFromLeftToRightAsSeen() {
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 20);
        assertEquals(1, SymbolPainter.layout(font, "Hauptstraße 5").size());

        // Arabic, read from right to left, then a number, read from left to right: seen first
        List<java.awt.font.GlyphVector> mixed = SymbolPainter.layout(font, "\u0634\u0627\u0631\u0639 12");
        assertEquals(2, mixed.size());
        assertEquals(2, mixed.get(0).getNumGlyphs());
        assertTrue(mixed.get(1).getNumGlyphs() >= 4, mixed.get(1).getNumGlyphs() + " glyphs");
    }

    @Test
    public void testWrap() {
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 20);
        double word = font.getStringBounds("word", new java.awt.font.FontRenderContext(null, true, true)).getWidth();

        assertEquals(List.of("word word word"), SymbolPainter.wrap("word word word", font, 4 * word));
        assertEquals(List.of("word word", "word word"), SymbolPainter.wrap("word word word word", font, 3.5 * word));
        assertEquals(List.of("word", "word", "word"), SymbolPainter.wrap("word word word", font, word));
        assertEquals(List.of("wordwordword"), SymbolPainter.wrap("wordwordword", font, word));
        assertEquals(List.of("word", "word"), SymbolPainter.wrap("word\nword", font, 10 * word));
        // also after hyphens
        // which of two possible breaks is the more even one depends on the letters of the font, so there is just one here
        assertEquals(List.of("word-", "word", "word"), SymbolPainter.wrap("word-word word", font, 1.5 * word));
        assertEquals(List.of("word -word"), SymbolPainter.wrap("word -word", font, 10 * word));
    }

    @Test
    public void testTextsDoNotOverlap() throws IOException {
        BufferedImage image = paint(symbols("label", "", COLORED_TEXT), data()
                .feature(POINT, name("HIH"), point(256, 200))
                .feature(POINT, Map.of("name", "HIH", "color", "green"), point(270, 205))
                .feature(POINT, Map.of("name", "HIH", "color", "green"), point(256, 400)));

        assertNotNull(find(image, RED));
        // the first one stays, the second one is left out, the third one has room
        Rectangle green = find(image, GREEN);
        assertEquals(400, green.getCenterY(), 4);
        assertTrue(green.height < 24, green.toString());
    }

    @Test
    public void testPaddingKeepsTextsApart() throws IOException {
        TileBuilder tile = data().feature(POINT, name("HIH"), point(256, 200))
                .feature(POINT, Map.of("name", "HIH", "color", "green"), point(256, 235));

        assertNotNull(find(paint(symbols("label", "\"text-padding\":1", COLORED_TEXT), tile), GREEN));
        assertNull(find(paint(symbols("label", "\"text-padding\":10", COLORED_TEXT), tile), GREEN));
    }

    @Test
    public void testLastLayerAndSmallestSortKeyGoFirst() throws IOException {
        String green = symbols("first", "", "\"paint\":{\"text-color\":\"#00ff00\"}");
        BufferedImage layers = paint(green + symbols("last", "", RED_TEXT), data().feature(POINT, name("HIH"), point(256, 200)));
        assertNotNull(find(layers, RED));
        assertNull(find(layers, GREEN));

        BufferedImage sorted = paint(symbols("label", "\"symbol-sort-key\":[\"get\",\"rank\"]", COLORED_TEXT), data()
                .feature(POINT, Map.of("name", "HIH", "rank", 2), point(256, 200))
                .feature(POINT, Map.of("name", "HIH", "rank", 1, "color", "green"), point(260, 200)));
        assertNotNull(find(sorted, GREEN));
        assertNull(find(sorted, RED));
    }

    @Test
    public void testNoHaloWithoutAColor() throws IOException {
        BufferedImage image = paint(symbols("label", "", "\"paint\":{\"text-color\":\"#ff0000\",\"text-halo-width\":3}"),
                data().feature(POINT, name("HIH"), point(256, 200)));

        // nothing black around the letters
        assertNotNull(find(image, RED));
        assertNull(find(image, BLACK));
    }

    @Test
    public void testLetterSpacing() throws IOException {
        TileBuilder tile = data().feature(POINT, name("HIH"), point(256, 200));
        Rectangle narrow = find(paint(symbols("label", "", RED_TEXT), tile), RED);
        Rectangle wide = find(paint(symbols("label", "\"text-letter-spacing\":0.5", RED_TEXT), tile), RED);

        // half a text size more after each of the letters, the last one is not seen
        assertEquals(narrow.width + 2 * 12, wide.width, 3);
        assertEquals(narrow.height, wide.height);
        assertEquals(256, wide.getCenterX(), 8);
    }

    @Test
    public void testIconIsTurnedAndFaint() throws IOException {
        createSprite(40, 10);
        String layer = ",{\"id\":\"icon\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"data\"," +
                "\"layout\":{\"icon-image\":\"33\"%s}%s}";
        TileBuilder tile = data().feature(POINT, Map.of(), point(256, 200));

        assertEquals(new Rectangle(236, 195, 40, 10), find(paint(layer.formatted("", ""), tile), GREEN));
        assertEquals(new Rectangle(251, 180, 10, 40), find(paint(layer.formatted(",\"icon-rotate\":90", ""), tile), GREEN));
        assertEquals(new Rectangle(236, 195, 40, 10), find(paint(layer.formatted(",\"icon-rotate\":180", ""), tile), GREEN));

        BufferedImage faint = paint(layer.formatted("", ",\"paint\":{\"icon-opacity\":0.5}"), tile);
        assertNull(find(faint, GREEN));
        // half green on the blue background
        int pixel = faint.getRGB(256, 200);
        assertEquals(0, pixel >> 16 & 0xff);
        assertEquals(128, pixel >> 8 & 0xff, 3);
        assertEquals(128, pixel & 0xff, 3);
    }

    @Test
    public void testIconTurnsWithItsLine() throws IOException {
        createSprite(40, 10);
        String layer = ",{\"id\":\"icon\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"data\"," +
                "\"layout\":{\"icon-image\":\"33\",\"symbol-placement\":\"line\",\"symbol-spacing\":1000%s}}";
        // a line from top to bottom
        TileBuilder tile = data().feature(LINE, Map.of(), line(256, 100, 256, 400));

        Rectangle along = find(paint(layer.formatted(""), tile), GREEN);
        assertEquals(10, along.width, 1);
        assertEquals(40, along.height, 1);
        Rectangle across = find(paint(layer.formatted(",\"icon-rotate\":90"), tile), GREEN);
        assertEquals(40, across.width, 1);
        assertEquals(10, across.height, 1);
        Rectangle upright = find(paint(layer.formatted(",\"icon-rotation-alignment\":\"viewport\""), tile), GREEN);
        assertEquals(40, upright.width, 1);
        assertEquals(10, upright.height, 1);
    }

    @Test
    public void testArrowsOfOneWayRoadsInBothDirections() throws IOException {
        // an arrow: green where it comes from, red where it points to
        BufferedImage sheet = new BufferedImage(20, 10, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = sheet.createGraphics();
        graphics.setColor(new java.awt.Color(GREEN));
        graphics.fillRect(0, 0, 10, 10);
        graphics.setColor(new java.awt.Color(RED));
        graphics.fillRect(10, 0, 10, 10);
        graphics.dispose();
        sprite = new Sprite(Map.of(33, Map.of("x", 0, "y", 0, "width", 20, "height", 10, "pixelRatio", 1)), sheet);
        String layer = ",{\"id\":\"oneway\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"data\"," +
                "\"layout\":{\"icon-image\":\"33\",\"symbol-placement\":\"line\",\"symbol-spacing\":1000}}";

        BufferedImage east = paint(layer, data().feature(LINE, Map.of(), line(100, 200, 400, 200)));
        assertTrue(find(east, GREEN).getCenterX() < find(east, RED).getCenterX());
        BufferedImage west = paint(layer, data().feature(LINE, Map.of(), line(400, 200, 100, 200)));
        assertTrue(find(west, GREEN).getCenterX() > find(west, RED).getCenterX());
        BufferedImage south = paint(layer, data().feature(LINE, Map.of(), line(200, 100, 200, 400)));
        assertTrue(find(south, GREEN).getCenterY() < find(south, RED).getCenterY());
        BufferedImage north = paint(layer, data().feature(LINE, Map.of(), line(200, 400, 200, 100)));
        assertTrue(find(north, GREEN).getCenterY() > find(north, RED).getCenterY());

        // the two lanes of a road, 30 pixels apart: each has its arrow although the other one is near
        BufferedImage both = paint(layer, data().feature(LINE, Map.of(), line(100, 200, 400, 200))
                .feature(LINE, Map.of(), line(400, 230, 100, 230)));
        Rectangle arrows = find(both, GREEN);
        assertEquals(40, arrows.height, 1);
        // a name is not repeated that close
        BufferedImage names = paint(symbols("name", "\"symbol-placement\":\"line\",\"symbol-spacing\":1000", RED_TEXT),
                data().feature(LINE, name("HIH"), line(100, 200, 400, 200)).feature(LINE, name("HIH"), line(400, 260, 100, 260)));
        assertTrue(find(names, RED).height < 40, find(names, RED).toString());
    }

    @Test
    public void testIconMayOverlap() throws IOException {
        createSprite(20, 10);
        String layer = ",{\"id\":\"icon\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"data\"," +
                "\"layout\":{\"icon-image\":\"33\"%s}}";
        TileBuilder tile = data().feature(POINT, Map.of(), point(256, 200)).feature(POINT, Map.of(), point(266, 200));

        assertEquals(20, find(paint(layer.formatted(""), tile), GREEN).width);
        assertEquals(30, find(paint(layer.formatted(",\"icon-allow-overlap\":true"), tile), GREEN).width);
    }

    @Test
    public void testTextStaysWithinTheBlock() throws IOException {
        TileBuilder tile = data().feature(POINT, name("HIH"), point(10, 200)).feature(POINT, name("HIH"), point(600, 200));

        assertNull(find(paint(symbols("label", "\"symbol-avoid-edges\":true", RED_TEXT), tile), RED));
        // also if the style says nothing: the other half would be missing in the next image
        assertNull(find(paint(symbols("label", "", RED_TEXT), tile), RED));
        // cut off at the edge if the style insists, and nothing for the point outside
        Rectangle text = find(paint(symbols("label", "\"symbol-avoid-edges\":false", RED_TEXT), tile), RED);
        assertEquals(0, text.x);
        assertTrue(text.getMaxX() < 60, text.toString());
    }

    @Test
    public void testImportantTextIsMovedIntoTheBlock() throws IOException {
        createSprite(10, 10);
        String layer = ",{\"id\":\"city\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"data\"," +
                "\"metadata\":{\"routeconverter:keep-in-tile\":true}," +
                "\"layout\":{\"text-field\":[\"get\",\"name\"],\"text-size\":24,\"symbol-avoid-edges\":true,\"icon-image\":\"33\"," +
                "\"text-variable-anchor\":[\"left\",\"top\"],\"text-radial-offset\":0.5}," + RED_TEXT + "}";

        // no room to the right of the point nor below it: beside it as far as the edge allows, with its icon
        BufferedImage right = paint(layer, data().feature(POINT, name("HIH"), point(490, 500)));
        Rectangle text = find(right, RED);
        assertTrue(text.getMaxX() > 500 && text.getMaxX() <= 511, text.toString());
        assertTrue(text.getMaxY() > 495 && text.getMaxY() <= 511, text.toString());
        assertNotNull(find(right, GREEN));

        // the icon does not fit either: the name alone
        BufferedImage corner = paint(layer, data().feature(POINT, name("HIH"), point(509, 3)));
        assertNull(find(corner, GREEN));
        text = find(corner, RED);
        assertTrue(text.y >= 1 && text.y < 12 && text.getMaxX() > 500, text.toString());

        // but not on top of another name
        BufferedImage taken = paint(layer, data().feature(POINT, name("HIHIH"), point(400, 495)).feature(POINT, Map.of("name", "HIH", "color", "green"), point(490, 500)));
        assertEquals(1, countTexts(taken));

        // a point beyond the edge has no name here
        assertNull(find(paint(layer, data().feature(POINT, name("HIH"), point(520, 200))), RED));
    }

    private static int countTexts(BufferedImage image) {
        // the letters of one text are less than 14 pixels apart
        int count = 0, last = -100;
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                if ((image.getRGB(x, y) & 0xffffff) == RED) {
                    if (x - last > 14)
                        count++;
                    last = x;
                    break;
                }
            }
        }
        return count;
    }

    @Test
    public void testAnchorAndOffset() throws IOException {
        TileBuilder tile = data().feature(POINT, name("HIH"), point(256, 200));

        Rectangle right = find(paint(symbols("label", "\"text-anchor\":\"left\",\"text-offset\":[1,0]", RED_TEXT), tile), RED);
        assertEquals(256 + 24, right.x, 4);
        assertEquals(200, right.getCenterY(), 4);

        Rectangle above = find(paint(symbols("label", "\"text-anchor\":\"bottom\"", RED_TEXT), tile), RED);
        assertEquals(256, above.getCenterX(), 3);
        assertTrue(above.getMaxY() <= 200, above.toString());
    }

    @Test
    public void testFirstFreeOfSeveralAnchors() throws IOException {
        String layout = "\"text-variable-anchor\":[\"bottom\",\"top\",\"left\"],\"text-radial-offset\":0.5,\"symbol-avoid-edges\":true";

        // above the point
        Rectangle above = find(paint(symbols("label", layout, RED_TEXT), data().feature(POINT, name("HIH"), point(256, 200))), RED);
        assertTrue(above.getMaxY() <= 200, above.toString());
        assertTrue(above.getMaxY() > 180, above.toString());

        // no room above at the edge of the block: below
        Rectangle below = find(paint(symbols("label", layout, RED_TEXT), data().feature(POINT, name("HIH"), point(256, 10))), RED);
        assertTrue(below.y >= 10 && below.y < 30, below.toString());

        // neither above nor below beside the texts of a later layer: to the right
        String blockers = ",{\"id\":\"blockers\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"data\"," +
                "\"layout\":{\"text-field\":[\"get\",\"block\"],\"text-size\":24}," + RED_TEXT + "}";
        Rectangle beside = find(paint(symbols("label", layout, COLORED_TEXT) + blockers, data()
                .feature(POINT, Map.of("block", "I"), point(240, 180))
                .feature(POINT, Map.of("block", "I"), point(240, 220))
                .feature(POINT, Map.of("name", "HIH", "color", "green"), point(256, 200))), GREEN);
        assertTrue(beside.x >= 256 + 10, beside.toString());
        assertEquals(200, beside.getCenterY(), 4);
    }

    @Test
    public void testIcon() throws IOException {
        createSprite(20, 10);
        String layer = ",{\"id\":\"icon\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"data\"," +
                "\"layout\":{\"icon-image\":[\"to-string\",[\"get\",\"image\"]]%s}}";
        TileBuilder tile = data().feature(POINT, Map.of("image", 33), point(256, 200))
                // no such image
                .feature(POINT, Map.of("image", 34), point(100, 100));

        assertEquals(new Rectangle(246, 195, 20, 10), find(paint(layer.formatted(""), tile), GREEN));
        assertEquals(new Rectangle(246, 190, 20, 10), find(paint(layer.formatted(",\"icon-anchor\":\"bottom\""), tile), GREEN));
        assertEquals(new Rectangle(236, 190, 40, 20), find(paint(layer.formatted(",\"icon-size\":2"), tile), GREEN));
    }

    @Test
    public void testIconsDoNotOverlap() throws IOException {
        createSprite(20, 10);
        String layer = ",{\"id\":\"icon\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"data\"," +
                "\"layout\":{\"icon-image\":\"33\",\"icon-padding\":%s}}";
        TileBuilder tile = data().feature(POINT, Map.of(), point(256, 200)).feature(POINT, Map.of(), point(256, 220));

        assertEquals(new Rectangle(246, 195, 20, 30), find(paint(layer.formatted("2"), tile), GREEN));
        assertEquals(new Rectangle(246, 195, 20, 10), find(paint(layer.formatted("8"), tile), GREEN));
    }

    @Test
    public void testIconWithOptionalText() throws IOException {
        createSprite(20, 10);
        String layout = "\"icon-image\":\"33\",\"text-anchor\":\"left\",\"text-offset\":[1,0],\"symbol-avoid-edges\":true";
        // the text would cross the edge of the block
        TileBuilder tile = data().feature(POINT, name("HIH"), point(480, 200));

        BufferedImage both = paint(symbols("label", layout, RED_TEXT), tile);
        assertNull(find(both, GREEN));
        assertNull(find(both, RED));

        BufferedImage optional = paint(symbols("label", layout + ",\"text-optional\":true", RED_TEXT), tile);
        assertNotNull(find(optional, GREEN));
        assertNull(find(optional, RED));

        BufferedImage room = paint(symbols("label", layout, RED_TEXT), data().feature(POINT, name("HIH"), point(256, 200)));
        assertNotNull(find(room, GREEN));
        assertTrue(find(room, RED).x > 266);
    }

    @Test
    public void testSignIsStretchedToItsText() throws IOException {
        createSprite(4, 4);
        BufferedImage image = paint(symbols("sign", "\"icon-image\":\"33\",\"icon-text-fit\":\"both\",\"icon-text-fit-padding\":[0,5,0,5]", RED_TEXT),
                data().feature(POINT, name("HIH"), point(256, 200)));

        Rectangle text = find(image, RED), sign = find(image, GREEN);
        assertTrue(sign.contains(text), sign + " around " + text);
        // one line of 1.2 text sizes high, and wider than the text by the padding
        assertEquals(1.2 * 24, sign.height, 1.5);
        assertEquals(256, sign.getCenterX(), 2);
        assertTrue(sign.width >= text.width + 8, sign + " around " + text);
    }

    @Test
    public void testAreaAndLineHaveTheirSymbolAtOnePoint() throws IOException {
        Rectangle area = find(paint(symbols("label", "", RED_TEXT),
                data().feature(POLYGON, name("HIH"), polygon(100, 100, 300, 100, 300, 300, 100, 300))), RED);
        assertEquals(200, area.getCenterX(), 3);
        assertEquals(200, area.getCenterY(), 4);

        Rectangle start = find(paint(symbols("label", "", RED_TEXT),
                data().feature(LINE, name("HIH"), line(100, 100, 300, 300))), RED);
        assertEquals(100, start.getCenterX(), 3);
        assertEquals(100, start.getCenterY(), 4);
    }

    @Test
    public void testJoiningLettersAlongALine() throws IOException {
        // Arabic and Hindi: as wide along a line as at a point, where Java lays out the whole text
        for (String text : List.of("\u0634\u0627\u0631\u0639 \u0627\u0644\u0646\u064a\u0644", "\u0926\u093f\u0932\u094d\u0932\u0940 \u092e\u093e\u0930\u094d\u0917")) {
            // not without a font for it
            if (new Font(Font.SANS_SERIF, Font.PLAIN, 24).canDisplayUpTo(text) >= 0)
                continue;
            Rectangle point = find(paint(symbols("label", "", RED_TEXT), data().feature(POINT, name(text), point(256, 200))), RED);
            Rectangle along = find(paint(symbols("label", "\"symbol-placement\":\"line\",\"symbol-spacing\":1000", RED_TEXT),
                    data().feature(LINE, name(text), line(50, 200, 450, 200))), RED);
            assertEquals(point.width, along.width, 3, text);
            assertEquals(point.height, along.height, 3, text);
        }
    }

    @Test
    public void testTextAlongALine() throws IOException {
        String layout = "\"symbol-placement\":\"line\",\"symbol-spacing\":1000";

        Rectangle flat = find(paint(symbols("label", layout, RED_TEXT), data().feature(LINE, name("HIH HIH"), line(50, 200, 450, 200))), RED);
        assertEquals(200, flat.getCenterY(), 4);
        assertTrue(flat.width > 3 * flat.height, flat.toString());
        assertTrue(flat.x > 50 && flat.getMaxX() < 450, flat.toString());

        // from the bottom to the top, and readable from the same side the other way round
        Rectangle up = find(paint(symbols("label", layout, RED_TEXT), data().feature(LINE, name("HIH HIH"), line(200, 450, 200, 50))), RED);
        assertEquals(200, up.getCenterX(), 4);
        assertTrue(up.height > 3 * up.width, up.toString());
        Rectangle down = find(paint(symbols("label", layout, RED_TEXT), data().feature(LINE, name("HIH HIH"), line(200, 50, 200, 450))), RED);
        assertEquals(200, down.getCenterX(), 4);
        assertTrue(down.height > 3 * down.width, down.toString());

        // beside the line
        Rectangle beside = find(paint(symbols("label", layout + ",\"text-offset\":[0,1]", RED_TEXT),
                data().feature(LINE, name("HIH HIH"), line(50, 200, 450, 200))), RED);
        assertEquals(224, beside.getCenterY(), 4);
    }

    @Test
    public void testNoTextAlongAShortOrBentLine() throws IOException {
        String layout = "\"symbol-placement\":\"line\",\"symbol-spacing\":1000";

        assertNull(find(paint(symbols("label", layout, RED_TEXT), data().feature(LINE, name("HIH HIH"), line(200, 200, 240, 200))), RED));
        // a sharp turn below the text
        assertNull(find(paint(symbols("label", layout, RED_TEXT), data().feature(LINE, name("HIH HIH"), line(200, 200, 260, 200, 260, 260))), RED));
        // the pieces of a road are one line
        assertNotNull(find(paint(symbols("label", layout, RED_TEXT), data().feature(LINE, name("HIH HIH"), line(200, 200, 260, 200))
                .feature(LINE, name("HIH HIH"), line(260, 200, 330, 200)).feature(LINE, name("HIH HIH"), line(140, 200, 200, 200))), RED));
        // but not those of roads with other names
        assertNull(find(paint(symbols("label", layout, RED_TEXT), data().feature(LINE, name("HIH HIH"), line(200, 200, 260, 200))
                .feature(LINE, name("HIH HIHI"), line(260, 200, 330, 200))), RED));
    }

    @Test
    public void testSignsAlongALineKeepTheirDistance() throws IOException {
        String layout = "\"symbol-placement\":\"line\",\"text-rotation-alignment\":\"viewport\",\"symbol-spacing\":%d";
        TileBuilder tile = data().feature(LINE, name("7"), line(20, 200, 490, 200));

        // upright at the line
        Rectangle one = find(paint(symbols("label", layout.formatted(1000), RED_TEXT), tile), RED);
        assertEquals(200, one.getCenterY(), 4);
        assertTrue(one.width < 24, one.toString());
        Rectangle several = find(paint(symbols("label", layout.formatted(150), RED_TEXT), tile), RED);
        assertTrue(several.width > 280, several.toString());

        // two roads with the same number side by side
        Rectangle roads = find(paint(symbols("label", layout.formatted(1000), RED_TEXT), data().feature(LINE, name("7"), line(20, 200, 490, 200))
                .feature(LINE, Map.of("name", "7", "other", 1), line(20, 240, 490, 240))), RED);
        assertTrue(roads.height < 24, roads.toString());
    }

    @Test
    public void testMerge() {
        List<double[]> lines = SymbolPainter.merge(List.of(new double[]{10, 10, 20, 10}, new double[]{40, 10, 50, 10},
                new double[]{20, 10, 30, 10, 40, 10}, new double[]{0, 50, 10, 50}, new double[]{5, 5}));

        assertEquals(2, lines.size());
        assertArrayEquals(new double[]{10, 10, 20, 10, 30, 10, 40, 10, 50, 10}, lines.get(0));
        assertArrayEquals(new double[]{0, 50, 10, 50}, lines.get(1));
    }

    @Test
    public void testTrack() {
        SymbolPainter.Track track = new SymbolPainter.Track(new double[]{110, 20, 210, 20, 210, 120}, 100, 10);

        assertEquals(200, track.getLength(), 1e-9);
        assertArrayEquals(new double[]{60, 10, 0}, track.locate(50), 1e-9);
        assertArrayEquals(new double[]{110, 60, Math.PI / 2}, track.locate(150), 1e-9);
        assertTrue(track.turnsMoreThan(Math.toRadians(30), 50, 150, 10));
        assertFalse(track.turnsMoreThan(Math.toRadians(95), 50, 150, 10));
        assertFalse(track.turnsMoreThan(Math.toRadians(30), 110, 190, 10));

        // two turns of 20 degrees count together within the window only
        double sine = Math.sin(Math.toRadians(20)), cosine = Math.cos(Math.toRadians(20));
        SymbolPainter.Track bends = new SymbolPainter.Track(new double[]{0, 0, 100, 0, 100 + 10 * cosine, 10 * sine,
                100 + 10 * cosine + 100 * Math.cos(Math.toRadians(40)), 10 * sine + 100 * Math.sin(Math.toRadians(40))}, 0, 0);
        assertTrue(bends.turnsMoreThan(Math.toRadians(30), 0, 200, 15));
        assertFalse(bends.turnsMoreThan(Math.toRadians(30), 0, 200, 5));
    }

    @Test
    public void testCollisions() {
        SymbolPainter.Collisions collisions = new SymbolPainter.Collisions(512);
        collisions.add(new Rectangle2D.Double(100, 100, 200, 50));

        assertFalse(collisions.isFree(new Rectangle2D.Double(290, 140, 50, 50)));
        assertTrue(collisions.isFree(new Rectangle2D.Double(301, 140, 50, 50)));
        assertTrue(collisions.isFree(new Rectangle2D.Double(100, 151, 400, 300)));
        assertTrue(collisions.isInside(new Rectangle2D.Double(0, 0, 512, 512)));
        assertFalse(collisions.isInside(new Rectangle2D.Double(-1, 0, 10, 10)));
        assertFalse(collisions.isInside(new Rectangle2D.Double(500, 500, 13, 10)));
        // also beyond the edges
        collisions.add(new Rectangle2D.Double(-50, -50, 60, 60));
        assertFalse(collisions.isFree(new Rectangle2D.Double(-20, -20, 5, 5)));
    }
}
