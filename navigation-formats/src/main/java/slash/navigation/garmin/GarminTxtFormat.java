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


    Translated to Java from GPSBabel garmin_txt.cc, garmin_txt.h, parse.cc (master 3b7c614), garmin_tables.cc
    (master 9c1e336) for RouteConverter, 2027; modified.
    Copyright (C) 2006 Olaf Klein, o.b.klein@gpsbabel.org
    Copyright (C) 2004-2022 Robert Lipe, robertlipe+source@gpsbabel.org
    Copyright (C) 2007 Olaf Klein, o.b.klein@gpsbabel.org
*/

package slash.navigation.garmin;

import slash.common.type.CompactCalendar;
import slash.navigation.base.GpxBackedNavigationFormat;
import slash.navigation.base.MultipleRoutesFormat;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.base.UnreadableFileException;
import slash.navigation.common.Bearing;
import slash.navigation.common.BritishNationalGrid;
import slash.navigation.common.Datums;
import slash.navigation.common.SwissGrid;
import slash.navigation.common.UniversalTransverseMercator;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.util.Collections.singletonList;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;
import static slash.navigation.gpsbabel.GpsBabelText.cleanField;
import static slash.navigation.gpsbabel.GpsBabelText.decodeCp1252;
import static slash.navigation.gpsbabel.GpsBabelText.decodeUtf8OrCp1252;
import static slash.navigation.gpsbabel.GpsBabelText.encodeCp1252;
import static slash.navigation.gpsbabel.GpsBabelText.stripBom;

/**
 * Reads and writes the tab delimited text files of Garmin's MapSource and BaseCamp (.txt) with waypoints,
 * routes and tracks. A file starts with the grid and the datum of its positions; a <code>Header</code> line
 * names the columns of the lines that follow it.
 * <p>
 * Read are positions in latitude and longitude, the British National Grid, the Swiss grid and UTM, with
 * any datum GPSBabel knows. Dates and numbers are accepted as Windows writes them for the user, see
 * {@link GarminTxtDates} and {@link GarminTxtNumbers}. Files that are not UTF-8 are read as Windows-1252.
 * Written are latitude and longitude with five decimals of a minute, WGS 84, metric units and local times
 * as <code>dd/MM/yyyy HH:mm:ss</code>, as Windows-1252. Symbols, categories, addresses, depth, temperature,
 * proximity and links are neither read nor written. Recorded speed and heading are replaced on writing by
 * values computed from the positions.
 *
 * @author Christian Pesch
 */

public class GarminTxtFormat extends GpxBackedNavigationFormat implements MultipleRoutesFormat<GpxRoute> {
    private static final Logger log = Logger.getLogger(GarminTxtFormat.class.getName());

    // the Grid, Datum and Header lines of a file have to start within this many bytes
    private static final int DETECTION_LENGTH = 64 * 1024;
    private static final Pattern LINE_BREAK = Pattern.compile("\r\n|\r|\n");
    private static final String CRLF = "\r\n";
    // units of 0.00001 minutes in one degree
    private static final long UNITS_PER_DEGREE = 6000000L;

    private static final String NAME = "Name";
    private static final String DESCRIPTION = "Description";
    private static final String POSITION = "Position";
    private static final String ALTITUDE = "Altitude";
    private static final String DATE_MODIFIED = "Date Modified";
    private static final String WAYPOINT_NAME = "Waypoint Name";
    private static final String TIME = "Time";
    private static final String START_TIME = "Start Time";
    private static final String LEG_SPEED = "Leg Speed";
    private static final String LEG_COURSE = "Leg Course";

    private static final String WAYPOINT = "Waypoint";
    private static final String ROUTE = "Route";
    private static final String ROUTE_WAYPOINT = "Route Waypoint";
    private static final String TRACK = "Track";
    private static final String TRACKPOINT = "Trackpoint";

    // GarminTxtFormat::headers
    private static final Map<String, List<String>> HEADERS = Map.of(
            WAYPOINT, List.of(NAME, DESCRIPTION, "Type", POSITION, ALTITUDE, "Depth", "Proximity", "Temperature",
                    "Display Mode", "Color", "Symbol", "Facility", "City", "State", "Country", DATE_MODIFIED,
                    "Link", "Categories"),
            ROUTE_WAYPOINT, List.of(WAYPOINT_NAME, "Distance", "Leg Length", "Course"),
            TRACKPOINT, List.of(POSITION, TIME, ALTITUDE, "Depth", "Temperature", "Leg Length", "Leg Time",
                    LEG_SPEED, LEG_COURSE),
            ROUTE, List.of(NAME, "Length", "Course", "Waypoints", "Link"),
            TRACK, List.of(NAME, START_TIME, "Elapsed Time", "Length", "Average Speed", "Link"));

    // gt_mps_datum_names, the names of MapSource that Datums does not know already
    private static final Map<String, String> MPS_DATUM_NAMES = Map.of(
            "geodetic datum '49", "Geodetic Datum 49",
            "ord srvy grt britn", "OSGB36");

    private static final String NUMBER = "(\\d+(?:[.,]\\d*)?)";
    private static final Pattern DDD = Pattern.compile("([NS])\\s*" + NUMBER + "°?\\s+([EW])\\s*" + NUMBER + "°?");
    private static final Pattern DMM = Pattern.compile(
            "([NS])\\s*(\\d{1,3})[°\\s]\\s*" + NUMBER + "'?\\s+([EW])\\s*(\\d{1,3})[°\\s]\\s*" + NUMBER + "'?");
    private static final Pattern DMS = Pattern.compile(
            "([NS])\\s*(\\d{1,3})[°\\s]\\s*(\\d{1,2})['\\s]\\s*" + NUMBER + "\"?\\s+" +
                    "([EW])\\s*(\\d{1,3})[°\\s]\\s*(\\d{1,2})['\\s]\\s*" + NUMBER + "\"?");
    private static final Pattern BNG = Pattern.compile("([A-Za-z]{2})\\s+" + NUMBER + "\\s+" + NUMBER);
    private static final Pattern UTM = Pattern.compile("(\\d{1,2})\\s*([A-Za-z])\\s+" + NUMBER + "\\s+" + NUMBER);
    private static final Pattern SWISS = Pattern.compile(NUMBER + "\\s+" + NUMBER);

    private static final DateTimeFormatter WRITE_DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss", Locale.ROOT);

    private enum Grid {
        DDD_DEGREES, DMM_MINUTES, DMS_SECONDS, BRITISH_NATIONAL_GRID, UNIVERSAL_TRANSVERSE_MERCATOR, SWISS_GRID
    }

    // the zone of local times and the current year for years of two digits
    private final Clock clock;

    public GarminTxtFormat() {
        this(Clock.systemDefaultZone());
    }

    GarminTxtFormat(Clock clock) {
        this.clock = clock;
    }

    public String getExtension() {
        return ".txt";
    }

    public String getName() {
        return "Garmin MapSource/BaseCamp Text (*" + getExtension() + ")";
    }

    public boolean isSupportsMultipleRoutes() {
        return true;
    }

    // read

    private static boolean startsWithRecord(String line, String type) {
        return line.regionMatches(true, 0, type + "\t", 0, type.length() + 1);
    }

    private static boolean isSignature(byte[] start) {
        String[] lines = LINE_BREAK.split(new String(stripBom(start), ISO_8859_1));
        boolean grid = false, datum = false;
        for (String each : lines) {
            String line = each.stripLeading();
            if (line.isEmpty())
                continue;
            if (!grid) {
                if (!startsWithRecord(line, "Grid"))
                    return false;
                grid = true;
            } else if (startsWithRecord(line, "Datum"))
                datum = true;
            else if (datum && startsWithRecord(line, "Header"))
                return true;
        }
        return false;
    }

    // a line of one of the five record types with its values by the names of the columns
    private record Record(String type, int line, Map<String, String> values) {
        String get(String column) {
            String result = values.get(column);
            return result != null ? result : "";
        }
    }

    private record Content(String grid, String datum, List<Record> records) {
    }

    private static String canonicalType(String type) {
        for (String each : HEADERS.keySet())
            if (each.equalsIgnoreCase(type))
                return each;
        return null;
    }

    private static String canonicalColumn(String type, String name) {
        for (String each : HEADERS.get(type))
            if (each.equalsIgnoreCase(name.trim()))
                return each;
        return null;
    }

    private static Content split(String text) {
        String grid = null, datum = null;
        String[] header = null;
        Map<String, List<String>> columns = new HashMap<>();
        List<Record> records = new ArrayList<>();
        int number = 0;
        for (String line : LINE_BREAK.split(text)) {
            number++;
            String trimmed = line.strip();
            if (trimmed.isEmpty())
                continue;
            String[] fields = trimmed.split("\t", -1);
            String first = fields[0].trim();
            if (first.equalsIgnoreCase("Header"))
                header = Arrays.copyOfRange(fields, 1, fields.length);
            else if (first.equalsIgnoreCase("Grid")) {
                if (grid == null && fields.length > 1)
                    grid = fields[1].trim();
            } else if (first.equalsIgnoreCase("Datum")) {
                if (datum == null && fields.length > 1)
                    datum = fields[1].trim();
            } else if (!first.equalsIgnoreCase("Map")) {
                String type = canonicalType(first);
                if (type == null) {
                    log.warning("Ignoring unknown record " + first + " in line " + number);
                    continue;
                }
                if (header != null) {
                    // the header applies to the type of the record that follows it
                    List<String> names = new ArrayList<>();
                    for (String name : header)
                        names.add(canonicalColumn(type, name));
                    columns.put(type, names);
                    header = null;
                }
                List<String> names = columns.getOrDefault(type, HEADERS.get(type));
                Map<String, String> values = new HashMap<>();
                for (int i = 1; i < fields.length && i - 1 < names.size(); i++)
                    if (names.get(i - 1) != null)
                        values.put(names.get(i - 1), fields[i].trim());
                records.add(new Record(type, number, values));
            }
        }
        return new Content(grid, datum, records);
    }

    private static Grid parseGrid(String name) throws UnreadableFileException {
        if (name != null) {
            String normalized = name.replace(',', '.');
            if (normalized.contains("dd.ddddd"))
                return Grid.DDD_DEGREES;
            if (normalized.contains("mm.mmm"))
                return Grid.DMM_MINUTES;
            if (normalized.contains("mm'ss.s"))
                return Grid.DMS_SECONDS;
            switch (name.toLowerCase(Locale.ROOT)) {
                case "ddd":
                    return Grid.DDD_DEGREES;
                case "dmm":
                    return Grid.DMM_MINUTES;
                case "dms":
                    return Grid.DMS_SECONDS;
                case "british national grid", "bng":
                    return Grid.BRITISH_NATIONAL_GRID;
                case "utm":
                    return Grid.UNIVERSAL_TRANSVERSE_MERCATOR;
                case "swiss grid", "swiss":
                    return Grid.SWISS_GRID;
                default:
                    break;
            }
        }
        throw new UnreadableFileException("Garmin text file has an unsupported grid: " + name);
    }

    private static int parseDatum(String name) throws UnreadableFileException {
        if (name != null) {
            int result = Datums.lookupIndex(MPS_DATUM_NAMES.getOrDefault(name.toLowerCase(Locale.ROOT), name));
            if (result == -1)
                result = Datums.lookupIndex(name + " mean");
            if (result != -1)
                return result;
        }
        throw new UnreadableFileException("Garmin text file has an unsupported datum: " + name);
    }

    private static double sign(String hemisphere, double value) {
        return hemisphere.equals("S") || hemisphere.equals("W") ? -value : value;
    }

    private static double number(String value) {
        // coordinates never group thousands
        return Double.parseDouble(value.replace(',', '.'));
    }

    // returns null if the minutes or seconds are out of range
    private static Double degrees(double degrees, double minutes, double seconds) {
        return minutes < 60.0 && seconds < 60.0 ? degrees + minutes / 60.0 + seconds / 3600.0 : null;
    }

    private static double[] toDatum(Double latitude, Double longitude, int datum) {
        if (latitude == null || longitude == null || Math.abs(latitude) > 90.0 || Math.abs(longitude) > 180.0)
            return null;
        double[] result = Datums.toWgs84(latitude, longitude, 0.0, datum);
        return new double[]{result[0], result[1]};
    }

    // returns {latitude, longitude} as WGS 84 or null if the value is not a position of the grid
    private static double[] parseCoordinates(String value, Grid grid, int datum) {
        switch (grid) {
            case DDD_DEGREES -> {
                Matcher matcher = DDD.matcher(value);
                if (!matcher.matches())
                    return null;
                return toDatum(sign(matcher.group(1), number(matcher.group(2))),
                        sign(matcher.group(3), number(matcher.group(4))), datum);
            }
            case DMM_MINUTES -> {
                Matcher matcher = DMM.matcher(value);
                if (!matcher.matches())
                    return null;
                Double latitude = degrees(number(matcher.group(2)), number(matcher.group(3)), 0.0);
                Double longitude = degrees(number(matcher.group(5)), number(matcher.group(6)), 0.0);
                if (latitude == null || longitude == null)
                    return null;
                return toDatum(sign(matcher.group(1), latitude), sign(matcher.group(4), longitude), datum);
            }
            case DMS_SECONDS -> {
                Matcher matcher = DMS.matcher(value);
                if (!matcher.matches())
                    return null;
                Double latitude = degrees(number(matcher.group(2)), number(matcher.group(3)), number(matcher.group(4)));
                Double longitude = degrees(number(matcher.group(6)), number(matcher.group(7)), number(matcher.group(8)));
                if (latitude == null || longitude == null)
                    return null;
                return toDatum(sign(matcher.group(1), latitude), sign(matcher.group(5), longitude), datum);
            }
            case BRITISH_NATIONAL_GRID -> {
                Matcher matcher = BNG.matcher(value);
                return matcher.matches() ? BritishNationalGrid.toWgs84(matcher.group(1),
                        number(matcher.group(2)), number(matcher.group(3))) : null;
            }
            case UNIVERSAL_TRANSVERSE_MERCATOR -> {
                Matcher matcher = UTM.matcher(value);
                if (!matcher.matches())
                    return null;
                double[] ellipsoid = Datums.ellipsoid(datum);
                double[] result = UniversalTransverseMercator.toLatitudeLongitude(Integer.parseInt(matcher.group(1)),
                        Character.toUpperCase(matcher.group(2).charAt(0)), number(matcher.group(3)),
                        number(matcher.group(4)), ellipsoid[0], ellipsoid[1]);
                return result != null ? toDatum(result[0], result[1], datum) : null;
            }
            case SWISS_GRID -> {
                Matcher matcher = SWISS.matcher(value);
                return matcher.matches() ? SwissGrid.toWgs84(number(matcher.group(1)), number(matcher.group(2))) : null;
            }
            default -> throw new IllegalStateException("Unknown grid " + grid);
        }
    }

    private String text(String value) {
        String result = stripIllegalXmlCharacters(value).trim();
        return result.isEmpty() ? null : result;
    }

    // what is needed to interpret the values of a file
    private record Context(Grid grid, int datum, GarminTxtNumbers numbers, GarminTxtDates dates) {
    }

    private GarminTxtNumbers detectNumbers(Content content, Grid grid) {
        List<String> positions = new ArrayList<>();
        List<String> values = new ArrayList<>();
        boolean latitudeLongitude = grid == Grid.DDD_DEGREES || grid == Grid.DMM_MINUTES || grid == Grid.DMS_SECONDS;
        for (Record record : content.records()) {
            if (latitudeLongitude)
                positions.add(record.get(POSITION));
            values.add(record.get(ALTITUDE));
            values.add(record.get(LEG_SPEED));
            values.add(record.get("Leg Length"));
            values.add(record.get("Length"));
            values.add(record.get("Distance"));
        }
        return new GarminTxtNumbers(positions, values);
    }

    private GarminTxtDates detectDates(Content content) {
        List<String> dates = new ArrayList<>();
        for (Record record : content.records()) {
            dates.add(record.get(DATE_MODIFIED));
            dates.add(record.get(TIME));
            dates.add(record.get(START_TIME));
        }
        return new GarminTxtDates(dates, clock);
    }

    // returns null for a record without a valid position
    private GpxPosition parsePosition(Record record, Context context, String timeColumn, String description) {
        double[] coordinates = parseCoordinates(record.get(POSITION), context.grid(), context.datum());
        if (coordinates == null) {
            log.warning("Skipping line " + record.line() + " without a valid position: " + record.get(POSITION));
            return null;
        }
        GarminTxtNumbers numbers = context.numbers();
        return new GpxPosition(coordinates[1], coordinates[0], numbers.parseDistance(record.get(ALTITUDE)),
                numbers.parseSpeed(record.get(LEG_SPEED)), context.dates().parse(record.get(timeColumn)), description);
    }

    // a route or track while it is read
    private static class Segment {
        private final String name;
        private final List<GpxPosition> positions = new ArrayList<>();

        private Segment(String name) {
            this.name = name;
        }
    }

    private static GpxPosition copy(GpxPosition position) {
        return new GpxPosition(position.getLongitude(), position.getLatitude(), position.getElevation(),
                position.getSpeed(), position.getTime(), position.getDescription());
    }

    private static void addRoutes(List<GpxRoute> routes, RouteCharacteristics characteristics, List<Segment> segments) {
        for (Segment segment : segments)
            if (!segment.positions.isEmpty())
                routes.add(new GpxRoute(new Gpx10Format(), characteristics, segment.name, null, segment.positions));
    }

    private static Segment last(List<Segment> segments) {
        if (segments.isEmpty())
            segments.add(new Segment(null));
        return segments.get(segments.size() - 1);
    }

    private List<GpxRoute> parse(Content content) throws IOException {
        Grid grid = parseGrid(content.grid());
        int datum = parseDatum(content.datum());
        Context context = new Context(grid, datum, detectNumbers(content, grid), detectDates(content));

        List<GpxPosition> waypoints = new ArrayList<>();
        Map<String, GpxPosition> waypointsByName = new HashMap<>();
        List<Segment> routes = new ArrayList<>();
        List<Segment> tracks = new ArrayList<>();
        for (Record record : content.records()) {
            switch (record.type()) {
                case WAYPOINT -> {
                    String name = text(record.get(NAME));
                    GpxPosition position = parsePosition(record, context, DATE_MODIFIED,
                            asDescription(name, text(record.get(DESCRIPTION))));
                    if (position != null) {
                        waypoints.add(position);
                        if (name != null)
                            waypointsByName.putIfAbsent(name, position);
                    }
                }
                case ROUTE -> routes.add(new Segment(text(record.get(NAME))));
                case ROUTE_WAYPOINT -> {
                    String name = text(record.get(WAYPOINT_NAME));
                    GpxPosition waypoint = name != null ? waypointsByName.get(name) : null;
                    if (waypoint != null)
                        last(routes).positions.add(copy(waypoint));
                    else
                        log.warning("Skipping line " + record.line() + ": there is no waypoint named " + name);
                }
                case TRACK -> tracks.add(new Segment(text(record.get(NAME))));
                case TRACKPOINT -> {
                    GpxPosition position = parsePosition(record, context, TIME, null);
                    if (position != null) {
                        position.setHeading(context.numbers().parseCourse(record.get(LEG_COURSE)));
                        last(tracks).positions.add(position);
                    }
                }
                default -> throw new IllegalStateException("Unknown record " + record.type());
            }
        }

        List<GpxRoute> result = new ArrayList<>();
        if (!waypoints.isEmpty())
            result.add(new GpxRoute(new Gpx10Format(), Waypoints, null, null, waypoints));
        addRoutes(result, Route, routes);
        addRoutes(result, Track, tracks);
        if (result.isEmpty())
            throw new UnreadableFileException("Garmin text file has no waypoint, route or track point that can be read");
        return result;
    }

    protected List<GpxRoute> readRoutes(InputStream source) throws IOException {
        byte[] start = source.readNBytes(DETECTION_LENGTH);
        if (!isSignature(start))
            return null;

        byte[] rest = source.readAllBytes();
        byte[] content = Arrays.copyOf(start, start.length + rest.length);
        System.arraycopy(rest, 0, content, start.length, rest.length);
        return parse(split(decodeUtf8OrCp1252(content)));
    }

    // write

    public void write(GpxRoute route, OutputStream target, int startIndex, int endIndex) throws IOException {
        List<GpxPosition> positions = route.getPositions().subList(startIndex, endIndex);
        write(singletonList(new GpxRoute(new Gpx10Format(), route.getCharacteristics(), route.getName(), null,
                positions)), target);
    }

    // a route or track to write, with the positions that have coordinates
    private record Section(String name, List<GpxPosition> positions) {
    }

    private static boolean hasCoordinates(GpxPosition position) {
        Double latitude = position.getLatitude(), longitude = position.getLongitude();
        return latitude != null && longitude != null && Math.abs(latitude) <= 90.0 && Math.abs(longitude) <= 180.0;
    }

    // the text as the Windows-1252 file will hold it: one line, no tabs, no characters outside the code page
    private static String clean(String string) {
        if (string == null)
            return "";
        byte[] bytes = encodeCp1252(cleanField(string, "").trim());
        return decodeCp1252(bytes, 0, bytes.length);
    }

    private static String formatAngle(double value, char positive, char negative) {
        // rounds to the last decimal first, so that the minutes never become 60.00000
        long units = Math.round(Math.abs(value) * UNITS_PER_DEGREE);
        long minutes = units % UNITS_PER_DEGREE;
        return String.format(Locale.ROOT, "%c%d %02d.%05d", value < 0 && units != 0 ? negative : positive,
                units / UNITS_PER_DEGREE, minutes / 100000, minutes % 100000);
    }

    static String formatPosition(double latitude, double longitude) {
        return formatAngle(latitude, 'N', 'S') + " " + formatAngle(longitude, 'E', 'W');
    }

    private String formatTime(CompactCalendar time) {
        if (time == null)
            return "";
        return WRITE_DATE_TIME.format(ZonedDateTime.ofInstant(Instant.ofEpochMilli(time.getTimeInMillis()),
                clock.getZone())) + " ";
    }

    // hours are not wrapped at a day
    static String formatDuration(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }

    private static String formatAltitude(Double elevation) {
        return elevation != null && Double.isFinite(elevation) ? String.format(Locale.ROOT, "%.0f m", elevation) : "";
    }

    private static String formatDistance(double meters) {
        if (meters < 1000.0)
            return String.format(Locale.ROOT, "%.0f m", meters);
        double kilometers = meters / 1000.0;
        return kilometers < 100.0 ? String.format(Locale.ROOT, "%.1f km", kilometers) :
                Math.round(kilometers) + " km";
    }

    private static String formatSpeed(double meters, long seconds) {
        if (seconds <= 0 || Math.round(meters) <= 0)
            return "0 kph";
        double speed = meters / seconds * 3.6;
        if (speed < 0.01)
            return "0 kph";
        return Math.round(speed) < 2 ? String.format(Locale.ROOT, "%.1f kph", speed) : Math.round(speed) + " kph";
    }

    private static Bearing bearing(GpxPosition from, GpxPosition to) {
        return Bearing.calculateBearing(from.getLongitude(), from.getLatitude(), to.getLongitude(), to.getLatitude());
    }

    private static String formatCourse(GpxPosition from, GpxPosition to) {
        long course = Math.round(bearing(from, to).getAngle()) % 360;
        return (course + 360) % 360 + "° true";
    }

    private static double distance(GpxPosition from, GpxPosition to) {
        return bearing(from, to).getDistance();
    }

    private static double length(List<GpxPosition> positions) {
        double result = 0.0;
        for (int i = 1; i < positions.size(); i++)
            result += distance(positions.get(i - 1), positions.get(i));
        return result;
    }

    // returns null if one of the two times is unknown
    private static Long seconds(GpxPosition from, GpxPosition to) {
        if (from.getTime() == null || to.getTime() == null)
            return null;
        return Math.round((to.getTime().getTimeInMillis() - from.getTime().getTimeInMillis()) / 1000.0);
    }

    // a line of the waypoint list
    private record Waypoint(String name, String description, String position, String altitude, String time) {
    }

    // the list of the waypoints and the points of the routes, with unique names
    private class WaypointList {
        private final List<Waypoint> waypoints = new ArrayList<>();
        private final Set<String> names = new HashSet<>();
        private final Map<String, Integer> counters = new HashMap<>();
        private final Map<Waypoint, String> shared = new HashMap<>();
        private int unnamed;

        private Waypoint toWaypoint(GpxPosition position) {
            String name = clean(asName(position.getDescription()));
            String description = clean(asDesc(position.getDescription()));
            return new Waypoint(name, description.equals(name) ? "" : description,
                    formatPosition(position.getLatitude(), position.getLongitude()),
                    formatAltitude(position.getElevation()), formatTime(position.getTime()));
        }

        // Name, Name.1, Name.2 and so on, compared without regard to case
        private String makeUnique(String name) {
            String result = name;
            String key = name.toLowerCase(Locale.ROOT);
            int counter = counters.getOrDefault(key, 0);
            while (!names.add(result.toLowerCase(Locale.ROOT)))
                result = name + "." + ++counter;
            counters.put(key, counter);
            return result;
        }

        private String add(Waypoint waypoint) {
            String name = waypoint.name().isEmpty() ?
                    String.format(Locale.ROOT, "WPT%03d", ++unnamed) : waypoint.name();
            String unique = makeUnique(name);
            waypoints.add(new Waypoint(unique, waypoint.description(), waypoint.position(), waypoint.altitude(),
                    waypoint.time()));
            shared.putIfAbsent(waypoint, unique);
            return unique;
        }

        String addWaypoint(GpxPosition position) {
            return add(toWaypoint(position));
        }

        // a route point that is in the list already, is not listed again
        String addRoutePoint(GpxPosition position) {
            Waypoint waypoint = toWaypoint(position);
            String name = shared.get(waypoint);
            return name != null ? name : add(waypoint);
        }

        List<Waypoint> sorted() {
            List<Waypoint> result = new ArrayList<>(waypoints);
            result.sort((first, second) -> first.name().compareToIgnoreCase(second.name()));
            return result;
        }
    }

    private static void line(StringBuilder buffer, String... fields) {
        buffer.append(String.join("\t", fields)).append(CRLF);
    }

    private static void header(StringBuilder buffer, String type) {
        buffer.append("Header\t").append(String.join("\t", HEADERS.get(type))).append(CRLF);
    }

    private void writeWaypoints(StringBuilder buffer, List<Waypoint> waypoints) {
        header(buffer, WAYPOINT);
        buffer.append(CRLF);
        for (Waypoint waypoint : waypoints)
            line(buffer, WAYPOINT, waypoint.name(), waypoint.description(), "User Waypoint", waypoint.position(),
                    waypoint.altitude(), "", "", "", "Symbol & Name", "Unknown", "Waypoint", "", "", "", "",
                    waypoint.time(), "", "");
    }

    private static void writeRoutes(StringBuilder buffer, List<Section> routes, List<List<String>> names) {
        if (routes.isEmpty())
            return;
        buffer.append(CRLF).append(CRLF);
        header(buffer, ROUTE);
        for (int i = 0; i < routes.size(); i++) {
            List<GpxPosition> positions = routes.get(i).positions();
            buffer.append(CRLF);
            line(buffer, ROUTE, clean(routes.get(i).name()), formatDistance(length(positions)),
                    positions.size() > 1 ? formatCourse(positions.get(0), positions.get(positions.size() - 1)) : "",
                    positions.size() + " waypoints", "");
            buffer.append(CRLF);
            header(buffer, ROUTE_WAYPOINT);
            buffer.append(CRLF);

            double total = 0.0;
            line(buffer, ROUTE_WAYPOINT, names.get(i).get(0), "0 m");
            for (int j = 1; j < positions.size(); j++) {
                GpxPosition previous = positions.get(j - 1), position = positions.get(j);
                double leg = distance(previous, position);
                total += leg;
                line(buffer, ROUTE_WAYPOINT, names.get(i).get(j), formatDistance(total), formatDistance(leg),
                        formatCourse(previous, position));
            }
        }
    }

    private void writeTracks(StringBuilder buffer, List<Section> tracks) {
        if (tracks.isEmpty())
            return;
        buffer.append(CRLF).append(CRLF);
        header(buffer, TRACK);
        for (Section track : tracks) {
            List<GpxPosition> positions = track.positions();
            long elapsed = 0;
            for (int i = 1; i < positions.size(); i++) {
                Long seconds = seconds(positions.get(i - 1), positions.get(i));
                if (seconds != null)
                    elapsed += seconds;
            }
            double length = length(positions);

            buffer.append(CRLF);
            line(buffer, TRACK, clean(track.name()), formatTime(positions.get(0).getTime()),
                    elapsed >= 0 ? formatDuration(elapsed) : "", formatDistance(length), formatSpeed(length, elapsed), "");
            buffer.append(CRLF);
            header(buffer, TRACKPOINT);
            buffer.append(CRLF);

            GpxPosition previous = null;
            for (GpxPosition position : positions) {
                String formatted = formatPosition(position.getLatitude(), position.getLongitude());
                String time = formatTime(position.getTime());
                String altitude = formatAltitude(position.getElevation());
                if (previous == null)
                    line(buffer, TRACKPOINT, formatted, time, altitude, "");
                else {
                    double leg = distance(previous, position);
                    Long seconds = seconds(previous, position);
                    line(buffer, TRACKPOINT, formatted, time, altitude, "", "", formatDistance(leg),
                            seconds != null && seconds >= 0 ? formatDuration(seconds) : "",
                            formatSpeed(leg, seconds != null ? seconds : 0), formatCourse(previous, position));
                }
                previous = position;
            }
        }
    }

    public void write(List<GpxRoute> routes, OutputStream target) throws IOException {
        WaypointList waypoints = new WaypointList();
        List<Section> routeSections = new ArrayList<>();
        List<Section> tracks = new ArrayList<>();
        // the waypoint lists first, so that their points keep their names
        for (GpxRoute route : routes)
            if (route.getCharacteristics() == Waypoints)
                route.getPositions().stream().filter(GarminTxtFormat::hasCoordinates).forEach(waypoints::addWaypoint);
        List<List<String>> routeNames = new ArrayList<>();
        for (GpxRoute route : routes) {
            if (route.getCharacteristics() == Waypoints)
                continue;
            List<GpxPosition> positions = route.getPositions().stream().filter(GarminTxtFormat::hasCoordinates).toList();
            if (positions.isEmpty())
                continue;
            if (route.getCharacteristics() == Track)
                tracks.add(new Section(route.getName(), positions));
            else {
                routeSections.add(new Section(route.getName(), positions));
                routeNames.add(positions.stream().map(waypoints::addRoutePoint).toList());
            }
        }

        StringBuilder buffer = new StringBuilder();
        line(buffer, "Grid", "Lat/Lon hddd°mm.mmm'");
        line(buffer, "Datum", "WGS 84");
        buffer.append(CRLF);
        List<Waypoint> list = waypoints.sorted();
        // a file without any Header line would not be recognized
        if (!list.isEmpty() || tracks.isEmpty())
            writeWaypoints(buffer, list);
        writeRoutes(buffer, routeSections, routeNames);
        writeTracks(buffer, tracks);
        target.write(encodeCp1252(buffer.toString()));
        target.flush();
    }
}
