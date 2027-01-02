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
import slash.common.type.CompactCalendar;
import slash.navigation.base.AllNavigationFormatRegistry;
import slash.navigation.base.NavigationFormat;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.NavigationFormatRegistry;
import slash.navigation.base.ParserContext;
import slash.navigation.base.ParserContextImpl;
import slash.navigation.base.ParserResult;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.base.UnreadableFileException;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.base.NavigationTestCase.TEST_PATH;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;

class GarminTxtFormatTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-02T12:00:00Z"), BERLIN);
    private final GarminTxtFormat format = new GarminTxtFormat(CLOCK);

    private static final String WAYPOINT_HEADER = "Header\tName\tDescription\tType\tPosition\tAltitude\tDate Modified";

    private static long millis(int year, int month, int day, int hour, int minute, int second) {
        return LocalDateTime.of(year, month, day, hour, minute, second).atZone(BERLIN).toInstant().toEpochMilli();
    }

    private static String file(String grid, String datum, String... lines) {
        return "Grid\t" + grid + "\r\nDatum\t" + datum + "\r\n\r\n" + String.join("\r\n", lines) + "\r\n";
    }

    private static String dmm(String... lines) {
        return file("Lat/Lon hddd°mm.mmm'", "WGS 84", lines);
    }

    private static String waypoint(String name, String position, String altitude, String date) {
        return "Waypoint\t" + name + "\t\tUser Waypoint\t" + position + "\t" + altitude + "\t" + date;
    }

    private List<GpxRoute> read(byte[] bytes) throws IOException {
        ParserContext<GpxRoute> context = new ParserContextImpl<>();
        format.read(new ByteArrayInputStream(bytes), context);
        return context.getRoutes();
    }

    private List<GpxRoute> read(String content) throws IOException {
        return read(content.getBytes("windows-1252"));
    }

    private GpxPosition single(String content) throws IOException {
        List<GpxRoute> routes = read(content);
        assertEquals(1, routes.size());
        assertEquals(1, routes.get(0).getPositionCount());
        return routes.get(0).getPositions().get(0);
    }

    private GpxPosition single(String position, String altitude, String date) throws IOException {
        return single(dmm(WAYPOINT_HEADER, waypoint("A", position, altitude, date)));
    }

    private static final String POSITION = "N50 30.00000 E12 06.00000";

    private static void assertPosition(double latitude, double longitude, double tolerance, GpxPosition position) {
        assertEquals(latitude, position.getLatitude(), tolerance);
        assertEquals(longitude, position.getLongitude(), tolerance);
    }

    @Test
    void readsTheSampleFile() throws IOException {
        List<GpxRoute> routes = read(Files.readAllBytes(new File(TEST_PATH + "from-garmin.txt").toPath()));

        assertEquals(asList(Waypoints, Route, Track), routes.stream().map(GpxRoute::getCharacteristics).toList());
        GpxRoute waypoints = routes.get(0);
        assertEquals(3, waypoints.getPositionCount());
        GpxPosition first = waypoints.getPositions().get(0);
        assertPosition(50 + 20.12345 / 60, 12 + 5.54321 / 60, 1e-9, first);
        assertEquals("Bridge; Old stone bridge", first.getDescription());
        assertEquals(412.0, first.getElevation());
        assertEquals(millis(2026, 5, 14, 10, 15, 0), first.getTime().getTimeInMillis());
        assertEquals("Mühle; Water mill", waypoints.getPositions().get(2).getDescription());
        assertNull(waypoints.getPositions().get(2).getTime());

        assertEquals("Valley tour", routes.get(1).getName());
        assertEquals(asList("Bridge; Old stone bridge", "Castle", "Mühle; Water mill"),
                routes.get(1).getPositions().stream().map(GpxPosition::getDescription).toList());

        GpxRoute track = routes.get(2);
        assertEquals("Morning walk", track.getName());
        assertEquals(3, track.getPositionCount());
        assertNull(track.getPositions().get(0).getSpeed());
        assertEquals(4.7, track.getPositions().get(1).getSpeed(), 1e-9);
        assertEquals(18.0, track.getPositions().get(1).getHeading());
        assertEquals(402.0, track.getPositions().get(1).getElevation());
        assertEquals(millis(2026, 5, 14, 9, 1, 0), track.getPositions().get(1).getTime().getTimeInMillis());
    }

    @Test
    void bindsTheColumnsByNameInAnyOrderAndCase() throws IOException {
        GpxPosition position = single(dmm("Header\tdate modified\tUnknown Column\tPOSITION\tName",
                "Waypoint\t14/05/2026 10:15:00\twhatever\t" + POSITION + "\tA"));

        assertEquals("A", position.getDescription());
        assertPosition(50.5, 12.1, 1e-9, position);
        assertEquals(millis(2026, 5, 14, 10, 15, 0), position.getTime().getTimeInMillis());
    }

    @Test
    void readsDecimalDegreesAndSeconds() throws IOException {
        assertPosition(-50.4926, -12.10543, 1e-9, single(file("Lat/Lon hddd.ddddd°", "WGS 84", WAYPOINT_HEADER,
                waypoint("A", "S50.49260 W12.10543", "", ""))));
        assertPosition(50 + 29 / 60.0 + 33.4 / 3600, 12 + 6 / 60.0 + 19.0 / 3600, 1e-9,
                single(file("Lat/Lon hddd°mm'ss.s\"", "WGS 84", WAYPOINT_HEADER,
                        waypoint("A", "N50 29 33.4 E12 6 19.0", "", ""))));
    }

    @Test
    void convertsOtherDatumsToWgs84() throws IOException {
        GpxPosition position = single(file("Lat/Lon hddd.ddddd°", "European 1950", WAYPOINT_HEADER,
                waypoint("A", "N48.0 E11.0", "", "")));

        assertPosition(47.999154, 10.998960, 5e-6, position);
    }

    @Test
    void knowsTheDatumNamesOfMapSource() throws IOException {
        for (String datum : new String[]{"Ord Srvy Grt Britn", "NAD27 Canada", "Geodetic Datum '49", "NAD83", "WGS 84"})
            assertNotNull(single(file("Lat/Lon hddd.ddddd°", datum, WAYPOINT_HEADER,
                    waypoint("A", "N48.0 E11.0", "", ""))), datum);
    }

    @Test
    void readsTheBritishNationalGrid() throws IOException {
        GpxPosition position = single(file("British National Grid", "Ord Srvy Grt Britn", WAYPOINT_HEADER,
                waypoint("A", "SE 22298 12879", "", "")));

        assertPosition(53.611991, -1.664442, 2e-5, position);
    }

    @Test
    void readsTheSwissGrid() throws IOException {
        GpxPosition position = single(file("Swiss grid", "WGS 84", WAYPOINT_HEADER,
                waypoint("A", "602031 191775", "", "")));

        assertPosition(46.877095, 7.465273, 5e-5, position);
    }

    @Test
    void readsUtm() throws IOException {
        GpxPosition position = single(file("UTM", "WGS 84", WAYPOINT_HEADER,
                waypoint("A", "33 U 500000 5000000", "", "")));

        assertEquals(15.0, position.getLongitude(), 1e-9);
        assertEquals(45.1535, position.getLatitude(), 1e-3);
    }

    @Test
    void readsDistancesInFeetAndMiles() throws IOException {
        assertEquals(30.48, single(POSITION, "100 ft", "").getElevation(), 1e-9);
        assertEquals(30.48, single(POSITION, "100 feet", "").getElevation(), 1e-9);
        assertEquals(1609.344, single(POSITION, "1 mi", "").getElevation(), 1e-9);
        assertEquals(2500.0, single(POSITION, "2.5 km", "").getElevation(), 1e-9);
        assertNull(single(POSITION, "1.0e25 m", "").getElevation());
        assertNull(single(POSITION, "-99999999 m", "").getElevation());
        assertNull(single(POSITION, "3 parsec", "").getElevation());
    }

    private Double speed(String speed) throws IOException {
        List<GpxRoute> routes = read(dmm("Header\tPosition\tTime\tTemperature\tLeg Speed\tLeg Course",
                "Trackpoint\t" + POSITION + "\t\t70 F\t" + speed + "\t221° true"));
        GpxPosition position = routes.get(0).getPositions().get(0);
        assertEquals(221.0, position.getHeading());
        return position.getSpeed();
    }

    @Test
    void readsSpeedsAsKilometersPerHour() throws IOException {
        assertEquals(36.0, speed("10 m/s"), 1e-9);
        assertEquals(10.0, speed("10 kph"), 1e-9);
        assertEquals(16.09344, speed("10 mph"), 1e-9);
        assertEquals(18.52, speed("10 kt"), 1e-9);
        assertNull(speed("10 furlongs"));
    }

    private static final String COMMA_POSITION = "N50 30,00000 E12 06,00000";

    @Test
    void acceptsDecimalCommas() throws IOException {
        GpxPosition position = single(COMMA_POSITION, "412,5 m", "");

        assertPosition(50.5, 12.1, 1e-9, position);
        assertEquals(412.5, position.getElevation());
        assertPosition(50.4926, 12.10543, 1e-9, single(file("Lat/Lon hddd,ddddd°", "WGS 84", WAYPOINT_HEADER,
                waypoint("A", "N50,49260 E12,10543", "", ""))));
    }

    @Test
    void tellsGroupedThousandsFromDecimalsByTheSeparatorOfThePositions() throws IOException {
        assertEquals(1234.0, single(COMMA_POSITION, "1.234 m", "").getElevation());
        assertEquals(1.234, single(COMMA_POSITION, "1,234 m", "").getElevation());
        assertEquals(1234.0, single(POSITION, "1,234 m", "").getElevation());
        assertEquals(1.234, single(POSITION, "1.234 m", "").getElevation());
        assertEquals(1234.5, single(POSITION, "1,234.5 m", "").getElevation());
        assertEquals(1234.5, single(COMMA_POSITION, "1.234,5 m", "").getElevation());
        assertEquals(1234567.0, single(POSITION, "1,234,567 m", "").getElevation());
        assertEquals(0.123, single(POSITION, "0,123 m", "").getElevation());
        assertEquals(12.5, single(POSITION, "12,5 m", "").getElevation());
    }

    private long time(String date) throws IOException {
        CompactCalendar time = single(POSITION, "", date).getTime();
        return time == null ? -1 : time.getTimeInMillis();
    }

    @Test
    void readsTheDatesOfDifferentLocales() throws IOException {
        long expected = millis(2026, 5, 14, 15, 4, 5);
        for (String date : new String[]{"14/05/2026 15:04:05", "14.05.2026 15:04:05", "14-05-2026 15:04:05",
                "14.05.26 15:04:05", "5/14/2026 3:04:05 PM", "05/14/26 03:04:05 p.m.", "2026-05-14 15:04:05",
                "2026/05/14 15:04:05", "2026-05-14T15:04:05", "14/05/2026 15:04:05 "})
            assertEquals(expected, time(date), date);
        assertEquals(millis(2026, 5, 14, 15, 4, 0), time("14.05.2026 15:04"));
        assertEquals(millis(2026, 5, 14, 0, 0, 0), time("14.05.2026"));
        assertEquals(millis(2026, 5, 14, 0, 30, 0), time("5/14/2026 12:30 AM"));
        assertEquals(millis(2026, 5, 14, 12, 30, 0), time("5/14/2026 12:30 PM"));
    }

    @Test
    void readsAmbiguousDatesAsDayFirst() throws IOException {
        assertEquals(millis(2026, 5, 4, 0, 0, 0), time("04/05/2026"));
    }

    private List<Long> waypointTimes(String... dates) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(WAYPOINT_HEADER);
        for (String date : dates)
            lines.add(waypoint("A", POSITION, "", date));
        return read(dmm(lines.toArray(new String[0]))).get(0).getPositions().stream()
                .map(position -> position.getTime() == null ? -1L : position.getTime().getTimeInMillis()).toList();
    }

    @Test
    void decidesTheOrderOfDayAndMonthOnceForAllDatesOfTheFile() throws IOException {
        assertEquals(asList(millis(2026, 4, 5, 0, 0, 0), millis(2026, 5, 14, 0, 0, 0)),
                waypointTimes("04/05/2026", "05/14/2026"));
        // the date of a track header counts, too
        List<GpxRoute> routes = read(dmm("Header\tName\tStart Time", "Track\tT\t05/14/2026 09:00:00",
                "Header\tPosition\tTime", "Trackpoint\t" + POSITION + "\t04/05/2026 09:00:00"));
        assertEquals(millis(2026, 4, 5, 9, 0, 0), routes.get(0).getPositions().get(0).getTime().getTimeInMillis());
        // the more frequent one wins a contradiction
        assertEquals(millis(2026, 5, 4, 0, 0, 0),
                (long) waypointTimes("04/05/2026", "14/05/2026", "15/05/2026", "05/14/2026").get(0));
    }

    @Test
    void readsTwoDigitYearsAsThePastOrTheNextYear() throws IOException {
        assertEquals(millis(2028, 5, 14, 0, 0, 0), time("14/05/28"));
        assertEquals(millis(1929, 5, 14, 0, 0, 0), time("14/05/29"));
        assertEquals(millis(1999, 5, 14, 0, 0, 0), time("14/05/99"));
    }

    @Test
    void dropsImpossibleDates() throws IOException {
        for (String date : new String[]{"", "31/02/2026", "14/05/2026 25:00:00", "5/14/2026 13:00 PM",
                "30/12/1899", "gestern", "14.05/2026"})
            assertEquals(-1, time(date), date);
    }

    @Test
    void doesNotFailForLocalTimesThatDaylightSavingSkipsOrRepeats() throws IOException {
        assertEquals(Instant.parse("2026-03-29T01:30:00Z").toEpochMilli(), time("29/03/2026 02:30:00"));
        assertEquals(Instant.parse("2026-10-25T00:30:00Z").toEpochMilli(), time("25/10/2026 02:30:00"));
    }

    @Test
    void readsByteOrderMarksUtf8AndWindows1252() throws IOException {
        String content = dmm(WAYPOINT_HEADER, waypoint("Müller €", POSITION, "", ""));
        assertEquals("Müller €", read(("﻿" + content).getBytes(UTF_8)).get(0).getPositions().get(0).getDescription());
        assertEquals("Müller €", read(content.getBytes(UTF_8)).get(0).getPositions().get(0).getDescription());
        assertEquals("Müller €", read(content).get(0).getPositions().get(0).getDescription());
    }

    @Test
    void skipsSingleBadLinesAndDropsInvalidCoordinates() throws IOException {
        List<GpxRoute> routes = read(dmm(WAYPOINT_HEADER,
                waypoint("A", POSITION, "", ""),
                waypoint("B", "nonsense", "", ""),
                waypoint("C", "N95 00.000 E12 00.000", "", ""),
                waypoint("D", "N50 60.000 E12 00.000", "", ""),
                "Garbage\tx",
                "Map\tsomething",
                "Header\tName\tLength", "Route\tR",
                "Header\tWaypoint Name", "Route Waypoint\tA", "Route Waypoint\tB", "Route Waypoint\t",
                "Route Waypoint\tUnknown"));

        assertEquals(asList(Waypoints, Route), routes.stream().map(GpxRoute::getCharacteristics).toList());
        assertEquals(1, routes.get(0).getPositionCount());
        assertEquals(1, routes.get(1).getPositionCount());
    }

    private void assertUnreadable(String content, String reason) {
        UnreadableFileException e = assertThrows(UnreadableFileException.class, () -> read(content));
        assertTrue(e.getMessage().contains(reason), e.getMessage());
    }

    @Test
    void failsWithAReasonForAnUnreadableBody() {
        assertUnreadable(file("Irish grid", "WGS 84", WAYPOINT_HEADER), "grid: Irish grid");
        assertUnreadable(file("UTM", "Atlantis", WAYPOINT_HEADER), "datum: Atlantis");
        assertUnreadable(dmm(WAYPOINT_HEADER, waypoint("A", "x", "", "")), "no waypoint, route or track point");
        assertUnreadable(dmm(WAYPOINT_HEADER), "no waypoint, route or track point");
    }

    @Test
    void declinesOtherFiles() throws IOException {
        for (String content : new String[]{"", "\r\n\r\n", "Grid\r\n", "Grid\tx\r\nHeader\tName\r\n",
                "Grid\tx\r\nDatum\tWGS 84\r\n", "Hello\r\nGrid\tx\r\nDatum\ty\r\nHeader\tz\r\n",
                "Datum\tWGS 84\r\nGrid\tx\r\nHeader\tz\r\n", "name,lat,lon\r\n"})
            assertTrue(read(content) == null || read(content).isEmpty(), content);
    }

    @Test
    void neverThrowsAnUncheckedExceptionForGarbage() {
        Random random = new Random(1);
        String[] tokens = {"\t", "\r\n", " ", "Header", "Waypoint", "Trackpoint", "Route", "Route Waypoint", "Track",
                "Name", "Position", "Time", "Altitude", "Leg Speed", "N", "E", "5", "00", "99999999999999999999",
                ".", ",", "-", "/", ":", "e", "PM", "U", "SE", "m", "km", "°", " ", "￿", "é"};
        String[] grids = {"Lat/Lon hddd°mm.mmm'", "Lat/Lon hddd.ddddd°", "Lat/Lon hddd°mm'ss.s\"", "UTM",
                "Swiss grid", "British National Grid", "?"};
        for (int i = 0; i < 3000; i++) {
            StringBuilder body = new StringBuilder("Header\tName\tPosition\tTime\tAltitude\tDate Modified\r\n");
            for (int j = random.nextInt(60); j > 0; j--)
                body.append(tokens[random.nextInt(tokens.length)]);
            String content = file(grids[random.nextInt(grids.length)], "WGS 84", body.toString());
            try {
                read(content.getBytes(UTF_8));
            } catch (UnreadableFileException e) {
                assertNotNull(e.getMessage());
            } catch (IOException e) {
                throw new AssertionError(content, e);
            }
        }
    }

    // write

    private static GpxPosition position(double longitude, double latitude, String description) {
        return new GpxPosition(longitude, latitude, null, null, null, description);
    }

    private static GpxRoute route(RouteCharacteristics characteristics, String name, GpxPosition... positions) {
        return new GpxRoute(new Gpx10Format(), characteristics, name, null, new ArrayList<>(asList(positions)));
    }

    private byte[] write(GpxRoute... routes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(asList(routes), out);
        return out.toByteArray();
    }

    private String written(GpxRoute... routes) throws IOException {
        return new String(write(routes), "windows-1252");
    }

    @Test
    void roundtripsWaypointsRoutesAndTracks() throws IOException {
        GpxPosition waypoint = new GpxPosition(-11.123456789, -48.987654321, 12.0, null,
                CompactCalendar.fromMillis(millis(2026, 7, 1, 12, 0, 0)), "Home; Where I live");
        GpxPosition other = position(11.5, 48.5, "Über € Œ");
        byte[] bytes = write(
                route(Track, "Track 1", waypoint, position(2, 1, null)),
                route(Waypoints, null, waypoint, other),
                route(Route, "Route 1", waypoint, other, waypoint),
                route(Track, "Track 2", position(7, 6, null)));

        List<GpxRoute> routes = read(bytes);

        assertEquals(asList(Waypoints, Route, Track, Track), routes.stream().map(GpxRoute::getCharacteristics).toList());
        assertEquals(2, routes.get(0).getPositionCount());
        GpxPosition home = routes.get(0).getPositions().get(0);
        assertPosition(-48.987654321, -11.123456789, 1e-6, home);
        assertEquals(12.0, home.getElevation());
        assertEquals(waypoint.getTime().getTimeInMillis(), home.getTime().getTimeInMillis());
        assertEquals("Home; Where I live", home.getDescription());
        assertEquals("Über € Œ", routes.get(0).getPositions().get(1).getDescription());
        assertEquals("Route 1", routes.get(1).getName());
        assertEquals(asList("Home; Where I live", "Über € Œ", "Home; Where I live"),
                routes.get(1).getPositions().stream().map(GpxPosition::getDescription).toList());
        assertEquals("Track 1", routes.get(2).getName());
        assertNull(routes.get(2).getPositions().get(1).getTime());
        assertNull(routes.get(2).getPositions().get(1).getElevation());

        // reading and writing again does not duplicate the waypoints of the routes
        assertEquals(new String(bytes, "windows-1252").lines().filter(line -> line.startsWith("Waypoint\t")).count(),
                written(routes.toArray(new GpxRoute[0])).lines().filter(line -> line.startsWith("Waypoint\t")).count());
    }

    @Test
    void makesNamesUniqueInsteadOfDroppingPoints() throws IOException {
        List<GpxRoute> routes = read(write(
                route(Waypoints, null, position(1, 1, "Same"), position(2, 2, "same"), position(3, 3, "Same"),
                        position(3, 3, "Same"), position(4, 4, "Same.1"), position(5, 5, null)),
                route(Route, "R", position(9, 9, "SAME"), position(3, 3, "Same"))));

        assertEquals(7, routes.get(0).getPositionCount());
        assertEquals(7, routes.get(0).getPositions().stream()
                .map(p -> p.getDescription().toLowerCase()).distinct().count());
        assertPosition(9, 9, 1e-6, routes.get(1).getPositions().get(0));
        assertPosition(3, 3, 1e-6, routes.get(1).getPositions().get(1));
    }

    @Test
    void sortsTheWaypointsByNameAndReplacesControlCharacters() throws IOException {
        String text = written(route(Waypoints, null, position(1, 1, "b"), position(2, 2, "A\tx\r\ny")));

        assertTrue(text.indexOf("Waypoint\tA x y\t") < text.indexOf("Waypoint\tb\t"), text);
    }

    @Test
    void neverWritesSixtyMinutes() throws IOException {
        assertEquals("N51 00.00000 E13 00.00000", GarminTxtFormat.formatPosition(50.99999999, 12.999999999));
        assertEquals("S0 00.00001 E0 00.00000", GarminTxtFormat.formatPosition(-0.0000002, -0.00000001));
        assertEquals("N50 29.55619 E12 06.32585",
                GarminTxtFormat.formatPosition(50 + 29.556188732 / 60, 12 + 6.325848140 / 60));
    }

    @Test
    void doesNotWrapTheElapsedTimeAtADay() throws IOException {
        GpxPosition first = position(1, 1, null), last = position(1.1, 1, null);
        first.setTime(CompactCalendar.fromMillis(millis(2026, 7, 1, 12, 0, 0)));
        last.setTime(CompactCalendar.fromMillis(millis(2026, 7, 3, 13, 1, 2)));

        String text = written(route(Track, "T", first, last));

        assertTrue(text.contains("Track\tT\t01/07/2026 12:00:00 \t49:01:02\t"), text);
    }

    @Test
    void writesWindows1252WithTheColumnsOfGpsBabel() throws IOException {
        GpxPosition first = new GpxPosition(12.0, 50.0, 100.4, null,
                CompactCalendar.fromMillis(millis(2026, 7, 1, 12, 0, 0)), "Start; The start");
        GpxPosition last = new GpxPosition(12.0, 50.02, 100.0, null,
                CompactCalendar.fromMillis(millis(2026, 7, 1, 12, 30, 0)), "End");

        String text = written(route(Route, "R", first, last), route(Track, "T", first, last));

        assertTrue(text.startsWith("Grid\tLat/Lon hddd°mm.mmm'\r\nDatum\tWGS 84\r\n\r\nHeader\tName\t"), text);
        assertTrue(text.contains("Waypoint\tStart\tThe start\tUser Waypoint\tN50 00.00000 E12 00.00000\t100 m\t\t\t\t" +
                "Symbol & Name\tUnknown\tWaypoint\t\t\t\t\t01/07/2026 12:00:00 \t\t\r\n"), text);
        assertTrue(text.contains("Route\tR\t2.2 km\t0° true\t2 waypoints\t\r\n"), text);
        assertTrue(text.contains("Route Waypoint\tStart\t0 m\r\nRoute Waypoint\tEnd\t2.2 km\t2.2 km\t0° true\r\n"), text);
        assertTrue(text.contains("Track\tT\t01/07/2026 12:00:00 \t0:30:00\t2.2 km\t4 kph\t\r\n"), text);
        assertTrue(text.contains("\t2.2 km\t0:30:00\t4 kph\t0° true\r\n"), text);
    }

    @Test
    void skipsPositionsWithoutCoordinates() throws IOException {
        GpxPosition without = new GpxPosition((Double) null, null, null, null, null, "nowhere");

        String text = written(route(Waypoints, null, without, position(1, 1, "A")),
                route(Route, "Empty", without), route(Track, "Empty", without));

        assertFalse(text.contains("nowhere"));
        assertFalse(text.contains("Route"));
        assertFalse(text.contains("Track"));
    }

    @Test
    void writesAPartOfAList() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(route(Route, "R", position(1, 1, "A"), position(2, 2, "B"), position(3, 3, "C")), out, 1, 3);

        List<GpxRoute> routes = read(out.toByteArray());

        assertEquals(2, routes.get(1).getPositionCount());
    }

    @Test
    void isWrittenAndReadInTheZoneOfTheClock() throws IOException {
        GarminTxtFormat utc = new GarminTxtFormat(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        GpxPosition position = position(1, 1, "A");
        position.setTime(CompactCalendar.fromMillis(millis(2026, 7, 1, 12, 0, 0)));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        utc.write(asList(route(Waypoints, null, position)), out);

        assertTrue(out.toString("windows-1252").contains("01/07/2026 10:00:00 "));
    }

    // detection

    private static List<Class<?>> classes(List<NavigationFormat<slash.navigation.base.BaseRoute<?, ?>>> formats) {
        return formats.stream().<Class<?>>map(Object::getClass).toList();
    }

    private static ParserResult parse(byte[] content, String suffix) throws IOException {
        File file = File.createTempFile("garmin", suffix);
        try {
            Files.write(file.toPath(), content);
            return new NavigationFormatParser(new AllNavigationFormatRegistry()).read(file);
        } finally {
            Files.delete(file.toPath());
        }
    }

    @Test
    void isFoundByExtensionAndInTheFullOrder() throws IOException {
        byte[] bytes = Files.readAllBytes(new File(TEST_PATH + "from-garmin.txt").toPath());
        NavigationFormatRegistry registry = new AllNavigationFormatRegistry();
        assertTrue(classes(registry.getReadFormatsPreferredByExtension(".txt")).contains(GarminTxtFormat.class));

        for (String suffix : new String[]{".txt", ".unknown", ".csv.bak"}) {
            ParserResult result = parse(bytes, suffix);
            assertEquals(GarminTxtFormat.class, result.getFormat().getClass(), suffix);
            assertEquals(3, result.getAllRoutes().size());
        }
    }

    @Test
    void isNotTakenForAUrlByAMapServiceLinkInAColumn() throws IOException {
        String content = dmm("Header\tName\tPosition\tLink",
                "Waypoint\tA\t" + POSITION + "\thttp://maps.google.com/maps?saddr=Hamburg&daddr=Uelzen",
                "Waypoint\tB\t" + POSITION + "\thttps://www.google.com/maps/dir/53.5,10.0/52.9,10.5");

        ParserResult result = parse(content.getBytes("windows-1252"), ".txt");

        assertEquals(GarminTxtFormat.class, result.getFormat().getClass());
        assertEquals(2, result.getTheRoute().getPositionCount());
    }

    @Test
    void writingAFileThatIsReadBackByTheParser() throws IOException {
        ParserResult result = parse(write(route(Track, "T", position(1, 1, null), position(2, 2, null))), ".txt");

        assertEquals(GarminTxtFormat.class, result.getFormat().getClass());
    }
}
