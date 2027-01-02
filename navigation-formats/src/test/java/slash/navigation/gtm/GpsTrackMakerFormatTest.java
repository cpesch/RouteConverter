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

package slash.navigation.gtm;

import org.junit.jupiter.api.Test;
import slash.common.type.CompactCalendar;
import slash.navigation.base.AllNavigationFormatRegistry;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.ParserResult;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.base.UnreadableFileException;
import slash.navigation.common.Datums;
import slash.navigation.gpsbabel.LittleEndianOutput;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPOutputStream;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;

class GpsTrackMakerFormatTest {
    private final GpsTrackMakerFormat format = new GpsTrackMakerFormat();

    private record Point(double latitude, double longitude, String name, String description, int time, float altitude) {
        private Point(double latitude, double longitude, String name) {
            this(latitude, longitude, name, "", 1000, 5f);
        }
    }

    private record TrackPoint(double latitude, double longitude, int time, boolean start, float altitude) {
    }

    private record RoutePoint(Point point, String routeName, boolean start) {
    }

    // builds the bytes of a file as GPSBabel's GtmFormat::write() lays them out
    private static class Builder {
        private int version = 211;
        private int datum = 217;
        private int images;
        private int waypointStyles = 4;
        private byte[] nameEncoding;
        private final List<Point> waypoints = new ArrayList<>();
        private final List<TrackPoint> trackPoints = new ArrayList<>();
        private final List<String> trackStyles = new ArrayList<>();
        private final List<RoutePoint> routePoints = new ArrayList<>();

        private static void string(LittleEndianOutput out, String string) {
            byte[] bytes = string.getBytes(UTF_8);
            out.writeInt16(bytes.length);
            out.writeBytes(bytes);
        }

        private void name(LittleEndianOutput out, String name) {
            byte[] field = new byte[10];
            Arrays.fill(field, (byte) ' ');
            byte[] bytes = nameEncoding != null ? nameEncoding : name.getBytes(UTF_8);
            System.arraycopy(bytes, 0, field, 0, Math.min(bytes.length, 10));
            out.writeBytes(field);
        }

        byte[] build() {
            LittleEndianOutput out = new LittleEndianOutput();
            out.writeInt16(version);
            out.writeBytes("TrackMaker".getBytes(US_ASCII));
            out.writeBytes(new byte[15]);
            out.writeInt32(waypoints.isEmpty() ? 0 : waypointStyles);
            out.writeInt32(0);
            out.writeInt32(waypoints.size());
            out.writeInt32(trackPoints.size());
            out.writeInt32(routePoints.size());
            out.writeBytes(new byte[16]);
            out.writeInt32(images);
            out.writeInt32(trackStyles.size());
            out.writeBytes(new byte[28]);
            string(out, "Times New Roman");
            for (int i = 0; i < 3; i++)
                string(out, "");
            out.writeBytes(new byte[34]);
            out.writeInt16(datum);
            out.writeBytes(new byte[22]);
            for (int i = 0; i < images; i++) {
                string(out, "image");
                string(out, "path");
                out.writeBytes(new byte[30]);
            }
            for (Point point : waypoints) {
                out.writeDouble(point.latitude);
                out.writeDouble(point.longitude);
                name(out, point.name);
                string(out, point.description);
                out.writeInt16(17);
                out.writeUInt8(3);
                out.writeInt32(point.time);
                out.writeInt16(0);
                out.writeFloat(point.altitude);
                out.writeInt16(0);
            }
            if (!waypoints.isEmpty())
                for (int i = 0; i < waypointStyles; i++) {
                    out.writeInt32(-11);
                    string(out, "Times New Roman");
                    out.writeBytes(new byte[24]);
                }
            for (TrackPoint point : trackPoints) {
                out.writeDouble(point.latitude);
                out.writeDouble(point.longitude);
                out.writeInt32(point.time);
                out.writeUInt8(point.start ? 1 : 0);
                out.writeFloat(point.altitude);
            }
            for (String style : trackStyles) {
                string(out, style);
                out.writeBytes(new byte[12]);
            }
            for (RoutePoint routePoint : routePoints) {
                Point point = routePoint.point;
                out.writeDouble(point.latitude);
                out.writeDouble(point.longitude);
                name(out, point.name);
                string(out, point.description);
                string(out, routePoint.routeName);
                out.writeInt16(0);
                out.writeUInt8(3);
                out.writeUInt8(routePoint.start ? 1 : 0);
                out.writeInt32(0);
                out.writeInt16(0);
                out.writeFloat(point.altitude);
                out.writeInt16(0);
            }
            return out.toByteArray();
        }
    }

    private static Builder sample() {
        Builder builder = new Builder();
        builder.waypoints.add(new Point(48.1, 11.5, "First", "First waypoint", 86400, 520f));
        builder.waypoints.add(new Point(-33.5, -70.25, "Second"));
        builder.trackPoints.add(new TrackPoint(1, 2, 60, true, 3f));
        builder.trackPoints.add(new TrackPoint(1.1, 2.1, 61, false, 4f));
        builder.trackPoints.add(new TrackPoint(1.2, 2.2, 62, true, 5f));
        builder.trackStyles.addAll(asList("Morning", "Evening"));
        builder.routePoints.add(new RoutePoint(new Point(3, 4, "A"), "There", true));
        builder.routePoints.add(new RoutePoint(new Point(3.1, 4.1, "B"), "ignored", false));
        builder.routePoints.add(new RoutePoint(new Point(3.2, 4.2, "C"), "Back", true));
        return builder;
    }

    private List<GpxRoute> read(byte[] bytes) throws IOException {
        return format.readRoutes(new ByteArrayInputStream(bytes));
    }

    private static byte[] gzip(byte[] bytes) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(result)) {
            out.write(bytes);
        }
        return result.toByteArray();
    }

    private static GpxRoute route(RouteCharacteristics characteristics, String name, GpxPosition... positions) {
        return new GpxRoute(new Gpx10Format(), characteristics, name, null, new ArrayList<>(asList(positions)));
    }

    private static GpxPosition position(double longitude, double latitude, String description) {
        return new GpxPosition(longitude, latitude, null, null, null, description);
    }

    private byte[] write(GpxRoute... routes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(asList(routes), out);
        return out.toByteArray();
    }

    @Test
    void readsWaypointsThenRoutesThenTracks() throws IOException {
        List<GpxRoute> routes = read(sample().build());

        assertEquals(asList(Waypoints, Route, Route, Track, Track),
                routes.stream().map(GpxRoute::getCharacteristics).toList());
        GpxPosition first = routes.get(0).getPositions().get(0);
        assertEquals(48.1, first.getLatitude());
        assertEquals(11.5, first.getLongitude());
        assertEquals(520.0, first.getElevation());
        assertEquals(CompactCalendar.fromMillis((86400 + 631065600L) * 1000), first.getTime());
        assertEquals("First waypoint", first.getDescription());
        assertEquals("Second", routes.get(0).getPositions().get(1).getDescription());
        assertEquals(-70.25, routes.get(0).getPositions().get(1).getLongitude());

        assertEquals("There", routes.get(1).getName());
        assertEquals(2, routes.get(1).getPositionCount());
        assertNull(routes.get(1).getPositions().get(0).getTime());
        assertEquals("Back", routes.get(2).getName());
        assertEquals("C", routes.get(2).getPositions().get(0).getDescription());

        assertEquals("Morning", routes.get(3).getName());
        assertEquals(2, routes.get(3).getPositionCount());
        assertEquals("Evening", routes.get(4).getName());
        assertEquals(1.2, routes.get(4).getPositions().get(0).getLatitude());
        assertNotNull(routes.get(4).getPositions().get(0).getTime());
    }

    @Test
    void readsAFileWithoutWaypointsAndThereforeWithoutWaypointStyles() throws IOException {
        Builder builder = sample();
        builder.waypoints.clear();

        assertEquals(4, read(builder.build()).size());
    }

    @Test
    void skipsImageRecords() throws IOException {
        Builder builder = sample();
        builder.images = 2;

        assertEquals("First waypoint", read(builder.build()).get(0).getPositions().get(0).getDescription());
    }

    @Test
    void assignsTrackStylesByPositionIfTheirCountDiffers() throws IOException {
        Builder fewer = sample();
        fewer.trackStyles.remove(1);
        List<GpxRoute> routes = read(fewer.build());
        assertEquals("Morning", routes.get(3).getName());
        assertNull(routes.get(4).getName());

        Builder more = sample();
        more.trackStyles.add("Night");
        routes = read(more.build());
        assertEquals(5, routes.size());
        assertEquals("Evening", routes.get(4).getName());
    }

    @Test
    void startsATrackAndARouteAlsoWithoutStartFlag() throws IOException {
        Builder builder = new Builder();
        builder.trackPoints.add(new TrackPoint(1, 2, 0, false, 0));
        builder.routePoints.add(new RoutePoint(new Point(3, 4, "A"), "Only", false));

        List<GpxRoute> routes = read(builder.build());

        assertEquals(2, routes.size());
        assertEquals("Only", routes.get(0).getName());
    }

    @Test
    void datumTableIsComplete() {
        assertEquals(263, GpsTrackMakerFormat.DATUM_INDICES.length);
        // the index of WGS 84 in Datums
        assertEquals(118, GpsTrackMakerFormat.DATUM_INDICES[217]);
    }

    @Test
    void convertsAnotherDatumToWgs84() throws IOException {
        Builder builder = sample();
        builder.datum = 60; // European 1950 mean
        double[] expected = Datums.toWgs84(48.1, 11.5, 0.0, 38);

        GpxPosition position = read(builder.build()).get(0).getPositions().get(0);

        assertEquals(expected[0], position.getLatitude());
        assertEquals(expected[1], position.getLongitude());
        assertTrue(Math.abs(position.getLatitude() - 48.1) > 0.0001);
        assertEquals(520.0, position.getElevation());
    }

    @Test
    void readsAnUnsupportedDatumUnconverted() throws IOException {
        for (int datum : new int[]{0, 10, 263, -1}) {
            Builder builder = sample();
            builder.datum = datum;

            GpxPosition position = read(builder.build()).get(0).getPositions().get(0);

            assertEquals(48.1, position.getLatitude(), "datum " + datum);
        }
    }

    @Test
    void readsNoTimeAndNoElevationAndSkipsInvalidCoordinates() throws IOException {
        Builder builder = new Builder();
        builder.waypoints.add(new Point(1, 2, "Zero", "", 0, -10000000f));
        builder.waypoints.add(new Point(1, 2, "Negative", "", -5, Float.NaN));
        builder.waypoints.add(new Point(91, 2, "North"));
        builder.waypoints.add(new Point(1, 181, "East"));
        builder.waypoints.add(new Point(Double.NaN, 2, "NaN"));

        List<GpxPosition> positions = read(builder.build()).get(0).getPositions();

        assertEquals(2, positions.size());
        for (GpxPosition position : positions) {
            assertNull(position.getTime());
            assertNull(position.getElevation());
        }
    }

    @Test
    void keepsTheTrackNameOfATrackAfterATrackWithoutValidPoints() throws IOException {
        Builder builder = new Builder();
        builder.trackPoints.add(new TrackPoint(99, 2, 0, true, 0));
        builder.trackPoints.add(new TrackPoint(1, 2, 0, true, 0));
        builder.trackStyles.addAll(asList("Lost", "Kept"));

        List<GpxRoute> routes = read(builder.build());

        assertEquals(1, routes.size());
        assertEquals("Kept", routes.get(0).getName());
    }

    @Test
    void trimsSpacesAndReadsUtf8AndWindows1252() throws IOException {
        Builder utf8 = new Builder();
        utf8.waypoints.add(new Point(1, 2, "Gr\u00f6\u00dfe  ", "\u20ac 3  ", 1, 0));
        assertEquals("Gr\u00f6\u00dfe; \u20ac 3", read(utf8.build()).get(0).getPositions().get(0).getDescription());

        Builder cp1252 = new Builder();
        cp1252.nameEncoding = "M\u00fcnchen".getBytes(ISO_8859_1);
        cp1252.waypoints.add(new Point(1, 2, ""));
        assertEquals("M\u00fcnchen", read(cp1252.build()).get(0).getPositions().get(0).getDescription());
    }

    @Test
    void declinesOtherFilesWithoutException() throws IOException {
        byte[] file = sample().build();
        for (int length = 0; length < 12; length++)
            assertNull(read(Arrays.copyOf(file, length)), "length " + length);
        byte[] other = file.clone();
        other[2] = 't';
        assertNull(read(other));
        assertNull(read("<?xml version=\"1.0\"?><gpx/>".getBytes(UTF_8)));
    }

    @Test
    void anotherVersionIsUnreadable() {
        Builder builder = sample();
        builder.version = 212;

        assertThrows(UnreadableFileException.class, () -> read(builder.build()));
    }

    @Test
    void everyTruncatedFileIsUnreadable() {
        byte[] file = sample().build();
        for (int length = 12; length < file.length; length++) {
            byte[] truncated = Arrays.copyOf(file, length);
            assertThrows(UnreadableFileException.class, () -> read(truncated), "length " + length);
        }
    }

    @Test
    void negativeAndOversizedCountsAreUnreadable() {
        // offsets of ws_count, wp_count, tr_count, rt_count, im_count and ts_count
        for (int offset : new int[]{27, 35, 39, 43, 63, 67}) {
            for (int count : new int[]{-1, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                byte[] file = sample().build();
                for (int i = 0; i < 4; i++)
                    file[offset + i] = (byte) (count >> 8 * i);
                assertThrows(UnreadableFileException.class, () -> read(file), "offset " + offset + ", count " + count);
            }
        }
    }

    @Test
    void negativeStringLengthIsUnreadable() {
        byte[] file = sample().build();
        // the length of the font name behind the header
        file[99] = (byte) 0xFF;
        file[100] = (byte) 0xFF;

        assertThrows(UnreadableFileException.class, () -> read(file));
    }

    @Test
    void readsACompressedFile() throws IOException {
        assertEquals(5, read(gzip(sample().build())).size());
    }

    @Test
    void declinesCompressedFilesOfOtherKinds() throws IOException {
        assertNull(read(gzip("some other text that is long enough".getBytes(UTF_8))));
        assertNull(read(gzip(new byte[0])));
        assertNull(read(new byte[]{0x1F}));
        assertNull(read(new byte[]{0x1F, (byte) 0x8B}));
        assertNull(read(new byte[]{0x1F, (byte) 0x8B, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12}));
        // truncated and damaged gzip streams that cannot be recognized
        assertNull(read(Arrays.copyOf(gzip("some other text that is long enough".getBytes(UTF_8)), 12)));
    }

    @Test
    void aTruncatedCompressedFileIsUnreadable() throws IOException {
        byte[] file = gzip(sample().build());
        for (int length : new int[]{file.length - 1, file.length - 8, file.length / 2 + 40}) {
            byte[] truncated = Arrays.copyOf(file, length);
            assertThrows(UnreadableFileException.class, () -> read(truncated), "length " + length);
        }
    }

    @Test
    void aCompressedFileWithAWrongChecksumIsUnreadable() throws IOException {
        byte[] file = gzip(sample().build());
        file[file.length - 5] ^= 1;

        assertThrows(UnreadableFileException.class, () -> read(file));
    }

    @Test
    void aCompressedFileWithTruncatedContentIsUnreadable() throws IOException {
        byte[] file = sample().build();
        byte[] compressed = gzip(Arrays.copyOf(file, file.length - 3));

        assertThrows(UnreadableFileException.class, () -> read(compressed));
    }

    @Test
    void aCompressedFileMustNotUnpackToMoreThanTheLimit() throws IOException {
        byte[] file = sample().build();
        byte[] compressed = gzip(Arrays.copyOf(file, file.length + 100000));

        GpsTrackMakerFormat limited = new GpsTrackMakerFormat(file.length + 99999);
        assertThrows(UnreadableFileException.class,
                () -> limited.readRoutes(new ByteArrayInputStream(compressed)));
        GpsTrackMakerFormat sufficient = new GpsTrackMakerFormat(file.length + 100000);
        assertEquals(5, sufficient.readRoutes(new ByteArrayInputStream(compressed)).size());
    }

    @Test
    void theParserOpensCompressedFilesOfEveryExtension() throws IOException {
        NavigationFormatParser parser = new NavigationFormatParser(new AllNavigationFormatRegistry());
        for (String suffix : new String[]{".gtm", ".gtz", ".gtm.gz"}) {
            File file = File.createTempFile("trackmaker", suffix);
            try {
                byte[] bytes = sample().build();
                Files.write(file.toPath(), suffix.equals(".gtm") ? bytes : gzip(bytes));

                ParserResult result = parser.read(file);

                assertTrue(result.isSuccessful(), suffix);
                assertEquals(GpsTrackMakerFormat.class, result.getFormat().getClass(), suffix);
                assertEquals(5, result.getAllRoutes().size(), suffix);
            } finally {
                Files.delete(file.toPath());
            }
        }
    }

    @Test
    void roundtripsWaypointsRoutesAndTracks() throws IOException {
        GpxPosition waypoint = new GpxPosition(11.123456789, 48.987654321, 12.5, null,
                CompactCalendar.fromMillis(1767261600000L), "Home; Where I live");
        byte[] bytes = write(
                route(Track, "Track 1", waypoint, position(2, 1, null)),
                route(Waypoints, null, waypoint),
                route(Route, "Route 1", position(4, 3, "A"), position(5, 4, "B")),
                route(Route, "Route 2", position(6, 5, "C")),
                route(Track, "Track 2", position(7, 6, null)));

        List<GpxRoute> routes = read(bytes);

        assertEquals(asList(Waypoints, Route, Route, Track, Track),
                routes.stream().map(GpxRoute::getCharacteristics).toList());
        GpxPosition read = routes.get(0).getPositions().get(0);
        assertEquals(11.123456789, read.getLongitude());
        assertEquals(48.987654321, read.getLatitude());
        assertEquals(12.5, read.getElevation());
        assertEquals(waypoint.getTime(), read.getTime());
        assertEquals("Home; Where I live", read.getDescription());
        assertEquals(asList("Route 1", "Route 2"), asList(routes.get(1).getName(), routes.get(2).getName()));
        assertEquals("B", routes.get(1).getPositions().get(1).getDescription());
        assertEquals(asList("Track 1", "Track 2"), asList(routes.get(3).getName(), routes.get(4).getName()));
        assertNull(routes.get(3).getPositions().get(1).getTime());
        assertNull(routes.get(3).getPositions().get(1).getElevation());

        assertArrayEquals(bytes, write(routes.toArray(new GpxRoute[0])));
    }

    @Test
    void writesAPartOfAList() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(route(Route, "R", position(1, 1, "A"), position(2, 2, "B"), position(3, 3, "C")), out, 1, 3);

        List<GpxRoute> routes = read(out.toByteArray());

        assertEquals(2, routes.get(0).getPositionCount());
        assertEquals("R", routes.get(0).getName());
        assertEquals("B", routes.get(0).getPositions().get(0).getDescription());
    }

    @Test
    void writesUntimedTrackPointsWithTimeZero() throws IOException {
        byte[] bytes = write(route(Track, null, position(2, 1, null),
                new GpxPosition(2.0, 1.0, null, null, CompactCalendar.fromMillis(0), null)));

        // behind header (99), font name (2 + 15), three empty strings, datum block (58): two points of 25 bytes
        int offset = 99 + 17 + 6 + 58;
        for (int point = 0; point < 2; point++)
            for (int i = 0; i < 4; i++)
                assertEquals(0, bytes[offset + point * 25 + 16 + i]);
        assertEquals(offset + 2 * 25 + 14, bytes.length);
    }

    @Test
    void cutsNamesAndMakesWaypointNamesUnique() throws IOException {
        byte[] bytes = write(route(Waypoints, null,
                position(1, 1, "Crossroads at the mill"),
                position(2, 2, "Crossroads at the river"),
                position(3, 3, "crossroad"),
                position(4, 4, null),
                position(5, 5, ";Just a description")));

        String text = new String(bytes, ISO_8859_1);
        for (String field : new String[]{"Crossroads", "Crossroa.1", "crossroad ", "WPT004    ", "WPT005    "})
            assertTrue(text.contains(field), field);
        List<GpxPosition> positions = read(bytes).get(0).getPositions();
        assertEquals("Crossroads at the mill", positions.get(0).getDescription());
        assertEquals("Crossroa.1; Crossroads at the river", positions.get(1).getDescription());
        assertEquals("crossroad", positions.get(2).getDescription());
        assertEquals("WPT004", positions.get(3).getDescription());
        assertEquals("WPT005; Just a description", positions.get(4).getDescription());
    }

    @Test
    void writesWindows1252AndReplacesOtherCharacters() throws IOException {
        byte[] bytes = write(route(Route, "\u20ac \u03a9", position(1, 1, "Gr\u00f6\u00dfe \ud83d\ude00; \u0000x")));

        GpxRoute route = read(bytes).get(0);

        assertEquals("\u20ac ?", route.getName());
        assertEquals("Gr\u00f6\u00dfe ?; x", route.getPositions().get(0).getDescription());
    }

    @Test
    void cutsAStringTooLongForItsLengthField() throws IOException {
        byte[] bytes = write(route(Route, "x".repeat(40000), position(1, 1, "A")));

        assertEquals(32767, read(bytes).get(0).getName().length());
    }

    @Test
    void writesNoWaypointStylesWithoutWaypoints() throws IOException {
        byte[] bytes = write(route(Route, null, position(1, 1, "A")));

        assertEquals(0, bytes[27]);
        assertEquals(1, read(bytes).size());
    }

    @Test
    void writesOnlyAHeaderForEmptyLists() throws IOException {
        byte[] bytes = write(route(Waypoints, null), route(Track, "empty"), route(Route, "empty"));

        assertArrayEquals(write(), bytes);
        assertEquals(99 + 17 + 6 + 58, bytes.length);
        assertEquals(emptyList(), read(bytes));
    }

    @Test
    void skipsPositionsWithoutCoordinates() throws IOException {
        byte[] bytes = write(
                route(Track, "nowhere", new GpxPosition(null, null, null, null, null, "x")),
                route(Track, "somewhere", new GpxPosition(null, 1.0, null, null, null, "x"),
                        position(2, 1, null), position(200, 1, null)));

        List<GpxRoute> routes = read(bytes);

        assertEquals(1, routes.size());
        assertEquals("somewhere", routes.get(0).getName());
        assertEquals(1, routes.get(0).getPositionCount());
    }

    @Test
    void offersSeveralListsPerFile() {
        assertTrue(format.isSupportsMultipleRoutes());
        assertEquals("GPS TrackMaker (*.gtm)", format.getName());
        assertEquals(singletonList(".gtm"), singletonList(format.getExtension()));
    }
}
