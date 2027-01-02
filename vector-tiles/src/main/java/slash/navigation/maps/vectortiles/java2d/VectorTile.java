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

import java.awt.geom.Path2D;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * A decoded Mapbox Vector Tile: layers of features with attributes and a geometry in tile coordinates.
 * Reads the protocol buffer encoding of version 2 of the specification itself.
 *
 * @author Christian Pesch
 */

class VectorTile {
    // in pixels: points that are closer to the one before are left out of a path
    private static final double MINIMUM_STEP = 0.3;
    static final int POINT = 1;
    static final int LINE = 2;
    static final int POLYGON = 3;

    private static final int DEFAULT_EXTENT = 4096;
    private static final int MOVE_TO = 1;
    private static final int LINE_TO = 2;
    private static final int CLOSE_PATH = 7;

    static final VectorTile EMPTY = new VectorTile(Map.of());

    private final Map<String, Layer> layers;

    private VectorTile(Map<String, Layer> layers) {
        this.layers = layers;
    }

    /**
     * @return the layer or null if the tile has none with this name
     */
    Layer getLayer(String name) {
        return layers.get(name);
    }

    int getFeatureCount() {
        return layers.values().stream().mapToInt(layer -> layer.features.size()).sum();
    }

    /**
     * @param bytes the tile as the server sent it, compressed with gzip or not
     */
    static VectorTile decode(byte[] bytes) throws IOException {
        if (bytes.length > 2 && bytes[0] == (byte) 0x1f && bytes[1] == (byte) 0x8b) {
            try (GZIPInputStream inputStream = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                bytes = inputStream.readAllBytes();
            }
        }

        try {
            Map<String, Layer> layers = new HashMap<>();
            Reader reader = new Reader(bytes, 0, bytes.length);
            while (reader.hasMore()) {
                int key = reader.readInt();
                if (key >>> 3 == 3 && (key & 7) == 2) {
                    Layer layer = decodeLayer(reader.readMessage());
                    layers.put(layer.name, layer);
                } else
                    reader.skip(key & 7);
            }
            return new VectorTile(layers);
        } catch (RuntimeException e) {
            throw new IOException("Invalid vector tile: " + e, e);
        }
    }

    private static Layer decodeLayer(Reader reader) {
        String name = "";
        int extent = DEFAULT_EXTENT;
        List<String> keys = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        List<Reader> features = new ArrayList<>();
        while (reader.hasMore()) {
            int key = reader.readInt();
            switch (key >>> 3) {
                case 1 -> name = reader.readString();
                case 2 -> features.add(reader.readMessage());
                case 3 -> keys.add(reader.readString());
                case 4 -> values.add(decodeValue(reader.readMessage()));
                case 5 -> extent = reader.readInt();
                default -> reader.skip(key & 7);
            }
        }

        Layer layer = new Layer(name, extent, keys, values.toArray(), new ArrayList<>(features.size()));
        for (Reader feature : features)
            layer.features.add(decodeFeature(layer, feature));
        return layer;
    }

    /**
     * All numbers become doubles, as the expressions of a style know one number type only.
     */
    private static Object decodeValue(Reader reader) {
        Object value = null;
        while (reader.hasMore()) {
            int key = reader.readInt();
            switch (key >>> 3) {
                case 1 -> value = reader.readString();
                case 2 -> value = (double) Float.intBitsToFloat(reader.readFixed32());
                case 3 -> value = Double.longBitsToDouble(reader.readFixed64());
                case 4, 5 -> value = (double) reader.readLong();
                case 6 -> {
                    long zigZag = reader.readLong();
                    value = (double) ((zigZag >>> 1) ^ -(zigZag & 1));
                }
                case 7 -> value = reader.readLong() != 0;
                default -> reader.skip(key & 7);
            }
        }
        return value;
    }

    private static Feature decodeFeature(Layer layer, Reader reader) {
        int type = 0;
        int[] tags = {};
        int[] geometry = {};
        while (reader.hasMore()) {
            int key = reader.readInt();
            switch (key >>> 3) {
                case 2 -> tags = reader.readMessage().readInts();
                case 3 -> type = reader.readInt();
                case 4 -> geometry = reader.readMessage().readInts();
                default -> reader.skip(key & 7);
            }
        }
        if (tags.length % 2 != 0)
            throw new IllegalArgumentException("odd number of tags");
        for (int i = 0; i < tags.length; i += 2) {
            if (tags[i] < 0 || tags[i] >= layer.keys.size() || tags[i + 1] < 0 || tags[i + 1] >= layer.values.length)
                throw new IllegalArgumentException("tag out of range");
        }
        return new Feature(layer, type, tags, geometry);
    }

    static class Layer {
        private final String name;
        private final int extent;
        private final List<String> keys;
        private final Map<String, Integer> keyIndex = new HashMap<>();
        private final Object[] values;
        private final List<Feature> features;

        private Layer(String name, int extent, List<String> keys, Object[] values, List<Feature> features) {
            this.name = name;
            this.extent = extent;
            this.keys = keys;
            this.values = values;
            this.features = features;
            for (int i = 0; i < keys.size(); i++)
                keyIndex.putIfAbsent(keys.get(i), i);
        }

        String getName() {
            return name;
        }

        /**
         * @return the edge length of the tile in the coordinates of the geometries
         */
        int getExtent() {
            return extent;
        }

        List<Feature> getFeatures() {
            return features;
        }
    }

    static class Feature implements Expression.Properties {
        private final Layer layer;
        private final int type;
        private final int[] tags;
        private final int[] geometry;

        private Feature(Layer layer, int type, int[] tags, int[] geometry) {
            this.layer = layer;
            this.type = type;
            this.tags = tags;
            this.geometry = geometry;
        }

        /**
         * @return {@link #POINT}, {@link #LINE}, {@link #POLYGON} or 0 if unknown
         */
        int getType() {
            return type;
        }

        public String getGeometryType() {
            return switch (type) {
                case POINT -> "Point";
                case LINE -> "LineString";
                case POLYGON -> "Polygon";
                default -> null;
            };
        }

        public Object get(String key) {
            Integer index = layer.keyIndex.get(key);
            if (index == null)
                return null;
            for (int i = 0; i < tags.length; i += 2) {
                if (tags[i] == index)
                    return layer.values[tags[i + 1]];
            }
            return null;
        }

        public boolean has(String key) {
            Integer index = layer.keyIndex.get(key);
            if (index == null)
                return false;
            for (int i = 0; i < tags.length; i += 2) {
                if (tags[i] == index)
                    return true;
            }
            return false;
        }

        /**
         * Adds the geometry to a path: the rings of polygons are closed, lines and points are open sub paths.
         *
         * @param scale the pixels per tile coordinate
         */
        void appendTo(Path2D path, double scale) {
            // tiles for small scales have many points within one pixel, which cost time and show nothing
            double lastX = 0, lastY = 0;
            int x = 0, y = 0, i = 0;
            while (i < geometry.length) {
                int command = geometry[i++];
                int id = command & 7, count = command >>> 3;
                if (id == CLOSE_PATH) {
                    path.closePath();
                    continue;
                }
                if (id != MOVE_TO && id != LINE_TO)
                    return;
                for (int j = 0; j < count && i + 1 < geometry.length; j++) {
                    x += zigZag(geometry[i++]);
                    y += zigZag(geometry[i++]);
                    double pixelX = x * scale, pixelY = y * scale;
                    if (id == MOVE_TO)
                        path.moveTo(pixelX, pixelY);
                    else if (j == count - 1 || Math.abs(pixelX - lastX) >= MINIMUM_STEP || Math.abs(pixelY - lastY) >= MINIMUM_STEP)
                        path.lineTo(pixelX, pixelY);
                    else
                        continue;
                    lastX = pixelX;
                    lastY = pixelY;
                }
            }
        }

        /**
         * @param scale the pixels per tile coordinate
         * @return the sub paths as x and y by turns; a closed ring ends with its first point
         */
        List<double[]> getLines(double scale) {
            List<double[]> result = new ArrayList<>();
            double[] line = null;
            int length = 0;
            int x = 0, y = 0, i = 0;
            while (i < geometry.length) {
                int command = geometry[i++];
                int id = command & 7, count = command >>> 3;
                if (id == CLOSE_PATH) {
                    if (line != null && length >= 2) {
                        line = Arrays.copyOf(line, length + 2);
                        line[length++] = line[0];
                        line[length++] = line[1];
                    }
                    continue;
                }
                if (id != MOVE_TO && id != LINE_TO)
                    break;
                for (int j = 0; j < count && i + 1 < geometry.length; j++) {
                    x += zigZag(geometry[i++]);
                    y += zigZag(geometry[i++]);
                    if (id == MOVE_TO) {
                        if (line != null)
                            result.add(Arrays.copyOf(line, length));
                        line = new double[8];
                        length = 0;
                    } else if (line == null)
                        continue;
                    if (length + 2 > line.length)
                        line = Arrays.copyOf(line, Math.max(line.length * 2, length + 2 * (count - j)));
                    line[length++] = x * scale;
                    line[length++] = y * scale;
                }
            }
            if (line != null)
                result.add(Arrays.copyOf(line, length));
            return result;
        }

        private static int zigZag(int value) {
            return (value >>> 1) ^ -(value & 1);
        }
    }

    /**
     * Reads the wire format of protocol buffers from a part of a byte array.
     */
    private static class Reader {
        private final byte[] bytes;
        private final int end;
        private int position;

        private Reader(byte[] bytes, int position, int end) {
            this.bytes = bytes;
            this.position = position;
            this.end = end;
        }

        private boolean hasMore() {
            return position < end;
        }

        private long readLong() {
            long result = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (position >= end)
                    throw new IllegalArgumentException("truncated number");
                byte b = bytes[position++];
                result |= (long) (b & 0x7f) << shift;
                if (b >= 0)
                    return result;
            }
            throw new IllegalArgumentException("number too long");
        }

        private int readInt() {
            return (int) readLong();
        }

        private int readFixed32() {
            if (position + 4 > end)
                throw new IllegalArgumentException("truncated number");
            int result = (bytes[position] & 0xff) | (bytes[position + 1] & 0xff) << 8 |
                    (bytes[position + 2] & 0xff) << 16 | (bytes[position + 3] & 0xff) << 24;
            position += 4;
            return result;
        }

        private long readFixed64() {
            long low = readFixed32() & 0xffffffffL;
            return low | (long) readFixed32() << 32;
        }

        private Reader readMessage() {
            long length = readLong();
            if (length < 0 || length > end - position)
                throw new IllegalArgumentException("truncated message");
            Reader result = new Reader(bytes, position, position + (int) length);
            position += (int) length;
            return result;
        }

        private String readString() {
            Reader reader = readMessage();
            return new String(bytes, reader.position, reader.end - reader.position, UTF_8);
        }

        private int[] readInts() {
            int[] result = new int[end - position];
            int count = 0;
            while (hasMore())
                result[count++] = readInt();
            return Arrays.copyOf(result, count);
        }

        private void skip(int wireType) {
            switch (wireType) {
                case 0 -> readLong();
                case 1 -> readFixed64();
                case 2 -> readMessage();
                case 5 -> readFixed32();
                default -> throw new IllegalArgumentException("unsupported wire type " + wireType);
            }
        }
    }
}
