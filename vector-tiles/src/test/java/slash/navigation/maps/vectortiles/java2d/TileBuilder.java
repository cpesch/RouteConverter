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

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Encodes vector tiles for tests, so that no tile of a map provider is needed.
 *
 * @author Christian Pesch
 */

class TileBuilder {
    private final ByteArrayOutputStream tile = new ByteArrayOutputStream();
    private ByteArrayOutputStream layer;
    private List<String> keys;
    private List<Object> values;

    TileBuilder layer(String name, int extent) {
        endLayer();
        layer = new ByteArrayOutputStream();
        keys = new ArrayList<>();
        values = new ArrayList<>();
        writeBytes(layer, 1, name.getBytes(UTF_8));
        writeVarint(layer, 5 << 3);
        writeVarint(layer, extent);
        // the version, a field the decoder has no use for
        writeVarint(layer, 15 << 3);
        writeVarint(layer, 2);
        return this;
    }

    /**
     * @param properties strings, booleans and numbers: Float, Double, Long (signed) and Integer (unsigned)
     */
    TileBuilder feature(int type, Map<String, Object> properties, int[] geometry) {
        ByteArrayOutputStream tags = new ByteArrayOutputStream();
        for (Map.Entry<String, Object> entry : properties.entrySet()) {
            if (!keys.contains(entry.getKey()))
                keys.add(entry.getKey());
            if (!values.contains(entry.getValue()))
                values.add(entry.getValue());
            writeVarint(tags, keys.indexOf(entry.getKey()));
            writeVarint(tags, values.indexOf(entry.getValue()));
        }
        ByteArrayOutputStream commands = new ByteArrayOutputStream();
        for (int command : geometry)
            writeVarint(commands, command & 0xffffffffL);

        ByteArrayOutputStream feature = new ByteArrayOutputStream();
        writeBytes(feature, 2, tags.toByteArray());
        writeVarint(feature, 3 << 3);
        writeVarint(feature, type);
        writeBytes(feature, 4, commands.toByteArray());
        writeBytes(layer, 2, feature.toByteArray());
        return this;
    }

    byte[] build() {
        endLayer();
        return tile.toByteArray();
    }

    private void endLayer() {
        if (layer == null)
            return;
        for (String key : keys)
            writeBytes(layer, 3, key.getBytes(UTF_8));
        for (Object value : values)
            writeBytes(layer, 4, encodeValue(value));
        writeBytes(tile, 3, layer.toByteArray());
        layer = null;
    }

    private static byte[] encodeValue(Object value) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        switch (value) {
            case String string -> writeBytes(result, 1, string.getBytes(UTF_8));
            case Float number -> {
                writeVarint(result, 2 << 3 | 5);
                writeFixed(result, Float.floatToIntBits(number), 4);
            }
            case Double number -> {
                writeVarint(result, 3 << 3 | 1);
                writeFixed(result, Double.doubleToLongBits(number), 8);
            }
            case Long number -> {
                writeVarint(result, 6 << 3);
                writeVarint(result, (number << 1) ^ (number >> 63));
            }
            case Integer number -> {
                writeVarint(result, 5 << 3);
                writeVarint(result, number);
            }
            case Boolean bool -> {
                writeVarint(result, 7 << 3);
                writeVarint(result, bool ? 1 : 0);
            }
            default -> throw new IllegalArgumentException("Cannot encode " + value);
        }
        return result.toByteArray();
    }

    private static void writeBytes(ByteArrayOutputStream out, int field, byte[] bytes) {
        writeVarint(out, field << 3 | 2);
        writeVarint(out, bytes.length);
        out.writeBytes(bytes);
    }

    private static void writeVarint(ByteArrayOutputStream out, long value) {
        while ((value & ~0x7fL) != 0) {
            out.write((int) (value & 0x7f | 0x80));
            value >>>= 7;
        }
        out.write((int) value);
    }

    private static void writeFixed(ByteArrayOutputStream out, long value, int bytes) {
        for (int i = 0; i < bytes; i++)
            out.write((int) (value >>> (8 * i)));
    }

    /**
     * @param points x and y by turns
     * @return the commands for one line through the points
     */
    static int[] line(int... points) {
        return path(false, points);
    }

    /**
     * @param points x and y by turns, without repeating the first point at the end
     * @return the commands for one ring; clockwise on the screen it is the outside of a polygon
     */
    static int[] polygon(int... points) {
        return path(true, points);
    }

    /**
     * A further ring of a polygon. Counterclockwise on the screen it is a hole.
     *
     * @param lastX the last point of the commands before, from which this ring counts on
     */
    static int[] polygonAfter(int lastX, int lastY, int... points) {
        int[] result = path(true, points);
        result[1] = zigZag(points[0] - lastX);
        result[2] = zigZag(points[1] - lastY);
        return result;
    }

    static int[] point(int x, int y) {
        return new int[]{1 << 3 | 1, zigZag(x), zigZag(y)};
    }

    /**
     * @return the commands of the parts one after the other. Every part counts on from the last point of
     * the one before, so lines have to start at 0/0 after a part that ended there
     */
    static int[] concat(int[]... parts) {
        int length = 0;
        for (int[] part : parts)
            length += part.length;
        int[] result = new int[length];
        int position = 0;
        for (int[] part : parts) {
            System.arraycopy(part, 0, result, position, part.length);
            position += part.length;
        }
        return result;
    }

    private static int[] path(boolean close, int... points) {
        int count = points.length / 2;
        int[] result = new int[3 + 1 + 2 * (count - 1) + (close ? 1 : 0)];
        int position = 0;
        result[position++] = 1 << 3 | 1;
        result[position++] = zigZag(points[0]);
        result[position++] = zigZag(points[1]);
        result[position++] = (count - 1) << 3 | 2;
        for (int i = 1; i < count; i++) {
            result[position++] = zigZag(points[2 * i] - points[2 * i - 2]);
            result[position++] = zigZag(points[2 * i + 1] - points[2 * i - 1]);
        }
        if (close)
            result[position] = 1 << 3 | 7;
        return result;
    }

    private static int zigZag(int value) {
        return (value << 1) ^ (value >> 31);
    }
}
