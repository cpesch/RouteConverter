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

package slash.navigation.garmin;

import org.junit.jupiter.api.Test;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.NavigationFormatRegistry;
import slash.navigation.base.ParserContextImpl;
import slash.navigation.base.ParserResult;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.base.UnreadableFileException;
import slash.navigation.gpsbabel.LittleEndianOutput;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.common.TestCase.runInLocale;
import static slash.common.type.CompactCalendar.fromMillis;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;
import static slash.navigation.gpsbabel.GpsBabelMath.degreesToSemicircles;

public class GarminMapSource6FormatTest {
    private static final long T1 = 1767261600L; // 2026-01-01T10:00:00Z
    private final GarminMapSource6Format format = new GarminMapSource6Format();

    // building GDB files

    private static class Builder {
        private final LittleEndianOutput output = new LittleEndianOutput();
        private final Charset charset;

        Builder(int version) {
            this(version >= 3 ? UTF_8 : ISO_8859_1);
        }

        Builder(Charset charset) {
            this.charset = charset;
        }

        Builder bytes(int... values) {
            for (int value : values)
                output.writeUInt8(value);
            return this;
        }

        Builder fill(int count, int value) {
            for (int i = 0; i < count; i++)
                output.writeUInt8(value);
            return this;
        }

        Builder i16(int value) {
            output.writeInt16(value);
            return this;
        }

        Builder i32(int value) {
            output.writeInt32(value);
            return this;
        }

        Builder dbl(double value) {
            output.writeDouble(value);
            return this;
        }

        Builder str(String string) {
            if (string != null)
                output.writeBytes(string.getBytes(charset));
            output.writeUInt8(0);
            return this;
        }

        Builder semi(double degrees) {
            return i32(degreesToSemicircles(degrees));
        }

        Builder raw(byte[] bytes) {
            output.writeBytes(bytes);
            return this;
        }

        Builder record(char type, Builder payload) {
            byte[] bytes = payload.toByteArray();
            i32(bytes.length);
            bytes(type);
            return raw(bytes);
        }

        byte[] toByteArray() {
            return output.toByteArray();
        }
    }

    private static Builder header(int version, String application) {
        Builder header = new Builder(version);
        header.raw("MsRcf".getBytes(ISO_8859_1)).bytes(0);
        header.i32(2).bytes('D', 'k' + version - 1, 0);
        Builder creator = new Builder(version).i16(605).str("SQA").str("Jan 01 2010").str("12:00:00");
        header.record('A', creator);
        return header.str(application);
    }

    private static Builder header(int version) {
        return header(version, "MapSource");
    }

    private static byte[] end(Builder builder) {
        return builder.i32(2).bytes('V', 0, 1).toByteArray();
    }

    // a waypoint record as MapSource writes it
    private static Builder waypoint(int version, String name, int waypointClass, double latitude, double longitude,
                                    Double altitude, String notes, String instruction, Long time) {
        Builder w = new Builder(version);
        w.str(name).i32(waypointClass).str("").fill(4, 0).fill(12, 0xFF).fill(2, 0).fill(4, 0xFF);
        w.semi(latitude).semi(longitude);
        if (altitude != null)
            w.bytes(1).dbl(altitude);
        else
            w.bytes(0);
        w.str(notes).bytes(0).i32(1).i32(0).i32(18).str("").str("").str("").bytes(0).bytes(0);
        if (version <= 2) {
            w.fill(2, 0).bytes(0).fill(3, 0).str("").str(instruction);
        } else {
            w.str("").fill(5, 0).str(instruction).i32(0);
        }
        w.i16(0).bytes(0);
        if (time != null)
            w.bytes(1).i32((int) (long) time);
        else
            w.bytes(0);
        if (version >= 3)
            w.i32(0).str("").str("");
        return w;
    }

    private static Builder routePoint(Builder r, int version, String name, int waypointClass, double[][] links) {
        r.str(name).i32(waypointClass).str("").fill(22, 0).bytes(0).bytes(3).fill(17, 0);
        r.i32(links.length);
        for (double[] link : links) {
            r.semi(link[0]).semi(link[1]);
            if (link.length > 2)
                r.bytes(1).dbl(link[2]);
            else
                r.bytes(0);
        }
        r.bytes(1);   // no interlink bounds
        if (version >= 2)
            r.fill(8, 0xFF);
        if (version >= 3)
            r.fill(2, 0);
        return r;
    }

    private List<GpxRoute> read(byte[] bytes) throws IOException {
        ParserContextImpl<GpxRoute> context = new ParserContextImpl<>();
        format.read(new ByteArrayInputStream(bytes), context);
        return context.getRoutes();
    }

    private String unreadable(byte[] bytes) {
        return assertThrows(UnreadableFileException.class, () -> read(bytes)).getMessage();
    }

    // header and version guard

    @Test
    public void testReadsAllVersions() throws IOException {
        for (int version = 1; version <= 3; version++) {
            Builder file = header(version);
            file.record('W', waypoint(version, "Home", 0, 48.1, 11.5, 520.0, "my notes", null, T1));
            List<GpxRoute> routes = read(end(file));
            assertEquals(1, routes.size(), "version " + version);
            GpxRoute route = routes.get(0);
            assertEquals(Waypoints, route.getCharacteristics());
            GpxPosition position = route.getPosition(0);
            assertEquals(48.1, position.getLatitude(), 0.0000001);
            assertEquals(11.5, position.getLongitude(), 0.0000001);
            assertEquals(520.0, position.getElevation(), 0.0);
            assertEquals(T1 * 1000, position.getTime().getTimeInMillis());
            assertEquals("Home; my notes", position.getDescription());
        }
    }

    @Test
    public void testReadsBaseCampSignature() throws IOException {
        Builder file = header(3, "BaseCamp");
        file.record('W', waypoint(3, "Home", 0, 48.1, 11.5, null, null, null, null));
        assertEquals(1, read(end(file)).size());
    }

    @Test
    public void testDeclinesForeignFilesQuietly() throws IOException {
        assertTrue(read(new byte[0]).isEmpty());
        assertTrue(read("<?xml version=\"1.0\"?><gpx/>".getBytes(UTF_8)).isEmpty());
        assertTrue(read("MsRcd\0\0\0\0\0".getBytes(ISO_8859_1)).isEmpty());
        // MapSource 6.0.2 beta, primary file format 1.1, which GPSBabel refuses, too
        assertTrue(read("MsRce\0\0\0\0\0".getBytes(ISO_8859_1)).isEmpty());
        assertTrue(read("MsRc".getBytes(ISO_8859_1)).isEmpty());
    }

    @Test
    public void testReadsAnEmptyFileAsNoRoute() throws IOException {
        for (int version = 1; version <= 3; version++)
            assertTrue(read(end(header(version))).isEmpty(), "version " + version);
    }

    // header(version) writes the file format 1.06 + version
    private static byte[] fileOfFormat(int fileFormat, String application) {
        Builder file = header(fileFormat - 106, application);
        file.record('W', waypoint(3, "Home", 0, 48.1, 11.5, null, null, null, null));
        return end(file);
    }

    @Test
    public void testReportsTheFileFormatsOfBaseCampAndHomePort() {
        // BaseCamp and HomePort write file formats 1.15 to 1.88 with other record layouts (GM L1(a))
        for (int fileFormat : new int[]{115, 129, 146, 188})
            assertEquals("Cannot read Garmin GDB file format 1." + fileFormat % 100 + " of BaseCamp, only 1.07 to 1.09 of MapSource 6",
                    unreadable(fileOfFormat(fileFormat, "BaseCamp")));
        assertEquals("Cannot read Garmin GDB file format 1.19 of HomePort, only 1.07 to 1.09 of MapSource 6",
                unreadable(fileOfFormat(119, "HomePort")));
    }

    @Test
    public void testReportsUnknownFileFormats() {
        assertEquals("Cannot read Garmin GDB file format 1.06, only 1.07 to 1.09 of MapSource 6", unreadable(fileOfFormat(106, "MapSource")));
        assertEquals("Cannot read Garmin GDB file format 1.10, only 1.07 to 1.09 of MapSource 6", unreadable(fileOfFormat(110, "MapSource")));
        assertEquals("Cannot read Garmin GDB file format 1.89, only 1.07 to 1.09 of MapSource 6", unreadable(fileOfFormat(189, "BaseCamp")));
    }

    @Test
    public void testReportsADamagedHeader() {
        Builder file = header(3, "Other");
        file.record('W', waypoint(3, "Home", 0, 48.1, 11.5, null, null, null, null));
        assertEquals("Garmin GDB file is damaged: its header names no known application", unreadable(end(file)));
        assertEquals("Garmin GDB file ends in its header after 6 bytes", unreadable("MsRcf\0".getBytes(ISO_8859_1)));
        assertEquals("Garmin GDB file is damaged: no file format record in its header",
                unreadable("MsRcf\0\2\0\0\0X\0\0\0\0\0\0".getBytes(ISO_8859_1)));
    }

    @Test
    public void testParserReportsAnUnreadableFileInsteadOfAnEmptyRoute() throws IOException {
        NavigationFormatParser parser = new NavigationFormatParser(new NavigationFormatRegistry());
        ParserResult result = parser.read(new ByteArrayInputStream(fileOfFormat(188, "BaseCamp")));
        assertFalse(result.isSuccessful());
        assertEquals("Cannot read Garmin GDB file format 1.88 of BaseCamp, only 1.07 to 1.09 of MapSource 6", result.getFailure().getMessage());

        Builder valid = header(3);
        valid.record('W', waypoint(3, "Home", 0, 48.1, 11.5, null, null, null, null));
        byte[] complete = end(valid);
        // cut inside the name of the only waypoint: nothing to salvage
        result = parser.read(new ByteArrayInputStream(Arrays.copyOf(complete, header(3).toByteArray().length + 7)));
        assertFalse(result.isSuccessful());
        assertTrue(result.getFailure().getMessage().startsWith("Garmin GDB file is damaged: "), result.getFailure().getMessage());
    }

    @Test
    public void testReportsTruncatedAndHostileFiles() throws IOException {
        Builder valid = header(3);
        valid.record('W', waypoint(3, "Home", 0, 48.1, 11.5, null, null, null, null));
        byte[] complete = end(valid);
        // every truncation: no GDB file without the signature, else an error or the waypoint with its name and position
        for (int length = 0; length < complete.length - 7; length++) {
            byte[] truncated = Arrays.copyOf(complete, length);
            if (length < GarminMapSource6Format.SIGNATURE.length) {
                assertTrue(read(truncated).isEmpty(), "length " + length);
                continue;
            }
            List<GpxRoute> routes;
            try {
                routes = read(truncated);
            } catch (UnreadableFileException e) {
                assertTrue(e.getMessage().startsWith("Garmin GDB file "), "length " + length + ": " + e.getMessage());
                continue;
            }
            assertEquals(1, routes.get(0).getPositionCount(), "length " + length);
            assertEquals("Home", routes.get(0).getPosition(0).getDescription(), "length " + length);
            assertEquals(48.1, routes.get(0).getPosition(0).getLatitude(), 0.0000001, "length " + length);
        }
        // a file without the end record ends after its last record
        assertEquals(1, read(Arrays.copyOf(complete, complete.length - 7)).size());

        // a record length overrunning the file
        assertTrue(unreadable(end(header(3).i32(1000).bytes('W').fill(10, 0))).matches(
                "Garmin GDB file is damaged: the W record at byte \\d+ is cut off by the end of the file"));
        // a negative record length
        assertTrue(unreadable(end(header(3).i32(-5).bytes('W'))).matches(
                "Garmin GDB file is damaged: stopped reading at the record at byte \\d+ with the negative length -5"));
        // a huge point count in a short track record
        Builder track = new Builder(3).str("t").bytes(0).i32(0).i32(Integer.MAX_VALUE).semi(1).semi(1);
        assertTrue(unreadable(end(header(3).record('T', track))).startsWith("Garmin GDB file is damaged: skipped an unreadable T record"));
        // a waypoint record that is shorter than its fields
        Builder shortWaypoint = new Builder(3).str("w").i32(0);
        assertTrue(unreadable(end(header(3).record('W', shortWaypoint))).startsWith("Garmin GDB file is damaged: skipped an unreadable W record"));
        // a header record length beyond GPSBabel's buffer
        byte[] header = header(3).toByteArray();
        byte[] hostile = header.clone();
        hostile[13] = (byte) 0xFF;
        assertEquals("Garmin GDB file is damaged: its header record has a length of 255", unreadable(hostile));
        // a damaged record behind a readable one costs only itself
        Builder salvage = header(3);
        salvage.record('W', waypoint(3, "Home", 0, 48.1, 11.5, null, null, null, null));
        salvage.record('W', shortWaypoint);
        assertEquals(1, read(end(salvage)).get(0).getPositionCount());
        // a file that ends behind the header
        assertEquals("Garmin GDB file is damaged: it ends without its end record after " + header.length + " bytes", unreadable(header));
    }

    @Test
    public void testSkipsUnknownRecordsAndResyncsOnRecordLength() throws IOException {
        Builder file = header(3);
        file.record('L', new Builder(3).fill(17, 0x55));
        // trailing bytes the reader does not know
        file.record('W', waypoint(3, "One", 0, 1.0, 2.0, null, null, null, null).fill(9, 0x41));
        file.record('W', waypoint(3, "Two", 0, 3.0, 4.0, null, null, null, null));
        List<GpxRoute> routes = read(end(file));
        assertEquals(1, routes.size());
        assertEquals(2, routes.get(0).getPositionCount());
        assertEquals("Two", routes.get(0).getPosition(1).getDescription());
    }

    // reading records

    @Test
    public void testReadsWaypointFields() throws IOException {
        Builder file = header(3);
        file.record('W', waypoint(3, "Notes", 0, -33.8567844, 151.213108, 12.5, "line 1\r\nline 2", "", T1));
        file.record('W', waypoint(3, "Same", 0, 0.5, 0.5, null, null, "an instruction", null));
        file.record('W', waypoint(3, "", 0, 1.5, 1.5, null, "only notes", "", null));
        file.record('W', waypoint(3, "Hidden", 8, 2.5, 2.5, 1.0e25, null, "", 0L));
        file.record('W', waypoint(3, "Käse", 0, 3.5, 3.5, null, "Straße", "", null));
        List<GpxRoute> routes = read(end(file));
        assertEquals(1, routes.size());
        List<GpxPosition> positions = routes.get(0).getPositions();
        assertEquals(5, positions.size());

        GpxPosition notes = positions.get(0);
        assertEquals(-33.8567844, notes.getLatitude(), 0.0000001);
        assertEquals(151.213108, notes.getLongitude(), 0.0000001);
        assertEquals(12.5, notes.getElevation(), 0.0);
        assertEquals(T1 * 1000, notes.getTime().getTimeInMillis());
        // the XML exchange turns CR LF into a single line feed
        assertEquals("Notes; line 1 line 2", notes.getDescription());

        // GPSBabel uses the instruction as the description
        assertEquals("Same; an instruction", positions.get(1).getDescription());
        // without a name the empty instruction becomes the empty name
        assertEquals("only notes", positions.get(2).getDescription());
        // hidden waypoints are waypoints, too; altitudes beyond 1e24 and time 0 are unknown
        assertEquals("Hidden", positions.get(3).getDescription());
        assertNull(positions.get(3).getElevation());
        assertNull(positions.get(3).getTime());
        assertEquals("Käse; Straße", positions.get(4).getDescription());
    }

    @Test
    public void testReadsLatin1InVersion2() throws IOException {
        Builder file = header(2);
        file.record('W', waypoint(2, "Käse", 0, 3.5, 3.5, null, "Straße", "http://example.com", null));
        file.record('W', waypoint(2, "", 0, 4.5, 4.5, null, null, "", null));
        List<GpxRoute> routes = read(end(file));
        List<GpxPosition> positions = routes.get(0).getPositions();
        assertEquals("Käse; Straße", positions.get(0).getDescription());
        // without name, notes and instruction GPSBabel numbers the waypoints
        assertEquals("WPT002", positions.get(1).getDescription());
    }

    @Test
    public void testReadsRoutesWithLinksAndAutorouteData() throws IOException {
        Builder file = header(3);
        file.record('W', waypoint(3, "Start", 0, 48.0, 11.0, 500.0, "start notes", "", T1));
        file.record('W', waypoint(3, "End", 0, 48.2, 11.2, null, null, "", null));

        Builder route = new Builder(3).str("Tour").bytes(0).bytes(1).i32(3);
        routePoint(route, 3, "Start", 0, new double[][]{{48.0, 11.0, 500.0}, {48.1, 11.1}});
        // a map point that only exists in the route: its coordinates come from the first link
        routePoint(route, 3, "Junction", 8, new double[][]{{48.1, 11.1, 510.0}, {48.15, 11.15}, {48.2, 11.2}});
        // without links the route point is the waypoint of the same name
        routePoint(route, 3, "end", 0, new double[][]{});
        route.i32(0).i32(14).bytes(1).fill(6 + 1 + 4 + 1 + 4 + 5 * 8, 0x77).i32(0).i32(0).str("route description");
        file.record('R', route);

        List<GpxRoute> routes = read(end(file));
        assertEquals(2, routes.size());
        GpxRoute tour = routes.get(1);
        assertEquals(Route, tour.getCharacteristics());
        assertEquals("Tour", tour.getName());
        assertEquals(asList("route description"), tour.getDescription());
        assertEquals(3, tour.getPositionCount());

        GpxPosition start = tour.getPosition(0);
        assertEquals("Start; start notes", start.getDescription());
        assertEquals(500.0, start.getElevation(), 0.0);
        assertEquals(T1 * 1000, start.getTime().getTimeInMillis());

        GpxPosition junction = tour.getPosition(1);
        assertEquals("Junction", junction.getDescription());
        assertEquals(48.1, junction.getLatitude(), 0.0000001);
        assertEquals(11.1, junction.getLongitude(), 0.0000001);
        assertEquals(510.0, junction.getElevation(), 0.0);
        assertNull(junction.getTime());

        GpxPosition end = tour.getPosition(2);
        assertEquals("End", end.getDescription());
        assertEquals(48.2, end.getLatitude(), 0.0000001);
    }

    @Test
    public void testReadsVersion1Routes() throws IOException {
        Builder file = header(1);
        file.record('W', waypoint(1, "A", 0, 10.0, 20.0, null, null, "", null));
        Builder route = new Builder(1).str("").bytes(0).bytes(1).i32(1);
        routePoint(route, 1, "A", 0, new double[][]{});
        route.str("");
        file.record('R', route);
        List<GpxRoute> routes = read(end(file));
        assertEquals(2, routes.size());
        assertNull(routes.get(1).getName());
        assertEquals("A", routes.get(1).getPosition(0).getDescription());
    }

    @Test
    public void testDropsRoutePointsWithoutCoordinates() throws IOException {
        Builder sleeping = header(3);
        Builder route = new Builder(3).str("R").bytes(0).bytes(1).i32(1);
        routePoint(route, 3, "Nowhere", 0, new double[][]{});
        sleeping.record('R', route.i32(0).i32(14).bytes(0).str(""));
        assertEquals("Garmin GDB file is damaged: dropped the route point Nowhere without coordinates", unreadable(end(sleeping)));

        // GPSBabel stops at the mismatch; the link tells where the route point lies
        Builder mismatch = header(3);
        mismatch.record('W', waypoint(3, "A", 0, 10.0, 20.0, null, null, "", null));
        Builder far = new Builder(3).str("R").bytes(0).bytes(1).i32(3);
        routePoint(far, 3, "B", 0, new double[][]{{9.0, 19.0}, {10.01, 20.0}});
        routePoint(far, 3, "A", 0, new double[][]{{10.01, 20.0}, {11.0, 21.0}});
        routePoint(far, 3, "C", 0, new double[][]{{11.0, 21.0}});
        mismatch.record('R', far.i32(0).i32(14).bytes(0).str(""));
        mismatch.record('W', waypoint(3, "After", 0, 12.0, 22.0, null, null, "", null));
        List<GpxRoute> routes = read(end(mismatch));
        assertEquals(2, routes.size());
        assertEquals(2, routes.get(0).getPositionCount());
        GpxRoute salvaged = routes.get(1);
        assertEquals(3, salvaged.getPositionCount());
        assertEquals("B", salvaged.getPosition(0).getDescription());
        assertEquals("A", salvaged.getPosition(1).getDescription());
        assertEquals(10.01, salvaged.getPosition(1).getLatitude(), 0.0000001);
        assertEquals("C", salvaged.getPosition(2).getDescription());

        // a route that loses every point is gone
        Builder lost = header(3);
        lost.record('W', waypoint(3, "A", 0, 10.0, 20.0, null, null, "", null));
        Builder only = new Builder(3).str("R").bytes(0).bytes(1).i32(1);
        routePoint(only, 3, "Nowhere", 0, new double[][]{});
        lost.record('R', only.i32(0).i32(14).bytes(0).str(""));
        assertEquals(1, read(end(lost)).size());
    }

    @Test
    public void testReadsTracks() throws IOException {
        Builder file = header(3);
        Builder track = new Builder(3).str("Walk").bytes(0).i32(0).i32(3);
        track.semi(47.0).semi(8.0).bytes(1).dbl(400.0).bytes(1).i32((int) T1).bytes(0).bytes(0);
        track.semi(47.1).semi(8.1).bytes(0).bytes(0).bytes(1).dbl(2.0).bytes(1).dbl(21.0);
        track.semi(47.2).semi(8.2).bytes(1).dbl(2.0e24).bytes(1).i32(-1).bytes(0).bytes(0);
        track.i32(0);
        file.record('T', track);
        file.record('T', new Builder(3).str("Empty").bytes(0).i32(0).i32(0).i32(0));

        List<GpxRoute> routes = read(end(file));
        assertEquals(1, routes.size());
        GpxRoute walk = routes.get(0);
        assertEquals(Track, walk.getCharacteristics());
        assertEquals("Walk", walk.getName());
        assertEquals(3, walk.getPositionCount());
        assertEquals(400.0, walk.getPosition(0).getElevation(), 0.0);
        assertEquals(T1 * 1000, walk.getPosition(0).getTime().getTimeInMillis());
        assertNull(walk.getPosition(0).getDescription());
        assertNull(walk.getPosition(1).getElevation());
        assertNull(walk.getPosition(1).getTime());
        assertNull(walk.getPosition(2).getElevation());
        // the time is a signed fint: one second before 1970 (GPSBabel 1.5.4 read 2106)
        assertEquals(-1000L, walk.getPosition(2).getTime().getTimeInMillis());
    }

    // Oppmann's layouts for file formats before 1.46

    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    // a waypoint record with all fields of Oppmann's layout
    private static Builder oppmannWaypoint(int version, Charset charset, String name, int waypointClass,
                                           double latitude, double longitude, String comment, String street,
                                           String unknown1, int legTime, String directions, String[] links,
                                           Long time, String... phones) {
        Builder w = new Builder(charset);
        w.str(name).i32(waypointClass).str("").fill(4, 0).fill(12, 0xFF).fill(2, 0).fill(4, 0xFF);
        w.semi(latitude).semi(longitude).bytes(0);
        w.str(comment).bytes(0).i32(1).i32(0).i32(18).str("").str("").str("").bytes(0).bytes(0);
        w.str(street);
        if (unknown1 != null)
            w.bytes(1).str(unknown1);
        else
            w.bytes(0);
        w.i32(legTime).str(directions);
        if (version <= 2) {
            w.str(links.length > 0 ? links[0] : "");
        } else {
            w.i32(links.length);
            for (String link : links)
                w.str(link);
        }
        w.i16(0).bytes(0);
        if (time != null)
            w.bytes(1).i32((int) (long) time);
        else
            w.bytes(0);
        if (version >= 3) {
            w.i32(phones.length);
            for (String phone : phones)
                w.str(phone).bytes(1).str("Mobile");
            w.str("").str("");
        }
        return w;
    }

    private static String[] links(String... links) {
        return links;
    }

    @Test
    public void testReadsStreetLegTimeDirectionsAndLinkOfVersion1And2Waypoints() throws IOException {
        for (int version = 1; version <= 2; version++) {
            Builder file = header(version);
            file.record('W', oppmannWaypoint(version, ISO_8859_1, "Street", 0, 50.1, 8.1, "c1", "Hauptstrasse 1", null, 0, "", links(), T1));
            file.record('W', oppmannWaypoint(version, ISO_8859_1, "Unknown", 0, 50.2, 8.2, "", "", "xyz", 0, "", links(), T1 + 1));
            file.record('W', oppmannWaypoint(version, ISO_8859_1, "Leg", 10, 50.3, 8.3, "", "", null, 0x12, "Turn left", links("http://example.com"), T1 + 2));
            file.record('W', oppmannWaypoint(version, ISO_8859_1, "Link", 10, 50.4, 8.4, "", "", null, 0x105, "", links("http://example.com"), null));
            file.record('W', oppmannWaypoint(version, ISO_8859_1, "User", 0, 50.5, 8.5, "", "", null, 0, "Directions", links("http://example.com"), null));
            List<GpxPosition> positions = read(end(file)).get(0).getPositions();
            assertEquals(5, positions.size(), "version " + version);
            assertEquals("Street; c1", positions.get(0).getDescription());
            // GPSBabel's fixed offsets lost the creation time behind a street, an unknown string or a leg time
            assertEquals(T1 * 1000, positions.get(0).getTime().getTimeInMillis(), "version " + version);
            assertEquals((T1 + 1) * 1000, positions.get(1).getTime().getTimeInMillis(), "version " + version);
            assertEquals((T1 + 2) * 1000, positions.get(2).getTime().getTimeInMillis(), "version " + version);
            // the directions are the description, as in version 3
            assertEquals("Leg; Turn left", positions.get(2).getDescription());
            // without directions a map point keeps GPSBabel's link
            assertEquals("Link; http://example.com", positions.get(3).getDescription());
            assertNull(positions.get(3).getTime());
            assertEquals("User; Directions", positions.get(4).getDescription());
            assertEquals(50.5, positions.get(4).getLatitude(), 0.0000001);
        }
    }

    @Test
    public void testReadsStreetUnknownStringLinksAndPhoneNumbersOfVersion3Waypoints() throws IOException {
        Builder file = header(3);
        file.record('W', oppmannWaypoint(3, UTF_8, "Street", 0, 50.1, 8.1, "c1", "Hauptstraße 1", "xyz", 0x105, "",
                links("http://a", "http://b"), T1, "+49 1", "+49 2"));
        file.record('W', oppmannWaypoint(3, UTF_8, "After", 0, 51.0, 9.0, "", "", null, 0, "", links(), null));
        List<GpxPosition> positions = read(end(file)).get(0).getPositions();
        assertEquals(2, positions.size());
        assertEquals("Street; c1", positions.get(0).getDescription());
        assertEquals(T1 * 1000, positions.get(0).getTime().getTimeInMillis());
        assertEquals("After", positions.get(1).getDescription());
    }

    @Test
    public void testReadsWindows1252Text() throws IOException {
        for (int version = 1; version <= 3; version++) {
            Builder file = header(version);
            file.record('W', oppmannWaypoint(version, WINDOWS_1252, "Café €", 0, 50.1, 8.1, "„quote“", "", null, 0, "", links(), null));
            file.record('W', oppmannWaypoint(version, WINDOWS_1252, "Turn", 10, 50.2, 8.2, "", "", null, 0x105,
                    "Links abbiegen auf Müllerstraße", links(), null));
            file.record('W', oppmannWaypoint(version, UTF_8, "Käse – UTF-8", 0, 50.3, 8.3, "", "", null, 0, "", links(), null));
            List<GpxPosition> positions = read(end(file)).get(0).getPositions();
            assertEquals("Café €; „quote“", positions.get(0).getDescription(), "version " + version);
            assertEquals("Turn; Links abbiegen auf Müllerstraße", positions.get(1).getDescription(), "version " + version);
            assertEquals("Käse – UTF-8", positions.get(2).getDescription(), "version " + version);
        }
    }

    private static Builder oppmannRoutePoint(Builder r, int version, String name, double[][] links, String unknown1, Long endTime) {
        r.str(name).i32(0).str("").fill(22, 0);
        if (unknown1 != null)
            r.bytes(1).str(unknown1);
        else
            r.bytes(0);
        r.i32(3).i32(-1).i32(0).i16(0).i32(0);
        r.i32(links.length);
        for (double[] link : links)
            r.semi(link[0]).semi(link[1]).bytes(0);
        r.bytes(1);
        if (version >= 2)
            r.fill(8, 0xFF);
        if (version >= 3) {
            r.bytes(1).i32(7);                      // unknown 11
            if (endTime != null)
                r.bytes(1).i32((int) (long) endTime);
            else
                r.bytes(0);
        }
        return r;
    }

    @Test
    public void testReadsRoutePointsWithUnknownStringAndEndTime() throws IOException {
        Builder file = header(3);
        file.record('W', waypoint(3, "A", 0, 50.1, 8.1, null, null, "", null));
        file.record('W', waypoint(3, "B", 0, 50.2, 8.2, null, null, "", null));
        Builder route = new Builder(3).str("R1").bytes(0).bytes(1).i32(2);
        oppmannRoutePoint(route, 3, "A", new double[][]{{50.1, 8.1}, {50.2, 8.2}}, "abc", T1);
        oppmannRoutePoint(route, 3, "B", new double[][]{}, "a much longer aviation string", null);
        file.record('R', route.i32(0).i32(14).bytes(0).str("notes"));
        file.record('W', waypoint(3, "After", 0, 51.0, 9.0, null, null, "", null));
        List<GpxRoute> routes = read(end(file));
        assertEquals(2, routes.size());
        assertEquals(3, routes.get(0).getPositionCount());
        GpxRoute r1 = routes.get(1);
        assertEquals("R1", r1.getName());
        assertEquals(asList("notes"), r1.getDescription());
        assertEquals(2, r1.getPositionCount());
        assertEquals(50.2, r1.getPosition(1).getLatitude(), 0.0000001);
    }

    @Test
    public void testReadsRoutesWithAreaAndRoadAvoidances() throws IOException {
        Builder file = header(3);
        file.record('W', waypoint(3, "A", 0, 50.1, 8.1, null, null, "", null));
        file.record('W', waypoint(3, "B", 0, 50.2, 8.2, null, null, "", null));
        Builder route = new Builder(3).str("R1").bytes(0).bytes(1).i32(2);
        routePoint(route, 3, "A", 0, new double[][]{{50.1, 8.1}, {50.2, 8.2}});
        routePoint(route, 3, "B", 0, new double[][]{});
        route.i32(0).i32(14).bytes(1).fill(6, 0).bytes(1).i32(0).bytes(0).i32(0).fill(5 * 8, 0);
        route.i32(1).str("Area");
        bounds(route, 2.0, 2.0, null, 1.0, 1.0, 1.5);
        route.i32(1).str("Road").i16(1).i16(6203).semi(2.0).semi(2.0).bytes(0).semi(1.0).semi(1.0).bytes(1).dbl(3.0);
        route.i32(1).semi(1.5).semi(1.5).bytes(0);
        route.i32(2).fill(32, 0x11);
        route.str("route notes");
        file.record('R', route);
        List<GpxRoute> routes = read(end(file));
        assertEquals(2, routes.size());
        assertEquals(asList("route notes"), routes.get(1).getDescription());
        assertEquals(2, routes.get(1).getPositionCount());
    }

    @Test
    public void testKeepsTheRecordsAroundAnUnreadableRecord() throws IOException {
        Builder file = header(3);
        file.record('W', waypoint(3, "Good1", 0, 50.1, 8.1, null, null, "", null));
        // a waypoint record whose declared length is shorter than its fields
        byte[] bad = waypoint(3, "Bad", 0, 50.2, 8.2, null, null, "", null).toByteArray();
        file.i32(10).bytes('W').raw(Arrays.copyOf(bad, 10));
        // a track whose points do not fit its record
        file.record('T', new Builder(3).str("t").bytes(0).i32(0).i32(5).semi(1).semi(1).bytes(0, 0, 0, 0).semi(2));
        file.record('W', waypoint(3, "Good2", 0, 50.3, 8.3, null, null, "", null));
        List<GpxRoute> routes = read(end(file));
        assertEquals(1, routes.size());
        List<GpxPosition> positions = routes.get(0).getPositions();
        assertEquals(2, positions.size());
        assertEquals("Good1", positions.get(0).getDescription());
        assertEquals("Good2", positions.get(1).getDescription());
    }

    @Test
    public void testKeepsTheTrackPointsBeforeTheEndOfATruncatedFile() throws IOException {
        Builder file = header(3);
        file.record('W', waypoint(3, "Home", 0, 50.1, 8.1, null, null, "", null));
        Builder track = new Builder(3).str("Walk").bytes(0).i32(0).i32(3);
        for (int i = 0; i < 3; i++)
            track.semi(47.0 + i).semi(8.0).bytes(0).bytes(1).i32((int) T1 + i).bytes(0).bytes(0);
        file.record('T', track.i32(0));
        byte[] complete = file.toByteArray();
        // cut in the middle of the third point
        List<GpxRoute> routes = read(Arrays.copyOf(complete, complete.length - 4 - 2 - 5));
        assertEquals(2, routes.size());
        assertEquals(1, routes.get(0).getPositionCount());
        GpxRoute walk = routes.get(1);
        assertEquals(Track, walk.getCharacteristics());
        assertEquals(2, walk.getPositionCount());
        assertEquals(48.0, walk.getPosition(1).getLatitude(), 0.0000001);
    }

    @Test
    public void testReadsHomePortSignature() throws IOException {
        Builder file = header(3, "HomePort");
        file.record('W', waypoint(3, "Home", 0, 48.1, 11.5, null, null, null, null));
        assertEquals(1, read(end(file)).size());
    }

    // writing

    private static byte[] subclass() {
        return new Builder(3).fill(4, 0).fill(12, 0xFF).fill(2, 0).fill(4, 0xFF).toByteArray();
    }

    private static Builder expectedHeader() {
        Builder header = new Builder(3);
        header.raw("MsRc".getBytes(ISO_8859_1)).i16(0x66);
        header.i32(2).bytes('D').i16(0x6d);
        header.record('A', new Builder(3).i16(605).str("RouteConverter").str("Nov 22 2026").str("00:00:00"));
        return header.str("MapSource");
    }

    private static Builder expectedWaypoint(String name, int waypointClass, int display, double latitude, double longitude,
                                            Double altitude, String comment, String instruction, Long time) {
        Builder w = new Builder(3);
        w.str(name).i32(waypointClass).str("").raw(subclass()).semi(latitude).semi(longitude);
        if (altitude != null)
            w.bytes(1).dbl(altitude);
        else
            w.bytes(0);
        w.str(comment).bytes(0).i32(display).i32(0).i32(18).str("").str("").str("").bytes(0).bytes(0);
        w.str("").fill(5, 0).str(instruction).i32(0);
        w.i16(0).bytes(0);
        if (time != null)
            w.bytes(1).i32((int) (long) time);
        else
            w.bytes(0);
        return w.i32(0).str("").str("");
    }

    private static Builder bounds(Builder b, double maxLatitude, double maxLongitude, Double maxAltitude,
                                  double minLatitude, double minLongitude, Double minAltitude) {
        b.bytes(0).semi(maxLatitude).semi(maxLongitude);
        if (maxAltitude != null)
            b.bytes(1).dbl(maxAltitude);
        else
            b.bytes(0);
        b.semi(minLatitude).semi(minLongitude);
        if (minAltitude != null)
            b.bytes(1).dbl(minAltitude);
        else
            b.bytes(0);
        return b;
    }

    private static Builder expectedRoutePointHead(Builder r, String name, int waypointClass) {
        return r.str(name).i32(waypointClass).str("").raw(subclass()).bytes(0).bytes(3).fill(3, 0).fill(4, 0xFF).fill(10, 0);
    }

    private static GpxRoute route(String name, GpxPosition... positions) {
        return new GpxRoute(new Gpx10Format(), Route, name, null, new ArrayList<>(asList(positions)));
    }

    private byte[] write(GpxRoute route) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(route, out, 0, route.getPositionCount());
        return out.toByteArray();
    }

    @Test
    public void testWritesHeaderWithRouteConverterWatermark() throws IOException {
        byte[] bytes = write(route("Empty"));
        byte[] expected = end(expectedHeader());
        assertArrayEquals(expected, bytes);
    }

    @Test
    public void testWritesARouteAsRouteWithHiddenRouteWaypoints() throws IOException {
        // GPSBabel 1.5.4 got the positions as waypoints, route and track and wrote all three (D20)
        GpxPosition a = new GpxPosition(11.5, 48.1, 10.0, null, fromMillis(T1 * 1000), "A; note a");
        GpxPosition b = new GpxPosition(11.6, 48.2, null, null, null, "B");
        byte[] bytes = write(route("Tour", a, b));

        Builder expected = expectedHeader();
        // the points exist in the route only: map points of class 8, displayed as symbol
        expected.record('W', expectedWaypoint("A", 8, 0, 48.1, 11.5, 10.0, "note a", null, T1));
        expected.record('W', expectedWaypoint("B", 8, 0, 48.2, 11.6, null, null, null, null));

        Builder route = new Builder(3).str("Tour").bytes(0);
        bounds(route, 48.2, 11.6, 10.0, 48.1, 11.5, 10.0).i32(2);
        expectedRoutePointHead(route, "A", 8).i32(2).semi(48.1).semi(11.5).bytes(1).dbl(10.0).semi(48.2).semi(11.6).bytes(0);
        bounds(route, 48.2, 11.6, 10.0, 48.1, 11.5, 10.0).fill(8, 0xFF).fill(2, 0);
        expectedRoutePointHead(route, "B", 8).i32(0).bytes(1).fill(8, 0xFF).fill(2, 0);
        route.i32(0).i32(14).bytes(0).str(null);
        expected.record('R', route);

        assertArrayEquals(end(expected), bytes);

        List<GpxRoute> routes = read(bytes);
        assertEquals(1, routes.size());
        assertEquals(Route, routes.get(0).getCharacteristics());
        assertEquals(2, routes.get(0).getPositionCount());
    }

    @Test
    public void testWritesWaypointsAndTracksInTheirOwnFormOnly() throws IOException {
        GpxPosition a = new GpxPosition(11.5, 48.1, 10.0, null, fromMillis(T1 * 1000), "A; note a");
        GpxPosition b = new GpxPosition(11.6, 48.2, null, null, null, "B");
        for (RouteCharacteristics characteristics : asList(Waypoints, Track)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            GpxRoute route = new GpxRoute(new Gpx10Format(), characteristics, "Tour", null, new ArrayList<>(asList(a, b)));
            format.write(route, out, 0, route.getPositionCount());
            List<GpxRoute> routes = read(out.toByteArray());
            assertEquals(1, routes.size(), characteristics.name());
            assertEquals(characteristics, routes.get(0).getCharacteristics());
            assertEquals(2, routes.get(0).getPositionCount());
        }
    }

    @Test
    public void testWritesUnnamedPositionsAsHiddenRouteWaypoints() throws IOException {
        GpxPosition unnamed = new GpxPosition(1.0, 2.0, null, null, null, null);
        byte[] bytes = write(route(null, unnamed));

        Builder expected = expectedHeader();
        // the route point gets a synthesized name and becomes a map point of class 8; GPSBabel's two bit
        // wpt_flags.fmt_use stored its class as 0, which made it a visible waypoint
        expected.record('W', expectedWaypoint("RPT001", 8, 0, 2.0, 1.0, null, null, null, null));
        Builder route = new Builder(3).str("Route0000").bytes(0);
        bounds(route, 2.0, 1.0, null, 2.0, 1.0, null).i32(1);
        expectedRoutePointHead(route, "RPT001", 8).i32(0).bytes(1).fill(8, 0xFF).fill(2, 0);
        expected.record('R', route.i32(0).i32(14).bytes(0).str(null));

        assertArrayEquals(end(expected), bytes);
    }

    @Test
    public void testMakesDuplicateWaypointNamesUnique() throws IOException {
        GpxPosition first = new GpxPosition(1.0, 2.0, null, null, null, "Same");
        GpxPosition second = new GpxPosition(3.0, 4.0, null, null, null, "same");
        GpxPosition repeated = new GpxPosition(1.0, 2.0, null, null, null, "Same");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(asList(new GpxRoute(new Gpx10Format(), Waypoints, null, null, new ArrayList<>(asList(first, second, repeated)))), out);

        Builder expected = expectedHeader();
        expected.record('W', expectedWaypoint("Same", 0, 1, 2.0, 1.0, null, "Same", null, null));
        expected.record('W', expectedWaypoint("same.1", 0, 1, 4.0, 3.0, null, "same", null, null));
        // the same name, position and notes are written once
        assertArrayEquals(end(expected), out.toByteArray());
    }

    @Test
    public void testWriteSkipsPositionsWithoutCoordinatesAndEmptyRoutes() throws IOException {
        GpxPosition invalid = new GpxPosition(null, 2.0, null, null, null, "X");
        assertArrayEquals(end(expectedHeader()), write(route("Nothing", invalid)));
    }

    @Test
    public void testRoundtrip() throws IOException {
        List<GpxRoute> routes = new ArrayList<>();
        routes.add(new GpxRoute(new Gpx10Format(), Waypoints, null, null, new ArrayList<>(asList(
                new GpxPosition(11.5, 48.1, 10.0, null, fromMillis(T1 * 1000), "Home; with notes"),
                new GpxPosition(-70.25, -33.5, -2.5, null, null, "Süd")))));
        routes.add(new GpxRoute(new Gpx10Format(), Route, "Route", null, new ArrayList<>(asList(
                new GpxPosition(11.5, 48.1, 10.0, null, fromMillis(T1 * 1000), "Home; with notes"),
                new GpxPosition(12.0, 49.0, null, null, null, "Via")))));
        routes.add(new GpxRoute(new Gpx10Format(), Track, "Track", null, new ArrayList<>(asList(
                new GpxPosition(8.0, 47.0, 400.0, null, fromMillis(T1 * 1000), null),
                new GpxPosition(8.1, 47.1, null, null, fromMillis((T1 + 60) * 1000), null)))));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(routes, out);

        List<GpxRoute> read = read(out.toByteArray());
        assertEquals(3, read.size());
        GpxRoute waypoints = read.get(0);
        // the route point "Via" is written as a hidden map point and stays out of the waypoints (D20)
        assertEquals(2, waypoints.getPositionCount());
        assertEquals("Home; with notes", waypoints.getPosition(0).getDescription());
        assertEquals(48.1, waypoints.getPosition(0).getLatitude(), 0.0000001);
        assertEquals(11.5, waypoints.getPosition(0).getLongitude(), 0.0000001);
        assertEquals(10.0, waypoints.getPosition(0).getElevation(), 0.0);
        assertEquals(T1 * 1000, waypoints.getPosition(0).getTime().getTimeInMillis());
        assertEquals("Süd", waypoints.getPosition(1).getDescription());
        assertEquals(-33.5, waypoints.getPosition(1).getLatitude(), 0.0000001);
        assertEquals(-70.25, waypoints.getPosition(1).getLongitude(), 0.0000001);
        assertEquals(-2.5, waypoints.getPosition(1).getElevation(), 0.0);

        GpxRoute route = read.get(1);
        assertEquals(Route, route.getCharacteristics());
        assertEquals("Route", route.getName());
        assertEquals("Home; with notes", route.getPosition(0).getDescription());
        assertEquals("Via", route.getPosition(1).getDescription());

        GpxRoute track = read.get(2);
        assertEquals(Track, track.getCharacteristics());
        assertEquals("Track", track.getName());
        assertEquals(2, track.getPositionCount());
        assertEquals(400.0, track.getPosition(0).getElevation(), 0.0);
        assertEquals((T1 + 60) * 1000, track.getPosition(1).getTime().getTimeInMillis());
    }

    @Test
    public void testSavingAgainAddsNoWaypoints() throws IOException {
        // the waypoint at the route point's position has another name, as older writers left it: the route
        // point used to become another visible waypoint on every save
        List<GpxRoute> routes = new ArrayList<>();
        routes.add(new GpxRoute(new Gpx10Format(), Waypoints, null, null, new ArrayList<>(asList(
                new GpxPosition(8.0, 50.0, null, null, null, "Same"),
                new GpxPosition(8.2, 50.2, null, null, null, "same.2")))));
        routes.add(new GpxRoute(new Gpx10Format(), Route, "Route", null, new ArrayList<>(asList(
                new GpxPosition(8.0, 50.0, null, null, null, "Same"),
                new GpxPosition(8.2, 50.2, null, null, null, "same")))));
        for (int save = 0; save < 3; save++) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            format.write(routes, out);
            routes = read(out.toByteArray());
            assertEquals(2, routes.size());
            assertEquals(2, routes.get(0).getPositionCount(), "waypoints after save " + save);
            assertEquals(2, routes.get(1).getPositionCount(), "route points after save " + save);
        }
    }

    @Test
    public void testAMapPointNoRouteUsesStaysAWaypoint() throws IOException {
        // a POI the user kept from the map: class 8, but in no route
        Builder bytes = expectedHeader();
        bytes.record('W', expectedWaypoint("Museum", 8, 0, 48.1, 11.5, null, null, null, null));
        List<GpxRoute> routes = read(end(bytes));
        assertEquals(1, routes.size());
        assertEquals(Waypoints, routes.get(0).getCharacteristics());
        assertEquals("Museum", routes.get(0).getPosition(0).getDescription());
    }

    @Test
    public void testWritesTheUniqueNamesIntoRoutes() throws IOException {
        GpxPosition start = new GpxPosition(10.0, 51.0, null, null, null, "Start");
        GpxPosition first = new GpxPosition(10.5, 51.5, null, null, null, "Kreuzung");
        GpxPosition second = new GpxPosition(11.0, 52.0, null, null, null, "Kreuzung");
        GpxPosition end = new GpxPosition(11.5, 52.5, null, null, null, "Ziel");
        byte[] bytes = write(route("Tour", start, first, second, end));

        List<GpxRoute> routes = read(bytes);
        assertEquals(1, routes.size());
        GpxRoute tour = routes.get(0);
        assertEquals(Route, tour.getCharacteristics());
        assertEquals(4, tour.getPositionCount());
        assertEquals("Kreuzung", tour.getPosition(1).getDescription());
        assertEquals(51.5, tour.getPosition(1).getLatitude(), 0.0000001);
        assertEquals("Kreuzung.1", tour.getPosition(2).getDescription());
        assertEquals(52.0, tour.getPosition(2).getLatitude(), 0.0000001);
        assertEquals(11.0, tour.getPosition(2).getLongitude(), 0.0000001);
    }

    @Test
    public void testWritesTheUniqueNameOfARoutePointSharingTheNameOfAWaypoint() throws IOException {
        List<GpxRoute> routes = new ArrayList<>();
        routes.add(new GpxRoute(new Gpx10Format(), Waypoints, null, null, new ArrayList<>(asList(
                new GpxPosition(1.0, 1.0, null, null, null, "Shared")))));
        routes.add(route("Tour", new GpxPosition(10.0, 51.0, null, null, null, "Start"),
                new GpxPosition(10.5, 51.5, null, null, null, "Shared")));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(routes, out);

        List<GpxRoute> read = read(out.toByteArray());
        assertEquals(2, read.size());
        GpxRoute tour = read.get(1);
        assertEquals(2, tour.getPositionCount());
        assertEquals("Shared.1", tour.getPosition(1).getDescription());
        assertEquals(51.5, tour.getPosition(1).getLatitude(), 0.0000001);
        assertEquals(10.5, tour.getPosition(1).getLongitude(), 0.0000001);
    }

    @Test
    public void testWritesRoundedSemicircles() throws IOException {
        Random random = new Random(20261127L);
        List<GpxPosition> positions = new ArrayList<>();
        for (int i = 0; i < 20000; i++) {
            double latitude = (random.nextInt(1800000001) - 900000000) / 1.0e7;
            double longitude = (random.nextLong(3600000000L) - 1800000000L) / 1.0e7;
            positions.add(new GpxPosition(longitude, latitude, null, null, null, "P" + i));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(asList(new GpxRoute(new Gpx10Format(), Waypoints, null, null, positions)), out);

        List<GpxPosition> read = read(out.toByteArray()).get(0).getPositions();
        assertEquals(positions.size(), read.size());
        for (int i = 0; i < positions.size(); i++) {
            assertEquals(positions.get(i).getLatitude(), roundTo7(read.get(i).getLatitude()), "latitude " + i);
            assertEquals(positions.get(i).getLongitude(), roundTo7(read.get(i).getLongitude()), "longitude " + i);
        }
    }

    private static double roundTo7(double value) {
        return new BigDecimal(value).setScale(7, RoundingMode.HALF_UP).doubleValue();
    }

    @Test
    public void testWritesTheDatelineAsPlus180() throws IOException {
        GpxPosition east = new GpxPosition(180.0, 10.0, null, null, null, "East");
        GpxPosition west = new GpxPosition(-180.0, -10.0, null, null, null, "West");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(asList(new GpxRoute(new Gpx10Format(), Waypoints, null, null, new ArrayList<>(asList(east, west)))), out);

        Builder expected = expectedHeader();
        expected.record('W', expectedWaypoint("East", 0, 1, 10.0, 180.0, null, "East", null, null));
        expected.record('W', expectedWaypoint("West", 0, 1, -10.0, -180.0, null, "West", null, null));
        byte[] bytes = out.toByteArray();
        assertArrayEquals(end(expected), bytes);

        List<GpxPosition> read = read(bytes).get(0).getPositions();
        assertEquals(180.0, read.get(0).getLongitude(), 0.0000001);
        assertEquals(-180.0, read.get(1).getLongitude(), 0.0000001);
    }

    @Test
    public void testWritesPositionsAndElevationsWithoutDisplayRounding() throws IOException {
        GpxPosition precise = new GpxPosition(11.123456789, 48.987654321, 512.3456, null, null, "Precise");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(asList(new GpxRoute(new Gpx10Format(), Waypoints, null, null, new ArrayList<>(asList(precise)))), out);

        Builder expected = expectedHeader();
        expected.record('W', expectedWaypoint("Precise", 0, 1, 48.987654321, 11.123456789, 512.3456, "Precise", null, null));
        assertArrayEquals(end(expected), out.toByteArray());
    }

    private static GpxRoute largeRoute(int count) {
        List<GpxPosition> positions = new ArrayList<>();
        for (int i = 0; i < count; i++)
            positions.add(new GpxPosition(8.0 + i / 100000.0, 47.0 + i / 100000.0, null, null, null, "P" + (i % 100)));
        return route("Large", positions.toArray(new GpxPosition[0]));
    }

    private interface Timed {
        void run() throws IOException;
    }

    // the fastest of a few runs, measured as this thread's own CPU time: a build that runs modules in parallel
    // (-T 1C) or compacts (a GC STW pause suspends every thread) steals wall-clock time without this thread ever
    // running, which inflated the ratio below on a shared runner even at the fastest of several wall-clock runs.
    // Windows quantizes GetThreadTimes (what the JVM reports as thread CPU time) to ~15.6 ms ticks, so a single
    // call that finishes well under one tick is reported as 0 ns; a fixed batch size assumed a per-call cost that
    // does not hold for every size and runner, and still rounded to 0 ns when the assumption was too slow (#593).
    // Doubling the batch until its own measured window clears MINIMUM_MEASURED_NANOS keeps the per-call average
    // meaningful regardless of how fast the call or the runner turns out to be. A single probe that clears the
    // threshold is not trusted on its own: JIT (de)optimization, class loading or a safepoint on this thread can
    // make one calibration window slow enough to clear it at a repeats count that is far too small once the call
    // reaches steady-state speed, so the candidate repeats must clear the threshold twice in a row before it is
    // accepted (#602).
    private static final long MINIMUM_MEASURED_NANOS = 50_000_000L; // a few 15.6 ms Windows ticks of margin

    private static long measureCpuNanos(ThreadMXBean threadMXBean, Timed timed, int repeats) throws IOException {
        long start = threadMXBean.getCurrentThreadCpuTime();
        for (int j = 0; j < repeats; j++)
            timed.run();
        return threadMXBean.getCurrentThreadCpuTime() - start;
    }

    private static long fastest(Timed timed) throws IOException {
        ThreadMXBean threadMXBean = ManagementFactory.getThreadMXBean();
        // getCurrentThreadCpuTime() returns -1 when per-thread CPU time measurement is unsupported or
        // disabled; elapsed would then always read as 0, doubling repeats to the 1<<20 cap every call
        // instead of calibrating. Skip calibration and measure a single, unbatched call in that case.
        boolean cpuTimeAvailable = threadMXBean.isCurrentThreadCpuTimeSupported() && threadMXBean.isThreadCpuTimeEnabled();

        int repeats = 1;
        while (cpuTimeAvailable) {
            if (repeats >= 1 << 20)
                break;
            long elapsed = measureCpuNanos(threadMXBean, timed, repeats);
            if (elapsed >= MINIMUM_MEASURED_NANOS && measureCpuNanos(threadMXBean, timed, repeats) >= MINIMUM_MEASURED_NANOS)
                break;
            repeats *= 2;
        }

        long fastest = Long.MAX_VALUE;
        for (int i = 0; i < 5; i++)
            fastest = Math.min(fastest, measureCpuNanos(threadMXBean, timed, repeats) / repeats);
        return fastest;
    }

    @Test
    public void testWritesAndReadsLargeRoutes() throws IOException {
        List<GpxRoute> routes = read(write(largeRoute(40000)));

        assertEquals(1, routes.size());
        GpxRoute large = routes.get(0);
        assertEquals(40000, large.getPositionCount());
        assertEquals(47.39999, large.getPosition(39999).getLatitude(), 0.0000001);
    }

    @Test
    public void testWritesAndReadsLargeRoutesInLinearTime() throws IOException {
        // four times the positions take about four times as long with the hashed lookups and
        // sixteen times with the old quadratic ones (16 s to write and 3 s to read 40000 positions);
        // comparing the two sizes instead of a wall clock budget does not depend on the runner's speed.
        // fastest() measures this thread's CPU time rather than wall-clock time, so neither a GC STW
        // pause (observed 10.67x write with wall-clock timing on a shared runner) nor a sibling Maven
        // module's build stealing the CPU (-T 1C runs modules in parallel; observed 17.64x) land on top
        // of the real, linear scaling; stay well under the quadratic figures (22x write, 14x read) while
        // giving remaining scheduler jitter headroom
        GpxRoute small = largeRoute(10000), big = largeRoute(40000);
        byte[] smallBytes = write(small), bigBytes = write(big);
        read(smallBytes);
        read(bigBytes);

        // fastest() calibrates its own batch size per call, so a size that finishes fast enough to round down
        // to 0 ns of measured CPU time unbatched (see fastest()) still gets a meaningful per-call average
        long smallWrite = fastest(() -> write(small)), bigWrite = fastest(() -> write(big));
        long smallRead = fastest(() -> read(smallBytes)), bigRead = fastest(() -> read(bigBytes));

        assertTrue(bigWrite < 12 * smallWrite, "write took " + bigWrite / 1000000 + " ms for 40000 positions, " + smallWrite / 1000000 + " ms for 10000");
        assertTrue(bigRead < 12 * smallRead, "read took " + bigRead / 1000000 + " ms for 40000 positions, " + smallRead / 1000000 + " ms for 10000");
    }

    // helpers


    @Test
    public void testShortNames() {
        GarminMapSource6Format.ShortNames shortNames = new GarminMapSource6Format.ShortNames("WPT");
        assertEquals("A", shortNames.mkshort("A"));
        assertEquals("a.1", shortNames.mkshort("a"));
        assertEquals("A.2", shortNames.mkshort("A"));
        assertEquals("Walk one", shortNames.mkshort("Walk one"));
        assertEquals("Camp Seven", shortNames.mkshort("Camp Seven"));
        assertEquals("Tab", shortNames.mkshort("\tTab\r\n"));
        assertEquals("WPT", shortNames.mkshort(" "));
        assertEquals("WPT.1", shortNames.mkshort(""));
        assertEquals("Ünïcödé", shortNames.mkshort("Ünïcödé"));
        assertEquals("ÜNÏCÖDÉ", shortNames.mkshort("ÜNÏCÖDÉ"));
        String longName = "x".repeat(1100);
        assertEquals(1024, shortNames.mkshort(longName).length());
    }

    @Test
    public void testDetectionGuard() {
        assertTrue(GarminMapSource6Format.isGdb("MsRcf\0".getBytes(ISO_8859_1)));
        assertTrue(!GarminMapSource6Format.isGdb("MsRcf".getBytes(ISO_8859_1)));
        assertTrue(!GarminMapSource6Format.isGdb("MsRcfX".getBytes(ISO_8859_1)));
    }

    @Test
    public void testSynthesizedNamesHaveLatinDigitsInEveryLocale() throws Throwable {
        // String.format() writes Arabic digits here, which a file in an 8 bit code page turns into question marks
        runInLocale(Locale.forLanguageTag("ar-EG"), () -> {
            testReadsLatin1InVersion2();
            testWritesUnnamedPositionsAsHiddenRouteWaypoints();
        });
    }

    private static void assertRoute(GpxRoute route, Object[]... expected) {
        assertEquals(Route, route.getCharacteristics());
        assertEquals(expected.length, route.getPositionCount());
        for (int i = 0; i < expected.length; i++) {
            GpxPosition position = route.getPosition(i);
            assertEquals(expected[i][0], position.getDescription(), "position " + i);
            assertEquals((double) expected[i][1], position.getLatitude(), 0.0000001, "position " + i);
            assertEquals((double) expected[i][2], position.getLongitude(), 0.0000001, "position " + i);
        }
    }

    // a route point as GPSBabel writes it: a link from its own position to the next one, none for the last one
    private static void routePoints(Builder route, Object[]... points) {
        for (int i = 0; i < points.length; i++)
            routePoint(route, 3, (String) points[i][0], 0, i == points.length - 1 ? new double[][]{} : new double[][]{
                    {(double) points[i][1], (double) points[i][2]}, {(double) points[i + 1][1], (double) points[i + 1][2]}});
    }

    @Test
    public void testReadsRoutesWithRepeatedPlainNamesOfGpsBabel() throws IOException {
        Builder file = header(3);
        file.record('W', waypoint(3, "Dup", 0, 50.0, 10.0, null, "first", "", null));
        file.record('W', waypoint(3, "X", 0, 51.0, 11.0, null, null, "", null));
        file.record('W', waypoint(3, "Dup.1", 0, 52.0, 12.0, 77.0, "second", "", T1));
        file.record('W', waypoint(3, "Y", 0, 53.0, 13.0, null, null, "", null));
        file.record('W', waypoint(3, "Dup.2", 0, 54.0, 14.0, null, "third", "", null));
        Builder route = new Builder(3).str("R").bytes(0).bytes(1).i32(5);
        routePoints(route, new Object[]{"Dup", 50.0, 10.0}, new Object[]{"X", 51.0, 11.0}, new Object[]{"Dup", 52.0, 12.0},
                new Object[]{"Y", 53.0, 13.0}, new Object[]{"Dup", 54.0, 14.0});
        file.record('R', route.i32(0).i32(14).bytes(0).str(""));

        List<GpxRoute> routes = read(end(file));
        assertEquals(2, routes.size());
        assertEquals(5, routes.get(0).getPositionCount());
        assertRoute(routes.get(1), new Object[]{"Dup; first", 50.0, 10.0}, new Object[]{"X", 51.0, 11.0},
                new Object[]{"Dup; second", 52.0, 12.0}, new Object[]{"Y", 53.0, 13.0}, new Object[]{"Dup; third", 54.0, 14.0});
        assertEquals(77.0, routes.get(1).getPosition(2).getElevation(), 0.0);
        assertEquals(T1 * 1000, routes.get(1).getPosition(2).getTime().getTimeInMillis());
    }

    @Test
    public void testReadsTheLastRoutePointWithoutWaypointFromThePreviousLink() throws IOException {
        // GPSBabel writes Camp 7 into the waypoint record and Camp Seven into the route record
        Builder file = header(3);
        file.record('W', waypoint(3, "Camp 6", 0, 50.0, 10.0, null, null, "", null));
        file.record('W', waypoint(3, "Camp 7", 0, 51.0, 11.0, null, null, "", null));
        Builder route = new Builder(3).str("R").bytes(0).bytes(1).i32(2);
        routePoints(route, new Object[]{"Camp Six", 50.0, 10.0}, new Object[]{"Camp Seven", 51.0, 11.0});
        file.record('R', route.i32(0).i32(14).bytes(0).str(""));
        assertRoute(read(end(file)).get(1), new Object[]{"Camp Six", 50.0, 10.0}, new Object[]{"Camp Seven", 51.0, 11.0});
    }

    @Test
    public void testTheLastRoutePointIsTheWaypointAwayFromTheRoad() throws IOException {
        // the links of a calculated route follow the road and need not end at the waypoint
        Builder file = header(3);
        file.record('W', waypoint(3, "Start", 0, 50.0, 10.0, null, null, "", null));
        file.record('W', waypoint(3, "Hut", 0, 51.0, 11.0, null, null, "", null));
        Builder route = new Builder(3).str("R").bytes(0).bytes(1).i32(2);
        routePoints(route, new Object[]{"Start", 50.0, 10.0}, new Object[]{"Hut", 51.01, 11.0});
        file.record('R', route.i32(0).i32(14).bytes(0).str(""));
        assertRoute(read(end(file)).get(1), new Object[]{"Start", 50.0, 10.0}, new Object[]{"Hut", 51.0, 11.0});
    }

    @Test
    public void testNamesThatDifferInTheCaseOfAnUmlautKeepTheirPositions() throws IOException {
        List<GpxRoute> routes = read(write(route("Tour", new GpxPosition(10.0, 50.0, null, null, null, "Übergang"),
                new GpxPosition(11.0, 51.0, null, null, null, "Mitte"), new GpxPosition(12.0, 52.0, null, null, null, "übergang"))));
        assertRoute(routes.get(0), new Object[]{"Übergang", 50.0, 10.0}, new Object[]{"Mitte", 51.0, 11.0}, new Object[]{"übergang", 52.0, 12.0});

        // without a link that ends at the last point only its name tells its waypoint
        Builder file = header(3);
        file.record('W', waypoint(3, "Übergang", 0, 50.0, 10.0, null, null, "", null));
        file.record('W', waypoint(3, "übergang", 0, 52.0, 12.0, null, null, "", null));
        Builder route = new Builder(3).str("R").bytes(0).bytes(1).i32(2);
        routePoint(route, 3, "Übergang", 0, new double[][]{});
        routePoint(route, 3, "übergang", 0, new double[][]{});
        file.record('R', route.i32(0).i32(14).bytes(0).str(""));
        assertRoute(read(end(file)).get(1), new Object[]{"Übergang", 50.0, 10.0}, new Object[]{"übergang", 52.0, 12.0});
    }
}
