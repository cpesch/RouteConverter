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


    Translated to Java from GPSBabel parse.cc (master 3b7c614) for RouteConverter, 2027; modified.
    Copyright (C) 2007 Olaf Klein, o.b.klein@gpsbabel.org
*/

package slash.navigation.garmin;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the numbers of Garmin text files, which Windows writes with the decimal separator of the user.
 * <p>
 * The fields of a line are separated by tabs, so a comma or point within a number can only separate
 * decimals or group thousands:
 * <ul>
 * <li>a number with both characters: the last one separates the decimals, the other one groups</li>
 * <li>a number with one of them several times: it groups</li>
 * <li>a number with one of them once: it separates the decimals, unless three digits follow one to three
 * digits that do not start with 0 and the file is known to separate decimals with the other character -
 * then it groups, like 1.234 m in a file with decimal commas</li>
 * </ul>
 * The decimal separator of the file is taken from its positions, which never group thousands, else from
 * the first number that can only be read one way.
 *
 * @author Christian Pesch
 */

class GarminTxtNumbers {
    private static final Pattern NUMBER = Pattern.compile("([+-]?[\\d.,]*\\d[\\d.,]*(?:[eE][+-]?\\d+)?)\\s*(.*)");
    private static final Pattern GROUPED = Pattern.compile("[+-]?[1-9]\\d{0,2}[.,]\\d{3}");

    // GPSBabel takes values from 1e25 as unknown, and its own unknown altitude is -99999999
    private static final double UNKNOWN = 99999999.0;

    private static final double METERS_PER_FOOT = 0.3048;
    private static final double METERS_PER_MILE = 1609.344;
    private static final double METERS_PER_NAUTICAL_MILE = 1852.0;
    private static final double METERS_PER_FATHOM = 1.8288;

    // '.', ',' or 0 if unknown
    private final char decimalSeparator;

    GarminTxtNumbers(List<String> positions, List<String> values) {
        this.decimalSeparator = detect(positions, values);
    }

    char getDecimalSeparator() {
        return decimalSeparator;
    }

    private static char detect(List<String> positions, List<String> values) {
        for (String position : positions) {
            if (position.indexOf(',') != -1)
                return ',';
            if (position.indexOf('.') != -1)
                return '.';
        }
        for (String value : values) {
            Matcher matcher = NUMBER.matcher(value);
            if (!matcher.matches())
                continue;
            String number = matcher.group(1);
            int comma = number.lastIndexOf(',');
            int point = number.lastIndexOf('.');
            if (comma != -1 && point != -1)
                return comma > point ? ',' : '.';
            int separator = Math.max(comma, point);
            if (separator != -1 && number.indexOf(number.charAt(separator)) == separator && !GROUPED.matcher(number).matches())
                return number.charAt(separator);
        }
        return 0;
    }

    // returns null for a text that is not a finite number
    Double parse(String number) {
        int comma = number.lastIndexOf(',');
        int point = number.lastIndexOf('.');
        String result = number;
        if (comma != -1 && point != -1) {
            char grouping = comma > point ? '.' : ',';
            result = number.replace(String.valueOf(grouping), "");
        } else if (comma != -1 || point != -1) {
            char separator = comma != -1 ? ',' : '.';
            boolean several = number.indexOf(separator) != number.lastIndexOf(separator);
            if (several || decimalSeparator != 0 && decimalSeparator != separator && GROUPED.matcher(number).matches())
                result = number.replace(String.valueOf(separator), "");
        }
        try {
            double value = Double.parseDouble(result.replace(',', '.'));
            return Double.isFinite(value) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // parse_distance(): returns meters or null
    Double parseDistance(String value) {
        Matcher matcher = NUMBER.matcher(value.trim());
        if (!matcher.matches())
            return null;
        Double number = parse(matcher.group(1));
        if (number == null || Math.abs(number) >= UNKNOWN)
            return null;
        return switch (matcher.group(2).trim().toLowerCase(Locale.ROOT)) {
            case "", "m" -> number;
            case "ft", "feet" -> number * METERS_PER_FOOT;
            case "k", "km" -> number * 1000.0;
            case "nm" -> number * METERS_PER_NAUTICAL_MILE;
            case "mi" -> number * METERS_PER_MILE;
            case "fa" -> number * METERS_PER_FATHOM;
            default -> null;
        };
    }

    // parse_speed(): returns km/h or null
    Double parseSpeed(String value) {
        Matcher matcher = NUMBER.matcher(value.trim());
        if (!matcher.matches())
            return null;
        Double number = parse(matcher.group(1));
        if (number == null || number < 0.0 || number >= UNKNOWN)
            return null;
        return switch (matcher.group(2).trim().toLowerCase(Locale.ROOT)) {
            case "", "m/s", "mps" -> number * 3.6;
            case "kph", "km/h", "kmh" -> number;
            case "kt", "knot" -> number * METERS_PER_NAUTICAL_MILE / 1000.0;
            case "mph", "mi/h", "mih" -> number * METERS_PER_MILE / 1000.0;
            default -> null;
        };
    }

    // returns the degrees of a course like "221° true" or null
    Double parseCourse(String value) {
        Matcher matcher = NUMBER.matcher(value.trim());
        if (!matcher.matches())
            return null;
        Double number = parse(matcher.group(1));
        return number != null && number >= 0.0 && number <= 360.0 ? number : null;
    }
}
