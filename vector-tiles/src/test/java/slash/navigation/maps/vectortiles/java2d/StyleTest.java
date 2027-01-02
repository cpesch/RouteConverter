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
import slash.navigation.maps.vectortiles.java2d.Style.Layer;
import slash.navigation.maps.vectortiles.java2d.Style.LayerType;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link Style}.
 *
 * @author Christian Pesch
 */

public class StyleTest {
    static final String SOURCES = "\"sources\":{" +
            "\"map\":{\"type\":\"vector\",\"tiles\":[\"https://example.org/tiles/{z}/{x}/{y}\"],\"minzoom\":1,\"maxzoom\":18}," +
            "\"relief\":{\"type\":\"raster\",\"tiles\":[\"https://example.org/relief/{z}/{x}/{y}\"],\"tileSize\":256,\"minzoom\":1,\"maxzoom\":8}}";

    static Style parse(String layers) throws IOException {
        return Style.parse(JavaTileRenderer.parseJson("{\"version\":8,\"sprite\":\"https://example.org/sprites/map\"," +
                SOURCES + ",\"layers\":[" + layers + "]}"));
    }

    private static Map<String, Object> feature(String key, Object value) {
        return Map.of(key, value);
    }

    private static Expression.Properties properties(Map<String, Object> attributes) {
        return new Expression.Properties() {
            public Object get(String key) {
                return attributes.get(key);
            }

            public boolean has(String key) {
                return attributes.containsKey(key);
            }
        };
    }

    @Test
    public void testSources() throws IOException {
        Style style = parse("");

        assertEquals("https://example.org/sprites/map", style.getSprite());
        assertTrue(style.getSource("map").vector());
        assertEquals(1, style.getSource("map").minimumZoom());
        assertEquals(18, style.getSource("map").maximumZoom());
        assertEquals("https://example.org/tiles/11/1081/670", style.getSource("map").getUrl(11, 1081, 670));
        assertFalse(style.getSource("relief").vector());
        assertEquals(256, style.getSource("relief").tileSize());
        assertNull(style.getSource("other"));
    }

    @Test
    public void testLayers() throws IOException {
        Style style = parse("{\"id\":\"background\",\"type\":\"background\",\"paint\":{\"background-color\":\"#fafafa\"}}," +
                "{\"id\":\"relief\",\"type\":\"raster\",\"source\":\"relief\",\"maxzoom\":9,\"paint\":{\"raster-opacity\":0.5}}," +
                "{\"id\":\"park\",\"type\":\"fill\",\"source\":\"map\",\"source-layer\":\"land\",\"minzoom\":5," +
                "\"filter\":[\"==\",[\"get\",\"type\"],\"park\"],\"paint\":{\"fill-color\":[\"interpolate\",[\"linear\"],[\"zoom\"],5,\"#000000\",9,\"#0000ff\"]}}," +
                "{\"id\":\"road\",\"type\":\"line\",\"source\":\"map\",\"source-layer\":\"roads\"," +
                "\"layout\":{\"line-cap\":\"round\"},\"paint\":{\"line-width\":[\"match\",[\"get\",\"class\"],1,2.5,0],\"line-dasharray\":[3,2]}}");

        List<Layer> layers = style.getLayers();
        assertEquals(List.of("background", "relief", "park", "road"), layers.stream().map(Layer::getId).toList());
        assertEquals(List.of(LayerType.BACKGROUND, LayerType.RASTER, LayerType.FILL, LayerType.LINE),
                layers.stream().map(Layer::getType).toList());

        assertEquals(new Color(0xfafafa), layers.get(0).getColor("background-color", 3, null, Color.BLACK));
        assertNull(layers.get(0).getSource());

        Layer relief = layers.get(1);
        assertEquals(style.getSource("relief"), relief.getSource());
        assertTrue(relief.isVisible(0));
        assertTrue(relief.isVisible(8.99));
        assertFalse(relief.isVisible(9));
        assertEquals(0.5, relief.getNumber("raster-opacity", 3, null, 1));

        Layer park = layers.get(2);
        assertEquals("land", park.getSourceLayer());
        assertFalse(park.isVisible(4.99));
        assertTrue(park.isVisible(5));
        assertTrue(park.isVisible(24));
        assertTrue(park.matches(7, properties(feature("type", "park"))));
        assertFalse(park.matches(7, properties(feature("type", "wood"))));
        assertEquals(new Color(0, 0, 128), park.getColor("fill-color", 7, null, Color.BLACK));
        assertFalse(park.isFeatureDependent("fill-color"));
        assertFalse(park.has("fill-opacity"));
        assertEquals(1.0, park.getNumber("fill-opacity", 7, null, 1));

        Layer road = layers.get(3);
        assertTrue(road.matches(7, null));
        assertEquals("round", road.getString("line-cap", 7, null, "butt"));
        assertEquals("miter", road.getString("line-join", 7, null, "miter"));
        assertTrue(road.isFeatureDependent("line-width"));
        assertEquals(2.5, road.getNumber("line-width", 7, properties(feature("class", 1.0)), 1));
        assertEquals(0.0, road.getNumber("line-width", 7, properties(feature("class", 2.0)), 1));
        assertArrayEquals(new float[]{3, 2}, road.getNumbers("line-dasharray", 7, null));
        assertNull(road.getNumbers("line-offset", 7, null));
    }

    @Test
    public void testDefaultsForValuesThatCannotBeUsed() throws IOException {
        Layer layer = parse("{\"id\":\"l\",\"type\":\"line\",\"source\":\"map\",\"source-layer\":\"roads\"," +
                "\"filter\":[\"!\",[\"in\",\"_t1\",[\"get\",\"tags\"]]]," +
                "\"paint\":{\"line-color\":\"red\",\"line-width\":[\"to-number\",[\"get\",\"class\"]],\"line-opacity\":\"half\"}}").getLayers().get(0);

        assertEquals(Color.GREEN, layer.getColor("line-color", 7, null, Color.GREEN));
        assertEquals(1.0, layer.getNumber("line-width", 7, properties(feature("class", "wide")), 1));
        assertEquals(3.0, layer.getNumber("line-width", 7, properties(feature("class", "3")), 1));
        assertEquals(0.7, layer.getNumber("line-opacity", 7, null, 0.7));
        // a filter that fails rejects the feature, as in MapLibre
        assertFalse(layer.matches(7, properties(feature("class", "a"))));
        assertTrue(layer.matches(7, properties(feature("tags", "_b2"))));
        assertFalse(layer.matches(7, properties(feature("tags", "_t1_b2"))));
    }

    @Test
    public void testBuildingsWithAHeightAreAreas() throws IOException {
        Style style = parse("{\"id\":\"3d\",\"type\":\"fill-extrusion\",\"source\":\"map\",\"source-layer\":\"land\"," +
                "\"paint\":{\"fill-extrusion-color\":\"hsl(0,100%,50%)\",\"fill-extrusion-opacity\":0.8," +
                "\"fill-extrusion-height\":[\"get\",\"render_height\"],\"fill-extrusion-base\":0}}");

        Layer layer = style.getLayers().get(0);
        assertEquals(Style.LayerType.FILL, layer.getType());
        assertEquals(Color.RED, layer.getColor("fill-color", 7, null, null));
        assertEquals(0.8, layer.getNumber("fill-opacity", 7, null, 1));
        assertFalse(layer.has("fill-height"));
    }

    @Test
    public void testSkipsWhatIsNotSupported() throws IOException {
        Style style = parse("{\"id\":\"circle\",\"type\":\"circle\",\"source\":\"map\",\"source-layer\":\"places\"}," +
                "{\"id\":\"heat\",\"type\":\"heatmap\",\"source\":\"map\",\"source-layer\":\"places\"}," +
                "{\"id\":\"no-source\",\"type\":\"fill\",\"source\":\"missing\",\"source-layer\":\"land\"}," +
                "{\"id\":\"wrong-source\",\"type\":\"fill\",\"source\":\"relief\",\"source-layer\":\"land\"}," +
                "{\"id\":\"filter\",\"type\":\"fill\",\"source\":\"map\",\"source-layer\":\"land\",\"filter\":[\"within\",{}]}," +
                "{\"id\":\"kept\",\"type\":\"fill\",\"source\":\"map\",\"source-layer\":\"land\"," +
                "\"paint\":{\"fill-color\":\"#ff0000\",\"fill-emissive\":[1,1],\"fill-opacity\":[\"sqrt\",0.25]}}");

        assertEquals(List.of("kept"), style.getLayers().stream().map(Layer::getId).toList());
        Layer kept = style.getLayers().get(0);
        assertTrue(kept.has("fill-color"));
        assertFalse(kept.has("fill-emissive"));
        assertFalse(kept.has("fill-opacity"));
    }

    @Test
    public void testNoStyle() {
        assertThrows(IOException.class, () -> Style.parse(JavaTileRenderer.parseJson("{\"version\":8}")));
        assertThrows(IOException.class, () -> JavaTileRenderer.parseJson("[1]"));
        assertThrows(IOException.class, () -> JavaTileRenderer.parseJson("{"));
    }

    private static String line(String id, String sourceLayer, String filter, String paint) {
        return "{\"id\":\"" + id + "\",\"type\":\"line\",\"source\":\"map\",\"source-layer\":\"" + sourceLayer + "\"," +
                "\"minzoom\":8,\"filter\":" + filter + ",\"paint\":{" + paint + "}}";
    }

    @Test
    public void testGapIsCoveredByALaterLayer() throws IOException {
        String road = "[\"==\",[\"get\",\"class\"],\"road\"]", tunnel = "[\"==\",[\"get\",\"class\"],\"tunnel\"]";
        String gap = "[\"interpolate\",[\"linear\"],[\"zoom\"],8,1,15,8]";
        Style style = parse(String.join(",",
                line("tunnel-edge", "roads", tunnel, "\"line-width\":1,\"line-gap-width\":" + gap),
                line("road-edge", "roads", road, "\"line-width\":1,\"line-gap-width\":" + gap),
                line("other-edge", "bridges", road, "\"line-width\":1,\"line-gap-width\":" + gap),
                line("narrow-edge", "roads", road, "\"line-width\":1,\"line-gap-width\":3"),
                // half transparent: the edge shows through
                line("tunnel", "roads", tunnel, "\"line-opacity\":0.5,\"line-width\":" + gap.replace(" ", "")),
                line("road", "roads", road, "\"line-width\":" + gap)));

        Map<String, Boolean> covered = new java.util.HashMap<>();
        for (Layer layer : style.getLayers())
            covered.put(layer.getId(), layer.isGapCovered());

        assertEquals(Map.of("tunnel-edge", false, "road-edge", true, "other-edge", false, "narrow-edge", false,
                "tunnel", false, "road", false), covered);
    }

    private static Map<?, ?> load(String name) throws IOException {
        try (InputStream inputStream = requireNonNull(StyleTest.class.getResourceAsStream("/slash/navigation/maps/vectortiles/" + name))) {
            return JavaTileRenderer.parseJson(new String(inputStream.readAllBytes(), UTF_8));
        }
    }

    /**
     * @return the style after checking that no layer and no property of it is skipped
     */
    private static Style assertEverythingIsDrawn(Map<?, ?> document) throws IOException {
        List<?> layers = (List<?>) document.get("layers");
        Style style = Style.parse(document);

        assertEquals(layers.stream().map(element -> ((Map<?, ?>) element).get("id")).toList(),
                style.getLayers().stream().map(Layer::getId).toList());
        for (int i = 0; i < layers.size(); i++) {
            Layer layer = style.getLayers().get(i);
            for (String group : List.of("paint", "layout")) {
                if (!(((Map<?, ?>) layers.get(i)).get(group) instanceof Map<?, ?> map))
                    continue;
                for (Object key : map.keySet()) {
                    // buildings with a height are drawn as areas
                    String property = key.toString().replace("fill-extrusion-", "fill-");
                    // what makes no difference for a flat tile seen from above with north at the top
                    if (!List.of("fill-base", "fill-height", "fill-translate-anchor", "text-halo-blur", "text-pitch-alignment").contains(property))
                        assertTrue(layer.has(property), layer.getId() + " " + property);
                }
            }
        }
        return style;
    }

    @Test
    public void testBundledStyle() throws IOException {
        Style style = assertEverythingIsDrawn(load("viamichelin.json"));

        // the names of countries and cities are kept at the edges of tiles
        assertEquals(8, style.getLayers().stream().filter(Layer::isKeptInTile).count());

        Map<String, Layer> layers = new HashMap<>();
        style.getLayers().forEach(layer -> layers.put(layer.getId(), layer));
        assertNotNull(style.getSprite());
        assertTrue(layers.get("road-motorway-casing").isGapCovered());
        assertTrue(layers.get("bridge-local-casing").isGapCovered());
        assertFalse(layers.get("tunnel-motorway-casing").isGapCovered());
        assertTrue(layers.get("scenic").isFeatureDependent("line-width"));
        assertEquals(new Color(0xfafafa), layers.get("background").getColor("background-color", 5, null, Color.BLACK));
        // every casing of a road or bridge is covered, every casing of a tunnel is cut out
        for (Layer layer : style.getLayers()) {
            if (layer.has("line-gap-width"))
                assertEquals(!layer.getId().startsWith("tunnel-"), layer.isGapCovered(), layer.getId());
        }
    }

    @Test
    public void testBundledStylesOfOpenFreeMap() throws IOException {
        for (String name : List.of("liberty", "bright", "positron")) {
            Map<?, ?> document = load("openfreemap-" + name + ".json");
            // the renderer asks the server where the tiles are
            Map<Object, Object> sources = new HashMap<>((Map<?, ?>) document.get("sources"));
            sources.put("openmaptiles", Map.of("type", "vector", "tiles", List.of("https://example.org/{z}/{x}/{y}.pbf"), "maxzoom", 14));
            Map<Object, Object> described = new HashMap<>(document);
            described.put("sources", sources);

            Style style = assertEverythingIsDrawn(described);
            assertEquals(14, style.getSource("openmaptiles").maximumZoom());
        }
    }

    @Test
    public void testSymbolLayer() throws IOException {
        Style style = parse("{\"id\":\"label\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"places\"," +
                "\"layout\":{\"text-field\":[\"get\",\"name\"],\"text-font\":[\"Noto Sans Bold\"]," +
                "\"text-variable-anchor\":[\"center\",\"top\"],\"text-pitch-alignment\":\"viewport\",\"text-writing-mode\":[\"vertical\"]}," +
                "\"paint\":{\"text-color\":\"#ff0000\",\"text-halo-blur\":0.5}}," +
                "{\"id\":\"font\",\"type\":\"symbol\",\"source\":\"map\",\"source-layer\":\"places\"," +
                "\"layout\":{\"text-font\":[\"step\",[\"zoom\"],[\"literal\",[\"Regular\"]],9,[\"literal\",[\"Bold\"]]]}}");

        Layer label = style.getLayers().get(0);
        assertEquals(Style.LayerType.SYMBOL, label.getType());
        // lists of texts are no expressions
        assertEquals(List.of("Noto Sans Bold"), label.getValue("text-font", 7, null));
        assertEquals(List.of("center", "top"), label.getValue("text-variable-anchor", 7, null));
        assertEquals("Hamburg", label.getValue("text-field", 7, properties(feature("name", "Hamburg"))));
        // what makes no difference is left out silently, what is unknown with a warning
        assertFalse(label.has("text-pitch-alignment"));
        assertFalse(label.has("text-halo-blur"));
        assertFalse(label.has("text-writing-mode"));

        Layer font = style.getLayers().get(1);
        assertEquals(List.of("Regular"), font.getValue("text-font", 8, null));
        assertEquals(List.of("Bold"), font.getValue("text-font", 9, null));
    }

    @Test
    public void testHiddenLayersAreNotDrawn() throws IOException {
        Style style = parse("{\"id\":\"hidden\",\"type\":\"background\",\"layout\":{\"visibility\":\"none\"}}," +
                "{\"id\":\"visible\",\"type\":\"background\",\"layout\":{\"visibility\":\"visible\"}}");

        assertEquals(List.of("visible"), style.getLayers().stream().map(Layer::getId).toList());
    }
}
