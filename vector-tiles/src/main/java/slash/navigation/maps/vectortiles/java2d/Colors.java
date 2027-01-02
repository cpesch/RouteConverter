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

import java.awt.Color;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads the colors of a style: <code>#rgb</code>, <code>#rrggbb</code>, both also with a fourth part for
 * the opacity, <code>rgb()</code>, <code>rgba()</code>, <code>hsl()</code> and <code>hsla()</code>.
 *
 * @author Christian Pesch
 */

class Colors {
    private static final Map<String, Color> COLORS = new ConcurrentHashMap<>();

    private Colors() {
    }

    /**
     * @throws Expression.EvaluationException if the text is no color in a known notation
     */
    static Color parse(String text) {
        Color color = COLORS.get(text);
        if (color == null) {
            color = decode(text);
            // a style has a few dozen colors, attributes of features could bring any number of texts
            if (COLORS.size() < 1024)
                COLORS.put(text, color);
        }
        return color;
    }

    private static Color decode(String text) {
        String trimmed = text.trim();
        try {
            if (trimmed.startsWith("#"))
                return decodeHex(trimmed.substring(1), text);
            int open = trimmed.indexOf('('), close = trimmed.lastIndexOf(')');
            if (open > 0 && close == trimmed.length() - 1) {
                String[] parts = trimmed.substring(open + 1, close).trim().split("\\s*[,/]\\s*|\\s+");
                switch (trimmed.substring(0, open).trim().toLowerCase(Locale.ROOT)) {
                    case "rgb", "rgba" -> {
                        if (parts.length == 3 || parts.length == 4)
                            return new Color(toChannel(parts[0]), toChannel(parts[1]), toChannel(parts[2]),
                                    parts.length == 4 ? toAlpha(parts[3]) : 255);
                    }
                    case "hsl", "hsla" -> {
                        if (parts.length == 3 || parts.length == 4)
                            return fromHsl(toHue(parts[0]), toFraction(parts[1]), toFraction(parts[2]),
                                    parts.length == 4 ? toAlpha(parts[3]) : 255);
                    }
                }
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new Expression.EvaluationException("Unsupported color " + text);
    }

    private static Color decodeHex(String digits, String text) {
        long value = Long.parseLong(digits, 16);
        switch (digits.length()) {
            case 3, 4 -> {
                // each digit stands for two: #fc8 is #ffcc88
                int shift = digits.length() == 4 ? 4 : 0;
                int alpha = digits.length() == 4 ? (int) (value & 0xF) * 17 : 255;
                return new Color((int) (value >> (8 + shift) & 0xF) * 17, (int) (value >> (4 + shift) & 0xF) * 17,
                        (int) (value >> shift & 0xF) * 17, alpha);
            }
            case 6 -> {
                return new Color((int) value);
            }
            case 8 -> {
                return new Color((int) (value >> 24 & 0xFF), (int) (value >> 16 & 0xFF), (int) (value >> 8 & 0xFF),
                        (int) (value & 0xFF));
            }
            default -> throw new Expression.EvaluationException("Unsupported color " + text);
        }
    }

    private static int toChannel(String text) {
        double value = text.endsWith("%") ? parse(text, 1) * 2.55 : Double.parseDouble(text);
        return (int) Math.round(Math.clamp(value, 0, 255));
    }

    private static int toAlpha(String text) {
        double value = text.endsWith("%") ? parse(text, 1) / 100 : Double.parseDouble(text);
        return (int) Math.round(Math.clamp(value, 0, 1) * 255);
    }

    private static double toHue(String text) {
        double degrees = Double.parseDouble(text.endsWith("deg") ? text.substring(0, text.length() - 3) : text);
        return ((degrees % 360) + 360) % 360;
    }

    private static double toFraction(String text) {
        if (!text.endsWith("%"))
            throw new NumberFormatException(text);
        return Math.clamp(parse(text, 1) / 100, 0, 1);
    }

    private static double parse(String text, int suffixLength) {
        return Double.parseDouble(text.substring(0, text.length() - suffixLength));
    }

    private static Color fromHsl(double hue, double saturation, double lightness, int alpha) {
        double chroma = (1 - Math.abs(2 * lightness - 1)) * saturation;
        double sector = hue / 60;
        double second = chroma * (1 - Math.abs(sector % 2 - 1));
        double red = 0, green = 0, blue = 0;
        switch ((int) sector) {
            case 0 -> { red = chroma; green = second; }
            case 1 -> { red = second; green = chroma; }
            case 2 -> { green = chroma; blue = second; }
            case 3 -> { green = second; blue = chroma; }
            case 4 -> { red = second; blue = chroma; }
            default -> { red = chroma; blue = second; }
        }
        double lift = lightness - chroma / 2;
        return new Color((int) Math.round((red + lift) * 255), (int) Math.round((green + lift) * 255),
                (int) Math.round((blue + lift) * 255), alpha);
    }
}
