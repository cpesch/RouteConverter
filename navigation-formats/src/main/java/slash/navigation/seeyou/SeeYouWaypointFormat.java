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

    Translated to Java from GPSBabel style/cup.style (master 6b0822b) for RouteConverter, 2026; modified.
    Copyright (C) 2006 Robert Lipe (style/cup.style, based on sample files by Krzysztof Wojtas)
*/

package slash.navigation.seeyou;

import slash.navigation.base.GpxBackedNavigationFormat;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.base.UnreadableFileException;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.singletonList;
import static slash.navigation.base.RouteCharacteristics.Waypoints;
import static slash.navigation.gpsbabel.GpsBabelText.cleanField;
import static slash.navigation.gpsbabel.GpsBabelText.decodeUtf8OrCp1252;
import static slash.navigation.gpsbabel.GpsBabelText.stripBom;

/**
 * Reads and writes the waypoints of SeeYou (.cup) files, the format of gliding instruments and software like
 * SeeYou and XCSoar: a header line that names the columns, one waypoint per line with coordinates like
 * <code>5107.830N</code> and <code>01410.467E</code>, and optionally tasks after the line
 * {@code -----Related Tasks-----}.
 * <p>
 * Columns are found by their name in the header, in any order. Tasks are neither read nor written. A file is only
 * read when its header names the columns of a CUP file and at least one line has coordinates in degrees and
 * minutes, so that other comma separated files are left to the CSV formats. Text that is not UTF-8 is read as
 * Windows-1252; files are written as UTF-8.
 *
 * @author Christian Pesch
 */

public class SeeYouWaypointFormat extends GpxBackedNavigationFormat {
    private static final String TASKS_MARKER = "-----Related Tasks-----";
    private static final String HEADER = "name,code,country,lat,lon,elev,style,rwdir,rwlen,freq,desc";
    private static final String RECORD_DELIMITER = "\r\n";
    private static final int CODE_LENGTH = 8;
    private static final double METERS_PER_FOOT = 0.3048;
    // thousandths of a minute in one degree
    private static final long UNITS_PER_DEGREE = 60000;
    // the header has to be found within this many bytes, so that other large files are not read completely
    private static final int HEADER_SEARCH_LIMIT = 64 * 1024;

    private static final Pattern LINE_BREAK = Pattern.compile("\r\n|\r|\n");
    private static final Pattern LATITUDE = Pattern.compile("(\\d{2})(\\d{2}\\.\\d+)\\s*([NS])");
    private static final Pattern LONGITUDE = Pattern.compile("(\\d{3})(\\d{2}\\.\\d+)\\s*([EW])");
    // a value with a hemisphere letter: a coordinate in some notation, but not in decimal degrees
    private static final Pattern HEMISPHERE_COORDINATE = Pattern.compile("\\d[\\d.]*\\s*[NSEW]");
    private static final Pattern ELEVATION = Pattern.compile("([+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+))\\s*(m|ft)?",
            Pattern.CASE_INSENSITIVE);

    public String getExtension() {
        return ".cup";
    }

    public String getName() {
        return "SeeYou Waypoints (*" + getExtension() + ")";
    }

    public boolean isSupportsMultipleRoutes() {
        return false;
    }

    protected List<RouteCharacteristics> getWriteCharacteristics() {
        return singletonList(Waypoints);
    }

    // read

    // the columns of the header line by their meaning, -1 for a column that is missing
    private record Columns(int name, int code, int latitude, int longitude, int elevation, int description) {
    }

    private static int indexOfColumn(List<String> header, String... names) {
        for (int i = 0; i < header.size(); i++)
            for (String name : names)
                if (header.get(i).equalsIgnoreCase(name))
                    return i;
        return -1;
    }

    // returns null if the line is not the header of a CUP file
    private static Columns parseHeader(String line) {
        List<String> header = splitFields(line);
        int name = indexOfColumn(header, "name", "title");
        int code = indexOfColumn(header, "code");
        int latitude = indexOfColumn(header, "lat", "latitude");
        int longitude = indexOfColumn(header, "lon", "longitude");
        int elevation = indexOfColumn(header, "elev", "elevation");
        if (name == -1 || code == -1 || latitude == -1 || longitude == -1 || elevation == -1 ||
                indexOfColumn(header, "style") == -1)
            return null;
        return new Columns(name, code, latitude, longitude, elevation, indexOfColumn(header, "desc", "description"));
    }

    private static boolean startsWithHeader(byte[] start) {
        String text = new String(stripBom(start), ISO_8859_1);
        for (String line : LINE_BREAK.split(text))
            if (!line.isBlank())
                return parseHeader(line) != null;
        return false;
    }

    private static int skipBlanks(String line, int index) {
        while (index < line.length() && line.charAt(index) <= ' ')
            index++;
        return index;
    }

    /**
     * Splits a line at the commas. A field that starts with a double quote ends at the first double quote that is
     * followed by a comma or the end of the line, apart from blanks. Every other double quote is text, like the
     * inches of 20" ditch.
     */
    static List<String> splitFields(String line) {
        List<String> fields = new ArrayList<>();
        int start = 0;
        // once no closing quote was found, there is none further right either
        boolean unclosed = false;
        while (true) {
            int opening = skipBlanks(line, start);
            int closing = -1;
            if (!unclosed && line.startsWith("\"", opening)) {
                for (int i = line.indexOf('"', opening + 1); i != -1; i = line.indexOf('"', i + 1)) {
                    int next = skipBlanks(line, i + 1);
                    if (next == line.length() || line.charAt(next) == ',') {
                        closing = i;
                        break;
                    }
                }
                unclosed = closing == -1;
            }

            int end = line.indexOf(',', closing != -1 ? closing : start);
            if (end == -1)
                end = line.length();
            fields.add(closing != -1 ?
                    line.substring(opening + 1, closing).replace("\"\"", "\"").trim() :
                    line.substring(start, end).trim());
            if (end == line.length())
                return fields;
            start = end + 1;
        }
    }

    private static String field(List<String> fields, int index) {
        return index != -1 && index < fields.size() ? fields.get(index) : "";
    }

    // returns null for a value that is not a coordinate in degrees and minutes within the given range
    private static Double parseCoordinate(Pattern pattern, String value, double maximum) {
        Matcher matcher = pattern.matcher(value);
        if (!matcher.matches())
            return null;
        double minutes = Double.parseDouble(matcher.group(2));
        double degrees = Integer.parseInt(matcher.group(1)) + minutes / 60.0;
        if (minutes >= 60.0 || degrees > maximum)
            return null;
        char hemisphere = matcher.group(3).charAt(0);
        return hemisphere == 'S' || hemisphere == 'W' ? -degrees : degrees;
    }

    private static Double parseElevation(String value) {
        Matcher matcher = ELEVATION.matcher(value);
        if (!matcher.matches())
            return null;
        double elevation = Double.parseDouble(matcher.group(1));
        if ("ft".equalsIgnoreCase(matcher.group(2)))
            elevation *= METERS_PER_FOOT;
        return Double.isFinite(elevation) ? elevation : null;
    }

    private String emptyToNull(String string) {
        String result = stripIllegalXmlCharacters(string).trim();
        return result.isEmpty() ? null : result;
    }

    private GpxPosition parsePosition(List<String> fields, Columns columns) {
        Double latitude = parseCoordinate(LATITUDE, field(fields, columns.latitude()), 90.0);
        Double longitude = parseCoordinate(LONGITUDE, field(fields, columns.longitude()), 180.0);
        if (latitude == null || longitude == null)
            return null;

        String name = emptyToNull(field(fields, columns.name()));
        if (name == null)
            name = emptyToNull(field(fields, columns.code()));
        String description = asDescription(name, emptyToNull(field(fields, columns.description())));
        return new GpxPosition(longitude, latitude, parseElevation(field(fields, columns.elevation())),
                null, null, description);
    }

    protected List<GpxRoute> readRoutes(InputStream source) throws IOException {
        byte[] start = source.readNBytes(HEADER_SEARCH_LIMIT);
        if (!startsWithHeader(start))
            return null;

        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.write(start);
        source.transferTo(content);

        Columns columns = null;
        boolean hemisphereCoordinates = false;
        List<GpxPosition> positions = new ArrayList<>();
        for (String line : LINE_BREAK.split(decodeUtf8OrCp1252(content.toByteArray()))) {
            if (line.isBlank())
                continue;
            if (columns == null) {
                columns = parseHeader(line);
                if (columns == null)
                    return null;
                continue;
            }
            if (line.trim().regionMatches(true, 0, TASKS_MARKER, 0, TASKS_MARKER.length()))
                break;

            List<String> fields = splitFields(line);
            GpxPosition position = parsePosition(fields, columns);
            if (position != null)
                positions.add(position);
            else if (HEMISPHERE_COORDINATE.matcher(field(fields, columns.latitude())).matches() ||
                    HEMISPHERE_COORDINATE.matcher(field(fields, columns.longitude())).matches())
                hemisphereCoordinates = true;
        }

        if (positions.isEmpty()) {
            if (hemisphereCoordinates)
                throw new UnreadableFileException("SeeYou file has no waypoint with valid coordinates");
            return null;
        }
        return singletonList(new GpxRoute(new Gpx10Format(), Waypoints, null, null, positions));
    }

    // write

    // rounds to thousandths of a minute first, so that the minutes never become 60.000
    static String formatCoordinate(double value, int degreeDigits, char positive, char negative) {
        long units = Math.round(Math.abs(value) * UNITS_PER_DEGREE);
        long minutes = units % UNITS_PER_DEGREE;
        return String.format(Locale.ROOT, "%0" + degreeDigits + "d%02d.%03d%c", units / UNITS_PER_DEGREE,
                minutes / 1000, minutes % 1000, value < 0 && units != 0 ? negative : positive);
    }

    private static boolean isCoordinate(Double value, double maximum) {
        return value != null && Math.abs(value) <= maximum;
    }

    // a double quote would end the quoted field, a line break the record
    private static String clean(String string) {
        return string == null ? "" : cleanField(string.replace("\"", ""), "").trim();
    }

    private static String truncate(String string, int length) {
        if (string.length() <= length)
            return string;
        if (length <= 0)
            return "";
        int end = Character.isHighSurrogate(string.charAt(length - 1)) ? length - 1 : length;
        return string.substring(0, end).trim();
    }

    /**
     * Hands out unique values, compared without regard to case: Name, Name.1, Name.2 and so on.
     */
    private static class UniqueValues {
        private final Set<String> used = new HashSet<>();
        private final Map<String, Integer> counters = new HashMap<>();
        private final int maximumLength;

        UniqueValues(int maximumLength) {
            this.maximumLength = maximumLength;
        }

        String add(String value) {
            String result = truncate(value, maximumLength);
            // counted by the shortened value: many names share their first characters
            String key = result.toLowerCase(Locale.ROOT);
            int counter = counters.getOrDefault(key, 0);
            while (!used.add(result.toLowerCase(Locale.ROOT))) {
                String suffix = "." + ++counter;
                result = truncate(value, maximumLength - suffix.length()) + suffix;
            }
            counters.put(key, counter);
            return result;
        }
    }

    private static String quote(String string) {
        return "\"" + string + "\"";
    }

    public void write(GpxRoute route, OutputStream target, int startIndex, int endIndex) throws IOException {
        UniqueValues names = new UniqueValues(Integer.MAX_VALUE);
        UniqueValues codes = new UniqueValues(CODE_LENGTH);
        StringBuilder buffer = new StringBuilder(HEADER).append(RECORD_DELIMITER);
        List<GpxPosition> positions = route.getPositions();
        int count = 0;
        for (int i = startIndex; i < endIndex; i++) {
            GpxPosition position = positions.get(i);
            if (!isCoordinate(position.getLatitude(), 90.0) || !isCoordinate(position.getLongitude(), 180.0))
                continue;
            count++;

            String name = clean(asName(position.getDescription()));
            if (name.isEmpty())
                name = String.format(Locale.ROOT, "WPT%04d", count);
            name = names.add(name);
            Double elevation = position.getElevation();

            buffer.append(quote(name)).append(',')
                    .append(quote(codes.add(name))).append(",,")
                    .append(formatCoordinate(position.getLatitude(), 2, 'N', 'S')).append(',')
                    .append(formatCoordinate(position.getLongitude(), 3, 'E', 'W')).append(',')
                    .append(elevation != null && Double.isFinite(elevation) ?
                            String.format(Locale.ROOT, "%.1fm", elevation) : "")
                    .append(",1,,,,")
                    .append(quote(clean(asDesc(position.getDescription()))))
                    .append(RECORD_DELIMITER);
        }
        buffer.append(TASKS_MARKER).append(RECORD_DELIMITER);
        target.write(buffer.toString().getBytes(UTF_8));
        target.flush();
    }
}
