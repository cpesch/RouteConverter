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
import slash.navigation.base.BaseRoute;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.NavigationFormatRegistry;
import slash.navigation.base.ParserResult;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.common.NavigationPosition;
import slash.navigation.gpx.GpxRoute;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.List;

import static java.nio.ByteOrder.LITTLE_ENDIAN;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.base.NavigationTestCase.SAMPLE_PATH;
import static slash.navigation.base.NavigationTestCase.TEST_PATH;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;

/**
 * Compares the reading of GPS TrackMaker sample files with expected values and what is written for the
 * sample of GPSBabel with that sample. The comparison with GPSBabel 1.5.4 is done by
 * {@code BabelGoldenReadIT} and {@code BabelGoldenWriteIT}.
 *
 * @author Christian Pesch
 */
public class GpsTrackMakerFormatIT {
    private final NavigationFormatParser parser = new NavigationFormatParser(new NavigationFormatRegistry());

    private List<BaseRoute<?, ?>> read(File file) throws IOException {
        ParserResult result = parser.read(file);
        assertTrue(result.isSuccessful(), "Cannot read " + file);
        assertEquals(GpsTrackMakerFormat.class, result.getFormat().getClass(), "Cannot read as .gtm " + file);
        return result.getAllRoutes();
    }

    private static List<RouteCharacteristics> characteristics(List<BaseRoute<?, ?>> routes) {
        return routes.stream().map(BaseRoute::getCharacteristics).toList();
    }

    private static List<Integer> positionCounts(List<BaseRoute<?, ?>> routes) {
        return routes.stream().map(BaseRoute::getPositionCount).toList();
    }

    @Test
    public void readsTestFile() throws IOException {
        List<BaseRoute<?, ?>> routes = read(new File(TEST_PATH + "from.gtm"));

        assertEquals(asList(Waypoints, Route, Track, Track), characteristics(routes));
        assertEquals(asList(3, 3, 3, 2), positionCounts(routes));
        assertEquals("Nordroute", routes.get(1).getName());
        assertEquals("Morgenrunde", routes.get(2).getName());
        assertEquals("Abendrunde", routes.get(3).getName());

        NavigationPosition waypoint = routes.get(0).getPositions().get(0);
        assertEquals(9.9936, waypoint.getLongitude(), 0.000001);
        assertEquals(53.5507, waypoint.getLatitude(), 0.000001);
        assertEquals(12.5, waypoint.getElevation(), 0.0001);
        assertEquals(CompactCalendar.fromMillis(1589703300000L), waypoint.getTime());
        assertEquals("Rathaus am Markt", waypoint.getDescription());
        NavigationPosition untimed = routes.get(0).getPositions().get(2);
        assertNull(untimed.getTime());
        assertNull(untimed.getElevation());
        assertEquals("Brunnen ohne H\u00f6he", untimed.getDescription());
        assertEquals("Start der Route", routes.get(1).getPositions().get(0).getDescription());
    }

    private static void assertSampleOfGpsBabel(List<BaseRoute<?, ?>> routes) {
        assertEquals(13, routes.size());
        assertEquals(Waypoints, routes.get(0).getCharacteristics());
        assertEquals(9, routes.get(0).getPositionCount());
        assertEquals(Route, routes.get(1).getCharacteristics());
        assertEquals(199, routes.get(1).getPositionCount());
        assertEquals("NARVA-Leipzig", routes.get(1).getName());
        List<BaseRoute<?, ?>> tracks = routes.subList(2, routes.size());
        assertTrue(tracks.stream().allMatch(route -> route.getCharacteristics() == Track));
        assertEquals(3100, tracks.stream().mapToInt(BaseRoute::getPositionCount).sum());
        assertEquals("ACTIVE LOG 010", tracks.get(10).getName());
    }

    @Test
    public void readsSampleOfGpsBabel() throws IOException {
        assertSampleOfGpsBabel(read(new File(SAMPLE_PATH + "gpsbabel-sample.gtm")));
    }

    @Test
    public void readsCompressedSampleOfGpsBabel() throws IOException {
        assertSampleOfGpsBabel(read(new File(SAMPLE_PATH + "gpsbabel-sample.gtm.gz")));
    }

    // what is written for the file: icons are not kept, and a route point without description gets its name
    private static byte[] expectedRewrite(byte[] original) {
        ByteBuffer in = ByteBuffer.wrap(original).order(LITTLE_ENDIAN);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int waypointStyles = in.getInt(27);
        int waypoints = in.getInt(35);
        int trackPoints = in.getInt(39);
        int routePoints = in.getInt(43);
        int trackStyles = in.getInt(67);
        copy(in, out, 99);
        for (int i = 0; i < 4; i++)
            copyString(in, out);
        copy(in, out, 58);
        for (int i = 0; i < waypoints; i++) {
            copy(in, out, 26);
            copyString(in, out);
            clear(in, out, 2); // icon
            copy(in, out, 13);
        }
        for (int i = 0; i < waypointStyles; i++) {
            copy(in, out, 4);
            copyString(in, out);
            copy(in, out, 24);
        }
        copy(in, out, trackPoints * 25);
        for (int i = 0; i < trackStyles; i++) {
            copyString(in, out);
            copy(in, out, 12);
        }
        for (int i = 0; i < routePoints; i++) {
            copy(in, out, 16);
            byte[] name = copy(in, out, 10);
            int length = in.getShort();
            byte[] description = new byte[length];
            in.get(description);
            if (length == 0)
                description = new String(name, ISO_8859_1).trim().getBytes(ISO_8859_1);
            out.write(description.length);
            out.write(description.length >> 8);
            out.writeBytes(description);
            copyString(in, out);
            clear(in, out, 2); // icon
            copy(in, out, 14);
        }
        assertEquals(0, in.remaining());
        return out.toByteArray();
    }

    private static byte[] copy(ByteBuffer in, ByteArrayOutputStream out, int length) {
        byte[] bytes = new byte[length];
        in.get(bytes);
        out.writeBytes(bytes);
        return bytes;
    }

    private static void copyString(ByteBuffer in, ByteArrayOutputStream out) {
        int length = in.getShort(in.position());
        copy(in, out, 2 + length);
    }

    private static void clear(ByteBuffer in, ByteArrayOutputStream out, int length) {
        in.position(in.position() + length);
        out.writeBytes(new byte[length]);
    }

    @Test
    public void writesSampleOfGpsBabelByteForByte() throws IOException {
        byte[] original = Files.readAllBytes(new File(SAMPLE_PATH + "gpsbabel-sample.gtm").toPath());
        GpsTrackMakerFormat format = new GpsTrackMakerFormat();
        List<GpxRoute> routes = format.readRoutes(new ByteArrayInputStream(original));

        ByteArrayOutputStream written = new ByteArrayOutputStream();
        format.write(routes, written);

        assertArrayEquals(expectedRewrite(original), written.toByteArray());
    }
}
