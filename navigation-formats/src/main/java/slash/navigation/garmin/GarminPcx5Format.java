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

    Translated to Java from GPSBabel pcx.cc (gpsbabel_1_7_0) for RouteConverter, 2026; modified.
    Copyright (C) 2002-2017 Robert Lipe, robertlipe+source@gpsbabel.org
*/

package slash.navigation.garmin;

import slash.common.type.CompactCalendar;
import slash.navigation.base.GpxBackedNavigationFormat;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.CodingErrorAction.REPORT;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_16BE;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.time.ZoneOffset.UTC;
import static java.util.Locale.ROOT;
import static slash.common.io.Transfer.isEmpty;
import static slash.common.io.Transfer.trim;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;
import static slash.navigation.gpsbabel.GpsBabelMath.ddmm2degrees;
import static slash.navigation.gpsbabel.GpsBabelMath.degrees2ddmm;
import static slash.navigation.gpsbabel.GpsBabelMath.monthLookup;
import static slash.navigation.gpsbabel.GpsBabelText.cleanField;
import static slash.navigation.gpsbabel.GpsBabelText.humanToDec;

/**
 * Reads and writes Garmin PCX5 (.wpt) files. A native translation of GPSBabel's pcx format as RouteConverter
 * used it: options "-r -w", i.e. trackpoints are not delivered.
 *
 * @author Christian Pesch
 */

public class GarminPcx5Format extends GpxBackedNavigationFormat {
    private static final Logger log = Logger.getLogger(GarminPcx5Format.class.getName());
    private static final String RECORD_TYPES = "HIMUFRWT";
    private static final String HEADER_RECORD_TYPES = "HIMUF";
    private static final int UNKNOWN_ELEVATION = -9999;
    // what GPSBabel writes for an unknown track elevation
    private static final int UNKNOWN_TRACK_ELEVATION = -99999999;
    // the width of the elevation column "%5.f" of a written W record
    private static final int ELEVATION_WIDTH = 5;
    private static final int NAME_WIDTH = 6;
    // the symbol number GPSBabel 1.5.4 writes for a waypoint without an icon
    static final int WAYPOINT_ICON_NUMBER = 0;
    // Qt's QDate::fromString() reads the two digit year "yy" in the 1900s
    // years below are 20yy, the others 19yy
    private static final int TWO_DIGIT_YEAR_PIVOT = 70;
    // a position without time is written as 01-JAN-70 00:00:00
    private static final long NO_TIME_SECONDS = 0;
    private static final int DESCRIPTION_WIDTH = 40;
    private static final Pattern NUMBER = Pattern.compile("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?");
    private static final Pattern DATE = Pattern.compile("(\\d{1,2})-([A-Za-z]{3})-(\\d{2}|\\d{4})");
    private static final Pattern TIME = Pattern.compile("(\\d{1,2}):(\\d{2})(?::(\\d{2}))?");
    // the trailing proximity and symbol of a W record that is shorter than the written layout
    private static final Pattern PROXIMITY_AND_SYMBOL = Pattern.compile("\\s+[+-]?(\\d+\\.?\\d*|\\.\\d+)[eE][+-]?\\d+(\\s+\\d+)?\\s*$");
    // the date Garmin devices use for "no date"
    private static final LocalDate GARMIN_NO_DATE = LocalDate.of(1989, 12, 31);
    private static final String[] MONTHS = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};
    private static final String WRITE_HEADER = "H  SOFTWARE NAME & VERSION\n" +
            "I  PCX5 2.09\n" +
            "\n" +
            "H  R DATUM                IDX DA            DF            DX      " +
            "      DY            DZ\n" +
            "M  G WGS 84               121 +0.000000e+00 +0.000000e+00 " +
            "+0.000000e+00 +0.000000e+00 +0.000000e+00\n" +
            "\n" +
            "H  COORDINATE SYSTEM\n" +
            "U  LAT LON DM\n";
    private static final String WAYPOINTS_HEADER = "\n" +
            "H  IDNT   LATITUDE    LONGITUDE    DATE      TIME     ALT   " +
            "DESCRIPTION                              PROXIMITY     SYMBOL " +
            ";waypts\n";

    public String getExtension() {
        return ".wpt";
    }

    public String getName() {
        return "Garmin PCX5 (*" + getExtension() + ")";
    }

    public boolean isSupportsMultipleRoutes() {
        return false;
    }

    protected boolean isValidRoute(GpxRoute route) {
        // clashes with some TomTom POI .ov2 files
        List<GpxPosition> positions = route.getPositions();
        if (positions.isEmpty())
            return false;
        int count = 0;
        for (GpxPosition position : positions) {
            if ((isEmpty(position.getLongitude()) && (position.getElevation() != null) && (position.getElevation() > 100000.0)) ||
                    (isEmpty(position.getLongitude()) && isEmpty(position.getLatitude())))
                count++;
        }
        return count != positions.size();
    }

    // reading

    private static String decode(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF)
            return new String(bytes, 3, bytes.length - 3, UTF_8);
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE)
            return new String(bytes, 2, bytes.length - 2, UTF_16LE);
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF)
            return new String(bytes, 2, bytes.length - 2, UTF_16BE);
        // GPSBabel 1.5.4 passes bytes through and its GPX is read as UTF-8, so the letters of a Latin-1 file become
        // U+FFFD - maintainer 2026-11-19: prefer correct behaviour over GPSBabel 1.5.4 bugs
        try {
            return UTF_8.newDecoder().onMalformedInput(REPORT).onUnmappableCharacter(REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, ISO_8859_1);
        }
    }

    protected List<GpxRoute> readRoutes(InputStream source) throws IOException {
        return parse(decode(source.readAllBytes()));
    }

    private static double parseNumber(String string) {
        return NUMBER.matcher(string).matches() ? Double.parseDouble(string) : Double.NaN;
    }

    private static String firstTokenAt(String line, int index) {
        if (index >= line.length())
            return "";
        String rest = line.substring(index).strip();
        int end = 0;
        while (end < rest.length() && !Character.isWhitespace(rest.charAt(end)))
            end++;
        return rest.substring(0, end);
    }

    /**
     * The UTC time of a "dd-MMM-yy" date and a "hh:mm:ss" time or null if one of them is invalid, if it is
     * the placeholder that is written for a position without time or if the date is 31-DEC-89, which Garmin
     * devices use for "no date" (D23, audit 2026-11-27). A one digit day, a four digit year and a time without
     * seconds are read as well.
     *
     * GPSBabel 1.5.4 (Qt) matches the month name case sensitively, so it never reads the upper-case names it
     * writes, and takes every year for 19yy - maintainer 2026-11-19: prefer correct behaviour over GPSBabel 1.5.4 bugs
     */
    static CompactCalendar parseTime(String date, String time) {
        Matcher dateMatcher = DATE.matcher(date);
        Matcher timeMatcher = TIME.matcher(time);
        if (!dateMatcher.matches() || !timeMatcher.matches())
            return null;
        int month = monthLookup(dateMatcher.group(2));
        if (month == -1)
            return null;
        try {
            String yearText = dateMatcher.group(3);
            int year = Integer.parseInt(yearText);
            if (yearText.length() == 2)
                year += year < TWO_DIGIT_YEAR_PIVOT ? 2000 : 1900;
            String secondText = timeMatcher.group(3);
            LocalDateTime dateTime = LocalDateTime.of(year, month + 1, Integer.parseInt(dateMatcher.group(1)),
                    Integer.parseInt(timeMatcher.group(1)), Integer.parseInt(timeMatcher.group(2)),
                    secondText != null ? Integer.parseInt(secondText) : 0);
            if (dateTime.toLocalDate().equals(GARMIN_NO_DATE))
                return null;
            long seconds = dateTime.toEpochSecond(UTC);
            return seconds == NO_TIME_SECONDS ? null : CompactCalendar.fromMillis(seconds * 1000);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /**
     * Longitude and latitude of the two coordinate tokens or null if they cannot be parsed or are out of range:
     * an invalid coordinate skips its point (D23, audit 2026-11-27).
     */
    private static double[] parseCoordinates(String latitude, String longitude, boolean asDegrees) {
        double lat, lon;
        if (asDegrees) {
            // pcx.cc starts from 0 and turns unparseable text into a position at 0/0; starting from NaN rejects
            // it instead (maintainer preference 2026-11-19: correct behaviour over GPSBabel 1.5.4 bugs)
            lat = Double.NaN;
            lon = Double.NaN;
            for (int which = 1; which <= 2; which++) {
                double[] result = humanToDec(which == 1 ? latitude : longitude, which);
                if (!Double.isNaN(result[0]))
                    lat = result[0];
                if (!Double.isNaN(result[1]))
                    lon = result[1];
            }
            if (Double.isNaN(lat) || Double.isNaN(lon))
                return null;
        } else {
            if (latitude.length() < 2 || longitude.length() < 2)
                return null;
            char latitudeHemisphere = latitude.charAt(0), longitudeHemisphere = longitude.charAt(0);
            if ((latitudeHemisphere != 'N' && latitudeHemisphere != 'S') || (longitudeHemisphere != 'E' && longitudeHemisphere != 'W'))
                return null;
            lat = parseNumber(latitude.substring(1));
            lon = parseNumber(longitude.substring(1));
            if (Double.isNaN(lat) || Double.isNaN(lon))
                return null;
            // the minutes of DDMM.mmmmm: 60.00000 is what rounding makes of 59.999997 without a carry
            if (Math.abs(lat) % 100.0 > 60.0 || Math.abs(lon) % 100.0 > 60.0)
                return null;
            if (latitudeHemisphere == 'S')
                lat = -lat;
            if (longitudeHemisphere == 'W')
                lon = -lon;
            lat = ddmm2degrees(lat);
            lon = ddmm2degrees(lon);
        }
        if (Math.abs(lat) > 90.0 || Math.abs(lon) > 180.0)
            return null;
        return new double[]{lon, lat};
    }

    // the suffix that makes a short name unique
    private static final Pattern UNIQUE_SUFFIX = Pattern.compile("(.+)\\.\\d+");

    /**
     * A short name that was made unique from the description, such as "Wayp.1" for "Waypoint 2", adds nothing
     * to the description, just as a short name that the description starts with.
     */
    static String withoutUniqueShortName(String name, String description) {
        if (name == null || description == null)
            return name;
        Matcher matcher = UNIQUE_SUFFIX.matcher(name);
        return matcher.matches() && description.startsWith(matcher.group(1)) ? null : name;
    }

    private GpxPosition createPosition(double[] coordinates, Double elevation, CompactCalendar time, String name, String desc) {
        String cleanDescription = stripIllegalXmlCharacters(trim(desc));
        String cleanName = withoutUniqueShortName(stripIllegalXmlCharacters(trim(name)), cleanDescription);
        String description = asDescription(cleanName, cleanDescription);
        return new GpxPosition(coordinates[0], coordinates[1], elevation, null, time, description);
    }

    private static final int MAXIMUM_LOGGED_LINE_LENGTH = 80;

    // a binary file that starts with M, such as a MapSource file, would otherwise log megabytes
    static String abbreviateForLog(String line) {
        boolean cut = line.length() > MAXIMUM_LOGGED_LINE_LENGTH;
        StringBuilder result = new StringBuilder(cut ? line.substring(0, MAXIMUM_LOGGED_LINE_LENGTH) : line);
        for (int i = 0; i < result.length(); i++) {
            if (Character.isISOControl(result.charAt(i)))
                result.setCharAt(i, '?');
        }
        if (cut)
            result.append("...");
        return result.toString();
    }

    /**
     * The elevation of an elevation token or null if it is no number or one of the values written for an
     * unknown elevation (D23, audit 2026-11-27); GPSBabel 1.5.4 reads no number as unknown as well.
     */
    private static Double parseElevation(String token, boolean truncate) {
        double number = parseNumber(token);
        if (Double.isNaN(number))
            return null;
        // the source stores the elevation of a W record in a long
        if (truncate)
            number = (double) (long) number;
        if (number == UNKNOWN_ELEVATION || number == UNKNOWN_TRACK_ELEVATION)
            return null;
        return number;
    }

    /**
     * The index behind the time token of a W record or -1 if the tokens cannot be found in the line.
     */
    private static int endOfTimeToken(String line, String[] tokens) {
        int from = 1;
        for (int i = 1; i <= 5; i++) {
            if (tokens[i].isEmpty())
                continue;
            int index = line.indexOf(tokens[i], from);
            if (index == -1)
                return -1;
            from = index + tokens[i].length();
        }
        return from;
    }

    private static int skipWhitespace(String line, int index) {
        while (index < line.length() && Character.isWhitespace(line.charAt(index)))
            index++;
        return index;
    }

    private static int skipToken(String line, int index) {
        while (index < line.length() && !Character.isWhitespace(line.charAt(index)))
            index++;
        return index;
    }

    /**
     * The description of a W record that starts at the given index: the description column of the written layout
     * or, for a shorter line, the rest without a trailing proximity and symbol.
     */
    private static String descriptionFrom(String line, int index) {
        if (index >= line.length())
            return "";
        String rest = line.substring(index);
        if (rest.length() > DESCRIPTION_WIDTH)
            return rest.substring(0, DESCRIPTION_WIDTH);
        return PROXIMITY_AND_SYMBOL.matcher(rest).replaceFirst("");
    }

    /**
     * pcx.cc data_read(), reading what GPSBabel 1.5.4 read: lines with an unknown record type are ignored and a
     * W or T record that cannot be read is skipped (D19, audit 2026-11-27). A file without any position is declined,
     * and so is a file with lines of an unknown record type but without any header record.
     */
    List<GpxRoute> parse(String text) {
        List<GpxPosition> waypoints = new ArrayList<>();
        List<GpxRoute> routes = new ArrayList<>();
        List<GpxRoute> tracks = new ArrayList<>();
        String trackName = null;
        List<GpxPosition> trackPositions = null;
        int points = 0;
        String routeName = null;
        List<GpxPosition> routePositions = null;
        boolean asDegrees = false, gpsu = false, header = false, unknownRecords = false;
        int commentColumn = -1, latitudeColumn = 0, longitudeColumn = 0;

        for (String raw : text.split("\r\n|\n|\r")) {
            String line = raw.strip();
            if (line.isEmpty())
                continue;
            char type = line.charAt(0);
            if (RECORD_TYPES.indexOf(type) == -1) {
                // pcx.cc ignores the lines of record types it does not know
                unknownRecords = true;
                continue;
            }
            if (HEADER_RECORD_TYPES.indexOf(type) != -1)
                header = true;

            switch (type) {
                case 'W': {
                    String[] tokens = line.split("\\s+");
                    if (tokens.length < 6)
                        break;
                    String latitude = latitudeColumn > 0 ? firstTokenAt(line, latitudeColumn) : tokens[2];
                    String longitude = longitudeColumn > 0 ? firstTokenAt(line, longitudeColumn) : tokens[3];
                    double[] coordinates = parseCoordinates(latitude, longitude, asDegrees || gpsu);
                    if (coordinates == null && latitudeColumn <= 0 && longitudeColumn <= 0 && line.length() > 10 && line.charAt(9) == ' ') {
                        // the name column of the written layout is six characters wide and may contain whitespace
                        String[] rest = line.substring(10).strip().split("\\s+");
                        if (rest.length >= 4) {
                            tokens = new String[rest.length + 2];
                            tokens[0] = "W";
                            tokens[1] = line.substring(3, 9).strip();
                            System.arraycopy(rest, 0, tokens, 2, rest.length);
                            coordinates = parseCoordinates(tokens[2], tokens[3], asDegrees || gpsu);
                        }
                    }
                    if (coordinates == null)
                        break;

                    Double elevation = null;
                    String desc;
                    int timeEnd = commentColumn > 0 ? -1 : endOfTimeToken(line, tokens);
                    if (timeEnd == -1) {
                        // the columns of an F record
                        desc = commentColumn > 0 && commentColumn < line.length() ?
                                line.substring(commentColumn, Math.min(line.length(), commentColumn + DESCRIPTION_WIDTH)) : "";
                        if (tokens.length >= 7)
                            elevation = parseElevation(tokens[6], true);
                    } else {
                        // the elevation is right aligned in the column behind the time, the description follows it;
                        // pcx.cc reads the description from column 60, which a latitude below 10 degrees written
                        // with "%08.5f" misses, and the elevation as the next token, which may be the description
                        int descriptionStart = timeEnd + 1 + ELEVATION_WIDTH + 1;
                        int tokenStart = skipWhitespace(line, timeEnd);
                        if (tokenStart < line.length() && tokenStart <= timeEnd + ELEVATION_WIDTH) {
                            int tokenEnd = skipToken(line, tokenStart);
                            // text in the elevation column is no elevation
                            elevation = parseElevation(line.substring(tokenStart, tokenEnd), true);
                            descriptionStart = Math.max(tokenEnd + 1, Math.min(skipWhitespace(line, tokenEnd), descriptionStart));
                        } else
                            descriptionStart = Math.min(tokenStart, descriptionStart);
                        desc = descriptionFrom(line, descriptionStart);
                    }
                    CompactCalendar time = parseTime(tokens[4], tokens[5]);
                    waypoints.add(createPosition(coordinates, elevation, time, tokens[1], desc));
                    if (routePositions != null)
                        routePositions.add(createPosition(coordinates, elevation, time, tokens[1], desc));
                    points++;
                    break;
                }
                case 'R':
                    if (routePositions != null && !routePositions.isEmpty())
                        routes.add(createRoute(Route, routeName, routePositions));
                    routeName = stripIllegalXmlCharacters(trim(line.substring(1)));
                    routePositions = new ArrayList<>();
                    break;
                case 'T':
                    // GPSBabel delivers the tracks to RouteConverter as well, whatever its -r -w options say
                    String[] tokens = line.split("\\s+");
                    if (tokens.length < 6)
                        break;
                    double[] coordinates = parseCoordinates(tokens[1], tokens[2], asDegrees);
                    if (coordinates == null)
                        break;
                    // a trackpoint before a track header starts the track "Default"
                    if (trackPositions == null) {
                        trackName = "Default";
                        trackPositions = new ArrayList<>();
                    }
                    trackPositions.add(new GpxPosition(coordinates[0], coordinates[1], parseElevation(tokens[5], false),
                            null, parseTime(tokens[3], tokens[4]), null));
                    points++;
                    break;
                case 'U':
                    asDegrees = line.startsWith("LAT LON DEG", 3);
                    if (line.contains("UTM"))
                        return null;
                    break;
                case 'I':
                    gpsu = line.contains("GPSU");
                    break;
                case 'F': {
                    String lower = line.toLowerCase(ROOT);
                    commentColumn = lower.indexOf("comment");
                    latitudeColumn = lower.indexOf("latitude");
                    longitudeColumn = lower.indexOf("longitude");
                    break;
                }
                case 'M':
                    if (!line.toUpperCase(ROOT).contains("WGS 84"))
                        log.info("Ignoring datum line '" + abbreviateForLog(line) + "', assuming WGS 84");
                    break;
                default:
                    // 'H': "H  LATITUDE ..." or "H  TN name" start a track
                    if (points > 0) {
                        if (trackPositions != null && !trackPositions.isEmpty())
                            tracks.add(createRoute(Track, trackName, trackPositions));
                        trackPositions = null;
                        points = 0;
                    }
                    if (trackPositions == null) {
                        if (line.startsWith("LA", 3)) {
                            trackName = "track";
                            trackPositions = new ArrayList<>();
                        } else if (line.startsWith("TN", 3)) {
                            trackName = stripIllegalXmlCharacters(trim(line.length() > 6 ? line.substring(6) : ""));
                            trackPositions = new ArrayList<>();
                        }
                    }
                    break;
            }
        }

        if (trackPositions != null && !trackPositions.isEmpty())
            tracks.add(createRoute(Track, trackName, trackPositions));
        if (waypoints.isEmpty() && tracks.isEmpty())
            return null;
        // without a header record, lines of unknown record types make it unlikely that this is a PCX5 file
        if (unknownRecords && !header)
            return null;
        if (routePositions != null && !routePositions.isEmpty())
            routes.add(createRoute(Route, routeName, routePositions));
        if (!waypoints.isEmpty())
            routes.add(0, createRoute(Waypoints, null, waypoints));
        routes.addAll(tracks);
        return routes;
    }

    // writing

    /**
     * C's printf("%[0][width].[decimals]f"): the exact binary value is rounded half to even, which is
     * what Java's Formatter does not do.
     */
    static String formatFixed(double value, int width, int decimals, boolean zeroPad) {
        BigDecimal rounded = new BigDecimal(value).setScale(decimals, RoundingMode.HALF_EVEN);
        boolean negative = value < 0.0 || (value == 0.0 && 1.0 / value < 0.0);
        String digits = rounded.abs().toPlainString();
        String sign = negative ? "-" : "";
        StringBuilder result = new StringBuilder();
        int padding = width - sign.length() - digits.length();
        if (zeroPad) {
            result.append(sign);
            for (int i = 0; i < padding; i++)
                result.append('0');
        } else {
            for (int i = 0; i < padding; i++)
                result.append(' ');
            result.append(sign);
        }
        return result.append(digits).toString();
    }

    /**
     * The absolute value of a DDMM.mmmmm coordinate. Minutes that round to 60 carry over to the next degree.
     */
    private static String formatMinutes(double ddmm, int width) {
        double rounded = new BigDecimal(Math.abs(ddmm)).setScale(5, RoundingMode.HALF_EVEN).doubleValue();
        return formatFixed(rounded % 100.0 >= 60.0 ? rounded + 40.0 : rounded, width, 5, true);
    }

    /**
     * C's printf("%e") for 0.0, the proximity that is always written.
     */
    static String formatProximity() {
        return "0.000000e+00";
    }

    private static String cutAndPad(String string, int length) {
        String cut = string == null ? "" : string.substring(0, Math.min(string.length(), length));
        StringBuilder result = new StringBuilder(cut);
        while (result.length() < length)
            result.append(' ');
        return result.toString();
    }

    static String formatTime(CompactCalendar time) {
        // UTC on a 24 hour clock, 01-JAN-70 00:00:00 for a position without time. GPSBabel 1.5.4 writes the local
        // time on a 12 hour clock without am/pm and the current time for a position without time -
        // maintainer 2026-11-19: prefer correct behaviour over GPSBabel 1.5.4 bugs
        long millis = time == null ? NO_TIME_SECONDS * 1000 : time.getTimeInMillis();
        LocalDateTime dateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), UTC);
        return String.format(ROOT, "%02d-%s-%02d %02d:%02d:%02d", dateTime.getDayOfMonth(), MONTHS[dateTime.getMonthValue() - 1],
                Math.floorMod(dateTime.getYear(), 100), dateTime.getHour(), dateTime.getMinute(), dateTime.getSecond());
    }

    /**
     * pcx.cc gpsutil_disp(): "W  %-6.6s %c%08.5f %c%011.5f %s %5.f %-40.40s %5e  %d\n" except for the latitude,
     * which is written with "%010.5f": a latitude below 10 degrees written with "%08.5f" moves the description
     * out of its column (D18, audit 2026-11-27)
     */
    static String formatWaypointLine(String shortName, double longitude, double latitude, CompactCalendar time,
                                     Double elevation, String description, int symbol) {
        double lon = degrees2ddmm(longitude);
        double lat = degrees2ddmm(latitude);
        return "W  " + cutAndPad(shortName, NAME_WIDTH) + " " +
                (lat < 0.0 ? 'S' : 'N') + formatMinutes(lat, 10) + " " +
                (lon < 0.0 ? 'W' : 'E') + formatMinutes(lon, 11) + " " +
                formatTime(time) + " " +
                formatFixed(elevation == null ? UNKNOWN_ELEVATION : elevation, 5, 0, false) + " " +
                cutAndPad(description, 40) + " " + formatProximity() + "  " + symbol + "\n";
    }

    /**
     * Makes the six character names of the W records unique, as mkshort() does: a name that is already taken
     * ends in ".1", ".2", ... within its six characters (D21, audit 2026-11-27). GPSBabel 1.5.4 cuts the names
     * only, so different positions end up with the same name. Names are compared ignoring the case of ASCII letters.
     */
    static class ShortNames {
        private final Set<String> taken = new HashSet<>();
        private final Map<String, Integer> nextSuffix = new HashMap<>();

        private static String key(String name) {
            StringBuilder result = new StringBuilder(name.length());
            for (int i = 0; i < name.length(); i++) {
                char c = name.charAt(i);
                result.append(c >= 'a' && c <= 'z' ? (char) (c - 'a' + 'A') : c);
            }
            return result.toString();
        }

        private static String withSuffix(String name, int number) {
            String suffix = "." + number;
            if (name.length() + suffix.length() <= NAME_WIDTH)
                return name + suffix;
            return name.substring(0, Math.max(0, NAME_WIDTH - suffix.length())).stripTrailing() + suffix;
        }

        String mkshort(String name) {
            String cut = name.substring(0, Math.min(name.length(), NAME_WIDTH)).stripTrailing();
            // a position without name keeps its empty name
            if (cut.isEmpty())
                return cut;
            String key = key(cut);
            if (taken.add(key))
                return cut;
            int number = nextSuffix.getOrDefault(key, 1);
            while (true) {
                String candidate = withSuffix(cut, number++);
                if (taken.add(key(candidate))) {
                    nextSuffix.put(key, number);
                    return candidate;
                }
            }
        }
    }

    public void write(GpxRoute route, OutputStream target, int startIndex, int endIndex) throws IOException {
        StringBuilder buffer = new StringBuilder(WRITE_HEADER);
        // GPSBabel 1.5.4 writes the positions of every kind of route as waypoints
        buffer.append(WAYPOINTS_HEADER);

        ShortNames shortNames = new ShortNames();
        List<GpxPosition> positions = route.getPositions();
        for (int i = startIndex; i < endIndex; i++) {
            GpxPosition position = positions.get(i);
            if (position.getLongitude() == null || position.getLatitude() == null)
                continue;
            // a line break would split the fixed column record in two
            String name = cleanField(asName(position.getDescription()), "");
            String rawDesc = asDesc(position.getDescription());
            // GPSBabel's GPX reader uses the name as the description if there is none
            String desc = rawDesc == null ? name : cleanField(rawDesc, "");
            buffer.append(formatWaypointLine(shortNames.mkshort(name), position.getLongitude(), position.getLatitude(), position.getTime(),
                    position.getElevation(), desc, WAYPOINT_ICON_NUMBER));
        }
        target.write(buffer.toString().getBytes(ISO_8859_1));
    }
}
