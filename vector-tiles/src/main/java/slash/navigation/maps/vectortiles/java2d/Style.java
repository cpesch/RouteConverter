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

import slash.navigation.maps.vectortiles.java2d.Expression.EvaluationException;
import slash.navigation.maps.vectortiles.java2d.Expression.Properties;
import slash.navigation.maps.vectortiles.java2d.Expression.UnsupportedException;

import slash.navigation.maps.vectortiles.VectorMapStyle;

import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Logger;

/**
 * A MapLibre style, prepared for drawing: sources and layers with their expressions.
 * <p>
 * Knows what RouteConverter's styles use. Everything else is skipped with one line in the log:
 * an unknown property is left out, a layer with an unknown type or filter is not drawn.
 *
 * @author Christian Pesch
 */

class Style {
    private static final Logger log = Logger.getLogger(Style.class.getName());

    enum LayerType {BACKGROUND, FILL, LINE, RASTER, SYMBOL}

    private static final Map<String, LayerType> LAYER_TYPES = Map.of("background", LayerType.BACKGROUND,
            "fill", LayerType.FILL, "fill-extrusion", LayerType.FILL, "line", LayerType.LINE, "raster", LayerType.RASTER, "symbol", LayerType.SYMBOL);
    private static final Map<LayerType, Set<String>> PROPERTIES = Map.of(
            LayerType.BACKGROUND, Set.of("background-color"),
            LayerType.FILL, Set.of("fill-antialias", "fill-color", "fill-opacity", "fill-outline-color", "fill-pattern",
                    "fill-sort-key", "fill-translate"),
            LayerType.LINE, Set.of("line-cap", "line-color", "line-dasharray", "line-gap-width", "line-join",
                    "line-offset", "line-opacity", "line-width"),
            LayerType.RASTER, Set.of("raster-opacity"),
            LayerType.SYMBOL, Set.of("icon-allow-overlap", "icon-anchor", "icon-image", "icon-opacity", "icon-optional",
                    "icon-padding", "icon-rotate", "icon-rotation-alignment", "icon-size", "icon-text-fit",
                    "icon-text-fit-padding", "symbol-avoid-edges", "symbol-placement",
                    "symbol-sort-key", "symbol-spacing", "text-anchor", "text-color", "text-field", "text-font",
                    "text-halo-color", "text-halo-width", "text-justify", "text-letter-spacing", "text-max-angle", "text-max-width",
                    "text-offset", "text-optional", "text-padding", "text-radial-offset", "text-rotation-alignment",
                    "text-size", "text-transform", "text-variable-anchor"));
    // hidden layers are left out when the style is read
    private static final String VISIBILITY = "visibility";
    // what makes no difference here: a tile is seen from above with north at the top, buildings are drawn
    // flat, and the edge of the halo of a text is not blurred
    private static final Set<String> IGNORED_PROPERTIES = Set.of("fill-base", "fill-height", "fill-translate-anchor",
            "text-halo-blur", "text-pitch-alignment", VISIBILITY);
    // buildings with a height are drawn as areas
    private static final String EXTRUSION = "fill-extrusion-";
    // their values are lists of texts, which must not be taken for expressions
    private static final Set<String> TEXT_LIST_PROPERTIES = Set.of("text-font", "text-variable-anchor");
    // our own addition to the metadata of a symbol layer, see Layer#isKeptInTile
    static final String KEEP_IN_TILE = VectorMapStyle.KEEP_IN_TILE;
    private static final int MAXIMUM_ZOOM = 24;

    /**
     * Where the tiles of a layer come from.
     *
     * @param urlPattern with the placeholders {z}, {x} and {y}
     * @param tileSize   the edge length of a tile in logical pixels at its own zoom level
     */
    record Source(String name, boolean vector, String urlPattern, int minimumZoom, int maximumZoom, int tileSize) {
        String getUrl(int zoom, int x, int y) {
            return urlPattern.replace("{z}", Integer.toString(zoom)).replace("{x}", Integer.toString(x))
                    .replace("{y}", Integer.toString(y));
        }
    }

    private final Map<String, Source> sources;
    private final List<Layer> layers;
    private final String sprite;

    private Style(Map<String, Source> sources, List<Layer> layers, String sprite) {
        this.sources = sources;
        this.layers = layers;
        this.sprite = sprite;
    }

    Source getSource(String name) {
        return sources.get(name);
    }

    /**
     * @return the layers that can be drawn, from bottom to top
     */
    List<Layer> getLayers() {
        return layers;
    }

    /**
     * @return the URL of the images for patterns and icons without the extension, null if the style has none
     */
    String getSprite() {
        return sprite;
    }

    /**
     * @param document the parsed JSON of a style: maps, lists, strings, numbers and booleans
     */
    static Style parse(Map<?, ?> document) throws IOException {
        Map<String, Source> sources = new HashMap<>();
        if (document.get("sources") instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Source source = parseSource(entry.getKey().toString(), entry.getValue());
                if (source != null)
                    sources.put(source.name(), source);
            }
        }

        if (!(document.get("layers") instanceof List<?> list))
            throw new IOException("Not a MapLibre style: no layers");
        Set<String> reported = new HashSet<>();
        List<Layer> layers = new ArrayList<>();
        List<Map<?, ?>> documents = new ArrayList<>();
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> layerDocument))
                continue;
            Layer layer = parseLayer(layerDocument, sources, reported);
            if (layer != null) {
                layers.add(layer);
                documents.add(layerDocument);
            }
        }
        for (int i = 0; i < layers.size(); i++)
            layers.get(i).gapCovered = isGapCovered(i, layers, documents);
        return new Style(sources, layers, document.get("sprite") instanceof String sprite ? sprite : null);
    }

    private static Source parseSource(String name, Object value) {
        if (!(value instanceof Map<?, ?> map))
            return null;
        boolean vector = "vector".equals(map.get("type"));
        if (!vector && !"raster".equals(map.get("type")) ||
                !(map.get("tiles") instanceof List<?> tiles) || tiles.isEmpty() || !(tiles.get(0) instanceof String urlPattern)) {
            log.warning("Ignoring source " + name + ": no vector or raster source with tile URLs");
            return null;
        }
        return new Source(name, vector, urlPattern, getInt(map, "minzoom", 0), getInt(map, "maxzoom", 22),
                getInt(map, "tileSize", 512));
    }

    private static int getInt(Map<?, ?> map, String key, int defaultValue) {
        return map.get(key) instanceof Number number ? number.intValue() : defaultValue;
    }

    private static double getDouble(Map<?, ?> map, String key, double defaultValue) {
        return map.get(key) instanceof Number number ? number.doubleValue() : defaultValue;
    }

    private static Layer parseLayer(Map<?, ?> document, Map<String, Source> sources, Set<String> reported) {
        if (document.get("layout") instanceof Map<?, ?> layout && "none".equals(layout.get(VISIBILITY)))
            return null;

        String id = String.valueOf(document.get("id"));
        LayerType type = LAYER_TYPES.get(String.valueOf(document.get("type")));
        if (type == null) {
            if (reported.add("type " + document.get("type")))
                log.warning("Not drawing layers of type " + document.get("type") + " like " + id);
            return null;
        }

        Source source = null;
        if (type != LayerType.BACKGROUND) {
            source = sources.get(String.valueOf(document.get("source")));
            if (source == null || source.vector() == (type == LayerType.RASTER)) {
                log.warning("Not drawing layer " + id + ": no fitting source " + document.get("source"));
                return null;
            }
        }

        Expression filter = null;
        if (document.get("filter") != null) {
            try {
                filter = Expression.compile(document.get("filter"));
            } catch (UnsupportedException e) {
                log.warning("Not drawing layer " + id + ": " + e.getMessage() + " in its filter is not supported");
                return null;
            }
        }

        Map<String, Expression> properties = new HashMap<>();
        for (String group : List.of("paint", "layout")) {
            if (!(document.get(group) instanceof Map<?, ?> map))
                continue;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String name = entry.getKey().toString();
                if (name.startsWith(EXTRUSION))
                    name = "fill-" + name.substring(EXTRUSION.length());
                if (IGNORED_PROPERTIES.contains(name))
                    continue;
                if (!PROPERTIES.get(type).contains(name)) {
                    if (reported.add("property " + name))
                        log.warning("Ignoring property " + name + " of layers like " + id + ": not supported");
                    continue;
                }
                try {
                    properties.put(name, compile(name, entry.getValue()));
                } catch (UnsupportedException e) {
                    log.warning("Ignoring property " + name + " of layer " + id + ": " + e.getMessage() + " is not supported");
                }
            }
        }
        Layer layer = new Layer(id, type, source, document.get("source-layer") instanceof String sourceLayer ? sourceLayer : null,
                getDouble(document, "minzoom", 0), getDouble(document, "maxzoom", MAXIMUM_ZOOM + 1), filter, properties);
        layer.keptInTile = document.get("metadata") instanceof Map<?, ?> metadata && Boolean.TRUE.equals(metadata.get(KEEP_IN_TILE));
        return layer;
    }

    private static Expression compile(String property, Object value) throws UnsupportedException {
        if (TEXT_LIST_PROPERTIES.contains(property) && value instanceof List<?> list && !list.isEmpty()) {
            try {
                return Expression.compile(value);
            } catch (UnsupportedException e) {
                // no expression: the list itself
                return Expression.compile(List.of("literal", list));
            }
        }
        return Expression.compile(value);
    }

    /**
     * The edges of a road are a line layer with a gap. Drawing them as one wide line is fast and looks the
     * same if a later layer fills the gap completely, which is what this looks for: an opaque line layer for
     * the same features that is as wide as the gap. Otherwise, as for half transparent tunnels, the gap has
     * to be cut out.
     */
    private static boolean isGapCovered(int index, List<Layer> layers, List<Map<?, ?>> documents) {
        Layer edge = layers.get(index);
        Object gapWidth = getPaint(documents.get(index), "line-gap-width");
        if (edge.type != LayerType.LINE || gapWidth == null)
            return false;

        for (int i = index + 1; i < layers.size(); i++) {
            Layer layer = layers.get(i);
            Map<?, ?> document = documents.get(i);
            if (layer.type == LayerType.LINE && layer.source == edge.source &&
                    Objects.equals(layer.sourceLayer, edge.sourceLayer) &&
                    layer.minimumZoom <= edge.minimumZoom && layer.maximumZoom >= edge.maximumZoom &&
                    Objects.equals(normalize(document.get("filter")), normalize(documents.get(index).get("filter"))) &&
                    Objects.equals(normalize(getPaint(document, "line-width")), normalize(gapWidth)) &&
                    getPaint(document, "line-opacity") == null && getPaint(document, "line-gap-width") == null &&
                    getPaint(document, "line-dasharray") == null && getPaint(document, "line-offset") == null)
                return true;
        }
        return false;
    }

    private static Object getPaint(Map<?, ?> document, String name) {
        return document.get("paint") instanceof Map<?, ?> paint ? paint.get(name) : null;
    }

    /**
     * Makes parsed JSON comparable, whatever classes the parser uses for it.
     */
    private static Object normalize(Object json) {
        if (json instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet())
                result.put(entry.getKey().toString(), normalize(entry.getValue()));
            return result;
        }
        if (json instanceof List<?> list) {
            List<Object> result = new ArrayList<>(list.size());
            for (Object element : list)
                result.add(normalize(element));
            return result;
        }
        return json instanceof Number number ? (Object) number.doubleValue() : json;
    }

    /**
     * One layer of the style with its filter and its paint and layout properties.
     */
    static class Layer {
        private final String id;
        private final LayerType type;
        private final Source source;
        private final String sourceLayer;
        private final double minimumZoom;
        private final double maximumZoom;
        private final Expression filter;
        private final Map<String, Expression> properties;
        private final Set<String> reported = new HashSet<>();
        private boolean gapCovered;
        private boolean keptInTile;

        private Layer(String id, LayerType type, Source source, String sourceLayer, double minimumZoom, double maximumZoom,
                      Expression filter, Map<String, Expression> properties) {
            this.id = id;
            this.type = type;
            this.source = source;
            this.sourceLayer = sourceLayer;
            this.minimumZoom = minimumZoom;
            this.maximumZoom = maximumZoom;
            this.filter = filter;
            this.properties = properties;
        }

        String getId() {
            return id;
        }

        LayerType getType() {
            return type;
        }

        /**
         * @return the source of the tiles, null for the background
         */
        Source getSource() {
            return source;
        }

        String getSourceLayer() {
            return sourceLayer;
        }

        boolean isVisible(double zoom) {
            return zoom >= minimumZoom && zoom < maximumZoom;
        }

        /**
         * @return whether a later layer paints over the gap of this line layer, see {@link Style#isGapCovered}
         */
        boolean isGapCovered() {
            return gapCovered;
        }

        /**
         * @return whether a text of this symbol layer that would cross the edge of its tile is moved into
         * the tile instead of being left out, as the names of countries and cities should not be missing
         */
        boolean isKeptInTile() {
            return keptInTile;
        }

        boolean has(String property) {
            return properties.containsKey(property);
        }

        boolean isFeatureDependent(String property) {
            Expression expression = properties.get(property);
            return expression != null && expression.isFeatureDependent();
        }

        boolean matches(double zoom, Properties feature) {
            if (filter == null)
                return true;
            try {
                return Boolean.TRUE.equals(filter.evaluate(zoom, feature));
            } catch (EvaluationException e) {
                return false;
            }
        }

        /**
         * @return the value of the property, null if it is not set or cannot be evaluated
         */
        private Object evaluate(String property, double zoom, Properties feature) {
            Expression expression = properties.get(property);
            if (expression == null)
                return null;
            try {
                return expression.evaluate(zoom, feature);
            } catch (EvaluationException e) {
                report(property, e.getMessage());
                return null;
            }
        }

        private void report(String property, String message) {
            boolean first;
            synchronized (reported) {
                first = reported.add(property);
            }
            if (first)
                log.warning("Using the default for property " + property + " of layer " + id + ": " + message);
        }

        /**
         * @return the value of the property as it is, null if it is not set or cannot be evaluated
         */
        Object getValue(String property, double zoom, Properties feature) {
            return evaluate(property, zoom, feature);
        }

        double getNumber(String property, double zoom, Properties feature, double defaultValue) {
            Object value = evaluate(property, zoom, feature);
            if (value instanceof Double number)
                return number;
            if (value != null)
                report(property, "no number: " + value);
            return defaultValue;
        }

        Color getColor(String property, double zoom, Properties feature, Color defaultValue) {
            Object value = evaluate(property, zoom, feature);
            if (value instanceof Color color)
                return color;
            if (value instanceof String string) {
                try {
                    return Colors.parse(string);
                } catch (EvaluationException e) {
                    report(property, e.getMessage());
                }
            } else if (value != null)
                report(property, "no color: " + value);
            return defaultValue;
        }

        String getString(String property, double zoom, Properties feature, String defaultValue) {
            Object value = evaluate(property, zoom, feature);
            if (value instanceof String string)
                return string;
            if (value != null)
                report(property, "no text: " + value);
            return defaultValue;
        }

        boolean getBoolean(String property, double zoom, Properties feature, boolean defaultValue) {
            Object value = evaluate(property, zoom, feature);
            if (value instanceof Boolean bool)
                return bool;
            if (value != null)
                report(property, "no boolean: " + value);
            return defaultValue;
        }

        /**
         * @return the numbers of a list like a dash pattern, null if the property is not set
         */
        float[] getNumbers(String property, double zoom, Properties feature) {
            Object value = evaluate(property, zoom, feature);
            if (value instanceof List<?> list && !list.isEmpty()) {
                float[] result = new float[list.size()];
                for (int i = 0; i < result.length; i++) {
                    if (!(list.get(i) instanceof Double number)) {
                        report(property, "no numbers: " + value);
                        return null;
                    }
                    result[i] = number.floatValue();
                }
                return result;
            }
            if (value != null)
                report(property, "no numbers: " + value);
            return null;
        }
    }
}
