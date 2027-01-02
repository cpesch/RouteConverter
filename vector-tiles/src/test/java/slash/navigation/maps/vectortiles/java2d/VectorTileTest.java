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
import slash.navigation.maps.vectortiles.java2d.VectorTile.Feature;

import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.concat;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.line;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.point;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.polygon;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.LINE;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POINT;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POLYGON;

/**
 * Tests for {@link VectorTile}.
 *
 * @author Christian Pesch
 */

public class VectorTileTest {

    private static List<String> describe(Path2D path) {
        List<String> result = new ArrayList<>();
        double[] coordinates = new double[6];
        for (PathIterator iterator = path.getPathIterator(null); !iterator.isDone(); iterator.next()) {
            switch (iterator.currentSegment(coordinates)) {
                case PathIterator.SEG_MOVETO -> result.add("M" + coordinates[0] + "," + coordinates[1]);
                case PathIterator.SEG_LINETO -> result.add("L" + coordinates[0] + "," + coordinates[1]);
                case PathIterator.SEG_CLOSE -> result.add("Z");
                default -> result.add("?");
            }
        }
        return result;
    }

    @Test
    public void testLayersAndFeatures() throws IOException {
        byte[] bytes = new TileBuilder()
                .layer("roads", 4096)
                .feature(LINE, Map.of("class", "motorway"), line(0, 0, 10, 20))
                .feature(LINE, Map.of("class", "path"), line(5, 5, 6, 6))
                .layer("places", 512)
                .feature(POINT, Map.of("name", "Celle"), point(100, 200))
                .build();

        VectorTile tile = VectorTile.decode(bytes);

        assertEquals(3, tile.getFeatureCount());
        assertEquals("roads", tile.getLayer("roads").getName());
        assertEquals(4096, tile.getLayer("roads").getExtent());
        assertEquals(2, tile.getLayer("roads").getFeatures().size());
        assertEquals(512, tile.getLayer("places").getExtent());
        assertEquals(POINT, tile.getLayer("places").getFeatures().get(0).getType());
        assertNull(tile.getLayer("water"));
    }

    @Test
    public void testAttributesOfAllTypes() throws IOException {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("text", "Straße");
        properties.put("float", 1.5f);
        properties.put("double", 2.25);
        properties.put("signed", -7L);
        properties.put("unsigned", 42);
        properties.put("flag", true);
        byte[] bytes = new TileBuilder().layer("l", 4096).feature(POINT, properties, point(0, 0))
                .feature(POINT, Map.of("text", "other"), point(1, 1)).build();

        List<Feature> features = VectorTile.decode(bytes).getLayer("l").getFeatures();
        Feature feature = features.get(0);

        assertEquals("Straße", feature.get("text"));
        assertEquals(1.5, feature.get("float"));
        assertEquals(2.25, feature.get("double"));
        assertEquals(-7.0, feature.get("signed"));
        assertEquals(42.0, feature.get("unsigned"));
        assertEquals(true, feature.get("flag"));
        assertTrue(feature.has("flag"));
        assertNull(feature.get("missing"));
        assertFalse(feature.has("missing"));
        // a key of the layer that this feature does not have
        assertEquals("other", features.get(1).get("text"));
        assertNull(features.get(1).get("flag"));
        assertFalse(features.get(1).has("flag"));
    }

    @Test
    public void testPolygonBecomesAClosedPath() throws IOException {
        byte[] bytes = new TileBuilder().layer("l", 4096)
                .feature(POLYGON, Map.of(), polygon(0, 0, 100, 0, 100, 100)).build();
        Path2D path = new Path2D.Double();

        VectorTile.decode(bytes).getLayer("l").getFeatures().get(0).appendTo(path, 0.5);

        assertEquals(List.of("M0.0,0.0", "L50.0,0.0", "L50.0,50.0", "Z"), describe(path));
    }

    @Test
    public void testSeveralLinesInOneFeature() throws IOException {
        byte[] bytes = new TileBuilder().layer("l", 4096)
                .feature(LINE, Map.of(), concat(line(0, 0, 10, 0, 0, 0), line(0, 0, 0, -4))).build();
        Feature feature = VectorTile.decode(bytes).getLayer("l").getFeatures().get(0);
        Path2D path = new Path2D.Double();

        feature.appendTo(path, 2);
        List<double[]> lines = feature.getLines(2);

        assertEquals(List.of("M0.0,0.0", "L20.0,0.0", "L0.0,0.0", "M0.0,0.0", "L0.0,-8.0"), describe(path));
        assertEquals(2, lines.size());
        assertArrayEquals(new double[]{0, 0, 20, 0, 0, 0}, lines.get(0));
        assertArrayEquals(new double[]{0, 0, 0, -8}, lines.get(1));
    }

    @Test
    public void testLinesOfARingEndAtTheFirstPoint() throws IOException {
        byte[] bytes = new TileBuilder().layer("l", 4096)
                .feature(POLYGON, Map.of(), polygon(1, 1, 5, 1, 5, 5)).build();

        List<double[]> lines = VectorTile.decode(bytes).getLayer("l").getFeatures().get(0).getLines(1);

        assertEquals(1, lines.size());
        assertArrayEquals(new double[]{1, 1, 5, 1, 5, 5, 1, 1}, lines.get(0));
    }

    @Test
    public void testLongLine() throws IOException {
        int[] points = new int[200];
        for (int i = 0; i < points.length; i += 2) {
            points[i] = i * 3;
            points[i + 1] = -i;
        }
        byte[] bytes = new TileBuilder().layer("l", 4096).feature(LINE, Map.of(), line(points)).build();

        List<double[]> lines = VectorTile.decode(bytes).getLayer("l").getFeatures().get(0).getLines(1);

        assertEquals(1, lines.size());
        assertArrayEquals(Arrays.stream(points).asDoubleStream().toArray(), lines.get(0));
    }

    @Test
    public void testCompressedTile() throws IOException {
        byte[] bytes = new TileBuilder().layer("l", 4096).feature(POINT, Map.of("a", "b"), point(1, 2)).build();
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream outputStream = new GZIPOutputStream(compressed)) {
            outputStream.write(bytes);
        }

        VectorTile tile = VectorTile.decode(compressed.toByteArray());

        assertEquals("b", tile.getLayer("l").getFeatures().get(0).get("a"));
    }

    @Test
    public void testEmptyTile() throws IOException {
        assertEquals(0, VectorTile.decode(new byte[0]).getFeatureCount());
        assertNull(VectorTile.EMPTY.getLayer("l"));
    }

    @Test
    public void testDamagedTile() {
        byte[] bytes = new TileBuilder().layer("l", 4096).feature(POINT, Map.of("a", "b"), point(1, 2)).build();

        assertThrows(IOException.class, () -> VectorTile.decode(Arrays.copyOf(bytes, bytes.length - 3)));
        assertThrows(IOException.class, () -> VectorTile.decode("<html>No tile</html>".getBytes()));
    }
}
