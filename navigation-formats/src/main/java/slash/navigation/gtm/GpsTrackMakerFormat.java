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

    Translated to Java from GPSBabel gtm.cc, gtm.h (6b0822b) for RouteConverter, 2027; modified.
    Copyright (C) 2005  Gustavo Niemeyer <gustavo@niemeyer.net>.
*/

package slash.navigation.gtm;

import slash.common.type.CompactCalendar;
import slash.navigation.base.GpxBackedNavigationFormat;
import slash.navigation.base.MultipleRoutesFormat;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.base.UnreadableFileException;
import slash.navigation.common.Datums;
import slash.navigation.gpsbabel.LittleEndianInput;
import slash.navigation.gpsbabel.LittleEndianOutput;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.util.Collections.singletonList;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;
import static slash.navigation.gpsbabel.GpsBabelText.decodeCp1252;
import static slash.navigation.gpsbabel.GpsBabelText.decodeUtf8OrCp1252;
import static slash.navigation.gpsbabel.GpsBabelText.encodeCp1252;

/**
 * Reads and writes GPS TrackMaker (.gtm) files of version 211, the little-endian binary format of the
 * Windows program GPS TrackMaker, with waypoints, routes and tracks. Files compressed with gzip
 * (.gtz, .gtm.gz) are read, too; files are written uncompressed.
 * <p>
 * Coordinates of files with another datum than WGS 84 are converted while reading, files are written with
 * WGS 84. Text that is not UTF-8 is read as Windows-1252 and written as Windows-1252. Icons, colours,
 * images and the time of route points are neither read nor written.
 *
 * @author Christian Pesch
 */

public class GpsTrackMakerFormat extends GpxBackedNavigationFormat implements MultipleRoutesFormat<GpxRoute> {
    private static final Logger log = Logger.getLogger(GpsTrackMakerFormat.class.getName());

    private static final int VERSION = 211;
    private static final byte[] SIGNATURE = "TrackMaker".getBytes(US_ASCII);
    private static final int DETECTION_LENGTH = 2 + 10;
    // a compressed file may not unpack to more than this, the same limit as for one entry of a ZIP archive
    private static final int MAXIMUM_UNPACKED_SIZE = 64 * 1024 * 1024;

    // seconds between 1970-01-01 and 1989-12-31, the epoch of the format
    static final long EPOCH_1989 = 631065600L;
    private static final float UNKNOWN_ALTITUDE = -10000000f;
    private static final int WGS84_DATUM_NUMBER = 217;

    // the smallest sizes of the records, to check the counts of the header before allocating anything
    private static final int IMAGE_SIZE = 2 + 2 + 30;
    private static final int WAYPOINT_SIZE = 8 + 8 + 10 + 2 + 2 + 1 + 4 + 2 + 4 + 2;
    private static final int WAYPOINT_STYLE_SIZE = 4 + 2 + 24;
    private static final int TRACK_POINT_SIZE = 8 + 8 + 4 + 1 + 4;
    private static final int TRACK_STYLE_SIZE = 2 + 12;
    private static final int ROUTE_POINT_SIZE = 8 + 8 + 10 + 2 + 2 + 2 + 1 + 1 + 4 + 2 + 4 + 2;

    private static final int NAME_LENGTH = 10;
    private static final int MAXIMUM_STRING_LENGTH = Short.MAX_VALUE;

    // the four waypoint styles GPSBabel writes (WAYPOINTSTYLES)
    private static final byte[] WAYPOINT_STYLES = HexFormat.of().parseHex(
            "f5ffffff0f0054696d6573204e657720526f6d616e000000000090010000000000000000000000000000000000" +
                    "f5ffffff0f0054696d6573204e657720526f6d616e010000000090010000000000000000000000000000000000" +
                    "f5ffffff0f0054696d6573204e657720526f6d616e020000000090010000000000000000000000000000000000" +
                    "f5ffffff0f0054696d6573204e657720526f6d616e030000000090010000000000008bffffffff000000000001");

    // the GPSBabel datum index (the index of Datums) by the GTM datum number, -1 if there is none (indatum_array)
    static final int[] DATUM_INDICES = {
            -1, 0, 0, 0, 0, 0, 0, 0, 1, 2, -1, -1, -1, -1, 6, 6, 6, 6, 6, 6,
            6, 6, 6, 7, 7, 7, 8, -1, -1, -1, -1, -1, 13, -1, 15, 16, -1, -1, 17, 18,
            19, 22, 23, 24, 26, 28, 29, 30, -1, -1, 33, 34, 35, -1, 38, 38, 38, 38, 38, 38,
            38, 38, 38, 38, 38, 38, 38, 38, 38, 39, -1, 41, 42, -1, 45, 46, -1, 49, -1, 50,
            51, 52, 53, 53, 53, 53, 53, 53, 53, -1, 55, -1, 56, 57, 58, 59, 60, -1, -1, 61,
            -1, 63, 64, 64, -1, 65, -1, 69, 71, 73, 73, -1, 75, 75, 75, 76, 3, 3, 3, 14,
            14, 20, 20, 20, 20, 20, 21, 31, 44, -1, -1, 20, -1, -1, -1, 70, -1, -1, -1, -1,
            -1, -1, -1, -1, 80, 81, 82, 83, 81, 84, 85, 86, 86, 86, 86, 86, 87, 88, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 91, 92, 94, -1, -1, 95, 96, 96, 96,
            96, 96, 96, 96, -1, 100, 99, -1, -1, -1, -1, 105, 105, 98, 105, 105, 105, 105, 105, 105,
            105, 105, 105, 105, 106, 109, 111, 112, 112, 112, 112, 113, 115, -1, -1, 116, 117, 118, 119, 120,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 98, -1, -1, 117, 0, 2, 7, 8, -1,
            -1, 52, 53, 53, 53, -1, 57, 64, -1, 75, 76, -1, -1, -1, 82, 83, 84, -1, -1, 101,
            111, 112, 116};

    private final int maximumUnpackedSize;

    public GpsTrackMakerFormat() {
        this(MAXIMUM_UNPACKED_SIZE);
    }

    GpsTrackMakerFormat(int maximumUnpackedSize) {
        this.maximumUnpackedSize = maximumUnpackedSize;
    }

    public String getExtension() {
        return ".gtm";
    }

    public String getName() {
        return "GPS TrackMaker (*" + getExtension() + ")";
    }

    public boolean isSupportsMultipleRoutes() {
        return true;
    }

    // read

    private static boolean isSignature(byte[] start) {
        return start.length >= DETECTION_LENGTH && Arrays.equals(start, 2, DETECTION_LENGTH, SIGNATURE, 0, SIGNATURE.length);
    }

    private static boolean isVersion(byte[] start) {
        return (start[0] & 0xFF | (start[1] & 0xFF) << 8) == VERSION;
    }

    private static boolean isGzip(byte[] start) {
        return start.length == 2 && (start[0] & 0xFF) == 0x1F && (start[1] & 0xFF) == 0x8B;
    }

    // returns the content of the file or null if it is not a GPS TrackMaker file
    private byte[] readContent(InputStream source) throws IOException {
        byte[] head = source.readNBytes(2);
        InputStream whole = new SequenceInputStream(new ByteArrayInputStream(head), source);
        if (!isGzip(head)) {
            byte[] start = whole.readNBytes(DETECTION_LENGTH);
            if (!isSignature(start))
                return null;
            return join(start, whole.readAllBytes());
        }

        // closing releases the memory of the inflater but must leave the source open
        InputStream unclosable = new FilterInputStream(whole) {
            public void close() {
            }
        };
        byte[] start = null;
        try (InputStream unpacked = new GZIPInputStream(unclosable)) {
            start = unpacked.readNBytes(DETECTION_LENGTH);
            if (!isSignature(start))
                return null;
            byte[] rest = unpacked.readNBytes(maximumUnpackedSize - DETECTION_LENGTH + 1);
            if (rest.length > maximumUnpackedSize - DETECTION_LENGTH)
                throw new UnreadableFileException("Compressed GPS TrackMaker file unpacks to more than " +
                        maximumUnpackedSize + " bytes");
            return join(start, rest);
        } catch (UnreadableFileException e) {
            throw e;
        } catch (IOException e) {
            // damaged gzip data of another kind of file is none of this format's business
            if (start == null || !isSignature(start))
                return null;
            throw new UnreadableFileException("Compressed GPS TrackMaker file is damaged: " + e.getMessage(), e);
        }
    }

    private static byte[] join(byte[] start, byte[] rest) {
        byte[] result = Arrays.copyOf(start, start.length + rest.length);
        System.arraycopy(rest, 0, result, start.length, rest.length);
        return result;
    }

    private static void require(LittleEndianInput input, int count, int minimumSize, String what) throws UnreadableFileException {
        if (count < 0 || (long) count * minimumSize > input.remaining())
            throw new UnreadableFileException("GPS TrackMaker file is damaged: invalid count of " + what + " " + count);
    }

    private static byte[] readStringBytes(LittleEndianInput input) throws IOException {
        int length = input.readInt16();
        if (length < 0)
            throw new UnreadableFileException("GPS TrackMaker file is damaged: negative string length " + length);
        return input.readBytes(length);
    }

    // returns null for a text that is empty
    private static String toText(byte[] bytes) {
        String result = stripIllegalXmlCharacters(decodeUtf8OrCp1252(bytes)).trim();
        return result.isEmpty() ? null : result;
    }

    private static String readString(LittleEndianInput input) throws IOException {
        return toText(readStringBytes(input));
    }

    private static CompactCalendar toTime(int seconds) {
        return seconds > 0 ? CompactCalendar.fromMillis((seconds + EPOCH_1989) * 1000) : null;
    }

    private static Double toElevation(float altitude) {
        return altitude == UNKNOWN_ALTITUDE || !Float.isFinite(altitude) ? null : (double) altitude;
    }

    private static boolean isCoordinate(Double latitude, Double longitude) {
        return latitude != null && longitude != null && Math.abs(latitude) <= 90.0 && Math.abs(longitude) <= 180.0;
    }

    // returns null for coordinates that are not valid
    private static GpxPosition toPosition(double latitude, double longitude, int datumIndex, float altitude,
                                          CompactCalendar time, String description) {
        if (datumIndex != -1) {
            double[] converted = Datums.toWgs84(latitude, longitude, 0.0, datumIndex);
            latitude = converted[0];
            longitude = converted[1];
        }
        if (!isCoordinate(latitude, longitude))
            return null;
        return new GpxPosition(longitude, latitude, toElevation(altitude), null, time, description);
    }

    // a route or track while it is read
    private static class Segment {
        private String name;
        private final List<GpxPosition> positions = new ArrayList<>();

        private Segment(String name) {
            this.name = name;
        }

        private void add(GpxPosition position) {
            if (position != null)
                positions.add(position);
        }
    }

    private static void addRoutes(List<GpxRoute> routes, RouteCharacteristics characteristics, List<Segment> segments) {
        for (Segment segment : segments)
            if (!segment.positions.isEmpty())
                routes.add(new GpxRoute(new Gpx10Format(), characteristics, segment.name, null, segment.positions));
    }

    protected List<GpxRoute> readRoutes(InputStream source) throws IOException {
        byte[] content = readContent(source);
        if (content == null)
            return null;
        if (!isVersion(content))
            throw new UnreadableFileException("GPS TrackMaker file has an unsupported version, only version " +
                    VERSION + " can be read");

        try {
            return parse(new LittleEndianInput(content));
        } catch (EOFException e) {
            throw new UnreadableFileException("GPS TrackMaker file is truncated: " + e.getMessage(), e);
        }
    }

    private List<GpxRoute> parse(LittleEndianInput input) throws IOException {
        // header
        input.skip(DETECTION_LENGTH + 15);
        int waypointStyleCount = input.readInt32();
        input.skip(4);
        int waypointCount = input.readInt32();
        int trackPointCount = input.readInt32();
        int routePointCount = input.readInt32();
        input.skip(16);
        int imageCount = input.readInt32();
        int trackStyleCount = input.readInt32();
        input.skip(28);
        for (int i = 0; i < 4; i++)
            readStringBytes(input);
        if (waypointStyleCount < 0 || waypointCount < 0 || trackPointCount < 0 || routePointCount < 0 ||
                imageCount < 0 || trackStyleCount < 0)
            throw new UnreadableFileException("GPS TrackMaker file is damaged: negative count");

        // user grid and datum
        input.skip(34);
        int datum = input.readInt16();
        input.skip(22);
        int datumIndex = datum > 0 && datum < DATUM_INDICES.length ? DATUM_INDICES[datum] : -1;
        if (datumIndex == -1)
            log.warning("Unsupported GPS TrackMaker datum " + datum + ", reading coordinates as WGS 84");

        require(input, imageCount, IMAGE_SIZE, "images");
        for (int i = 0; i < imageCount; i++) {
            readStringBytes(input);
            readStringBytes(input);
            input.skip(30);
        }

        require(input, waypointCount, WAYPOINT_SIZE, "waypoints");
        List<GpxPosition> waypoints = new ArrayList<>(waypointCount);
        for (int i = 0; i < waypointCount; i++) {
            double latitude = input.readDouble();
            double longitude = input.readDouble();
            String name = toText(input.readBytes(NAME_LENGTH));
            String description = readString(input);
            input.skip(2 + 1); // icon, display
            int time = input.readInt32();
            input.skip(2); // rotation
            float altitude = input.readFloat();
            input.skip(2); // layer
            GpxPosition position = toPosition(latitude, longitude, datumIndex, altitude, toTime(time),
                    asDescription(name, description));
            if (position != null)
                waypoints.add(position);
        }

        if (waypointCount > 0) {
            require(input, waypointStyleCount, WAYPOINT_STYLE_SIZE, "waypoint styles");
            for (int i = 0; i < waypointStyleCount; i++) {
                input.skip(4);
                readStringBytes(input);
                input.skip(24);
            }
        }

        require(input, trackPointCount, TRACK_POINT_SIZE, "track points");
        List<Segment> tracks = new ArrayList<>();
        for (int i = 0; i < trackPointCount; i++) {
            double latitude = input.readDouble();
            double longitude = input.readDouble();
            int time = input.readInt32();
            boolean start = input.readUInt8() != 0;
            float altitude = input.readFloat();
            if (start || tracks.isEmpty())
                tracks.add(new Segment(null));
            tracks.get(tracks.size() - 1).add(toPosition(latitude, longitude, datumIndex, altitude, toTime(time), null));
        }

        require(input, trackStyleCount, TRACK_STYLE_SIZE, "track styles");
        if (trackStyleCount != tracks.size())
            log.warning("GPS TrackMaker file has " + tracks.size() + " tracks but " + trackStyleCount +
                    " track styles, track names may be wrong");
        for (int i = 0; i < trackStyleCount; i++) {
            String name = readString(input);
            input.skip(12);
            if (i < tracks.size())
                tracks.get(i).name = name;
        }

        require(input, routePointCount, ROUTE_POINT_SIZE, "route points");
        List<Segment> routes = new ArrayList<>();
        for (int i = 0; i < routePointCount; i++) {
            double latitude = input.readDouble();
            double longitude = input.readDouble();
            String name = toText(input.readBytes(NAME_LENGTH));
            String description = readString(input);
            String routeName = readString(input);
            input.skip(2 + 1); // icon, display
            boolean start = input.readUInt8() != 0;
            input.skip(4 + 2); // time, rotation
            float altitude = input.readFloat();
            input.skip(2); // layer
            if (start || routes.isEmpty())
                routes.add(new Segment(routeName));
            routes.get(routes.size() - 1).add(toPosition(latitude, longitude, datumIndex, altitude, null,
                    asDescription(name, description)));
        }

        List<GpxRoute> result = new ArrayList<>();
        if (!waypoints.isEmpty())
            result.add(new GpxRoute(new Gpx10Format(), Waypoints, null, null, waypoints));
        addRoutes(result, Route, routes);
        addRoutes(result, Track, tracks);
        return result;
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

    private static List<GpxPosition> withCoordinates(List<GpxPosition> positions) {
        return positions.stream()
                .filter(position -> isCoordinate(position.getLatitude(), position.getLongitude()))
                .toList();
    }

    private static int countPositions(List<Section> sections) {
        return sections.stream().mapToInt(section -> section.positions().size()).sum();
    }

    public void write(List<GpxRoute> routes, OutputStream target) throws IOException {
        List<GpxPosition> waypoints = new ArrayList<>();
        List<Section> tracks = new ArrayList<>();
        List<Section> routeSections = new ArrayList<>();
        for (GpxRoute route : routes) {
            List<GpxPosition> positions = withCoordinates(route.getPositions());
            if (positions.isEmpty())
                continue;
            switch (route.getCharacteristics()) {
                case Waypoints -> waypoints.addAll(positions);
                case Route -> routeSections.add(new Section(route.getName(), positions));
                case Track -> tracks.add(new Section(route.getName(), positions));
            }
        }

        LittleEndianOutput output = new LittleEndianOutput();
        writeHeader(output, waypoints.size(), countPositions(tracks), countPositions(routeSections), tracks.size());
        writeWaypoints(output, waypoints);
        writeTracks(output, tracks);
        writeRoutePoints(output, routeSections);
        target.write(output.toByteArray());
        target.flush();
    }

    // GtmFormat::wr_init()
    private static void writeHeader(LittleEndianOutput output, int waypointCount, int trackPointCount,
                                    int routePointCount, int trackStyleCount) {
        output.writeInt16(VERSION);
        output.writeBytes(SIGNATURE);
        output.writeBytes(new byte[]{0, 0, 8, 0, 0, 0, 0});
        output.writeInt32(0);
        output.writeInt32(0xFFFFFF);
        output.writeInt32(waypointCount > 0 ? 4 : 0);
        output.writeInt32(0);
        output.writeInt32(waypointCount);
        output.writeInt32(trackPointCount);
        output.writeInt32(routePointCount);
        output.writeBytes(new byte[16]); // bounding box
        output.writeInt32(0); // images
        output.writeInt32(trackStyleCount);
        output.writeBytes(new byte[28]);
        writeString(output, "Times New Roman");
        for (int i = 0; i < 3; i++)
            writeString(output, null);
        // user grid and datum
        output.writeBytes(new byte[34]);
        output.writeInt16(WGS84_DATUM_NUMBER);
        output.writeBytes(new byte[22]);
    }

    private static byte[] encode(String text) {
        return text == null ? new byte[0] : encodeCp1252(stripIllegalXmlCharacters(text));
    }

    private static void writeString(LittleEndianOutput output, String text) {
        byte[] bytes = encode(text);
        int length = Math.min(bytes.length, MAXIMUM_STRING_LENGTH);
        output.writeInt16(length);
        output.writeBytes(Arrays.copyOf(bytes, length));
    }

    // the text as the Windows-1252 file will hold it, one character per byte
    private static String asWritten(String text) {
        byte[] bytes = encode(text);
        return decodeCp1252(bytes, 0, bytes.length).trim();
    }

    private static String cut(String name, int length) {
        return name.substring(0, Math.min(name.length(), length)).trim();
    }

    // the name cut to the size of the field, with a number if there is none
    private String toShortName(GpxPosition position, int number) {
        String name = asName(position.getDescription());
        String result = name != null ? cut(asWritten(name), NAME_LENGTH) : "";
        return result.isEmpty() ? String.format(Locale.ROOT, "WPT%03d", number) : result;
    }

    // Name, Name.1, Name.2 and so on, compared without regard to case, like GPSBabel's mkshort()
    private static String makeUnique(String name, Set<String> used) {
        String result = name;
        for (int i = 1; !used.add(result.toLowerCase(Locale.ROOT)); i++) {
            String suffix = "." + i;
            result = cut(name, NAME_LENGTH - suffix.length()) + suffix;
        }
        return result;
    }

    // the description, else the full name, so that text beyond the size of the name field is kept
    private String toDescription(GpxPosition position) {
        String description = asDesc(position.getDescription());
        return description != null ? description : asName(position.getDescription());
    }

    private static void writeName(LittleEndianOutput output, String name) {
        byte[] field = new byte[NAME_LENGTH];
        Arrays.fill(field, (byte) ' ');
        byte[] bytes = encodeCp1252(name);
        System.arraycopy(bytes, 0, field, 0, Math.min(bytes.length, NAME_LENGTH));
        output.writeBytes(field);
    }

    private static int toSeconds(CompactCalendar time) {
        if (time == null)
            return 0;
        long seconds = Math.floorDiv(time.getTimeInMillis(), 1000L) - EPOCH_1989;
        return seconds > 0 && seconds <= Integer.MAX_VALUE ? (int) seconds : 0;
    }

    private static float toAltitude(Double elevation) {
        if (elevation == null)
            return UNKNOWN_ALTITUDE;
        float result = elevation.floatValue();
        return Float.isFinite(result) ? result : UNKNOWN_ALTITUDE;
    }

    private void writeWaypoints(LittleEndianOutput output, List<GpxPosition> waypoints) {
        Set<String> names = new HashSet<>();
        int number = 0;
        for (GpxPosition position : waypoints) {
            output.writeDouble(position.getLatitude());
            output.writeDouble(position.getLongitude());
            writeName(output, makeUnique(toShortName(position, ++number), names));
            writeString(output, toDescription(position));
            output.writeInt16(0); // icon
            output.writeUInt8(3); // display
            output.writeInt32(toSeconds(position.getTime()));
            output.writeInt16(0); // rotation
            output.writeFloat(toAltitude(position.getElevation()));
            output.writeInt16(0); // layer
        }
        if (!waypoints.isEmpty())
            output.writeBytes(WAYPOINT_STYLES);
    }

    private static void writeTracks(LittleEndianOutput output, List<Section> tracks) {
        for (Section track : tracks) {
            boolean start = true;
            for (GpxPosition position : track.positions()) {
                output.writeDouble(position.getLatitude());
                output.writeDouble(position.getLongitude());
                output.writeInt32(toSeconds(position.getTime()));
                output.writeUInt8(start ? 1 : 0);
                output.writeFloat(toAltitude(position.getElevation()));
                start = false;
            }
        }
        for (Section track : tracks) {
            writeString(output, track.name());
            output.writeUInt8(1);
            output.writeInt32(0); // colour
            output.writeFloat(0);
            output.writeUInt8(0);
            output.writeInt16(0);
        }
    }

    private void writeRoutePoints(LittleEndianOutput output, List<Section> routes) {
        int number = 0;
        for (Section route : routes) {
            boolean start = true;
            for (GpxPosition position : route.positions()) {
                output.writeDouble(position.getLatitude());
                output.writeDouble(position.getLongitude());
                writeName(output, toShortName(position, ++number));
                writeString(output, toDescription(position));
                writeString(output, route.name());
                output.writeInt16(0); // icon
                output.writeUInt8(3); // display
                output.writeUInt8(start ? 1 : 0);
                output.writeInt32(0); // time
                output.writeInt16(0); // rotation
                output.writeFloat(toAltitude(position.getElevation()));
                output.writeInt16(0); // layer
                start = false;
            }
        }
    }
}
