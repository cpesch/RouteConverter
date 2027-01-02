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

    Copyright (C) 2027 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.xplane;

import org.junit.jupiter.api.Test;
import slash.navigation.base.*;
import slash.navigation.fpl.GarminFlightPlanPosition;
import slash.navigation.fpl.GarminFlightPlanRoute;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.lnm.LittleNavmapFlightPlanFormat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.time.ZoneOffset.UTC;
import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.*;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.WaypointType.*;
import static slash.navigation.common.UnitConversion.feetToMeters;

/**
 * Tests reading and writing of X-Plane flight plans.
 *
 * @author Christian Pesch
 */

public class XPlaneFlightPlanFormatTest {
    private final XPlaneFlightPlanFormat format = new XPlaneFlightPlanFormat(
            Clock.fixed(Instant.parse("2020-12-31T12:00:00Z"), UTC));

    private static final String PLAN_1100 = """
            I
            1100 Version
            CYCLE 1710
            ADEP EDDH
            DEPRWY RW05
            ADES EDDW
            NUMENR 3
            1 EDDH ADEP 0.000000 53.630389 9.988228
            3 DHE V1 7000.000000 53.056700 8.774000
            1 EDDW ADES 14.000000 53.047501 8.786667
            """;

    private List<Wgs84Route> read(String content) throws IOException {
        ParserContext<Wgs84Route> context = new ParserContextImpl<>();
        format.read(new ByteArrayInputStream(content.getBytes(UTF_8)), context);
        return context.getRoutes();
    }

    private Wgs84Route readRoute(String content) throws IOException {
        List<Wgs84Route> routes = read(content);
        assertEquals(1, routes.size());
        return routes.get(0);
    }

    private String write(Wgs84Route route) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        format.write(route, output, 0, route.getPositionCount());
        return output.toString(UTF_8).replace("\r\n", "\n").replace(System.lineSeparator(), "\n");
    }

    private Wgs84Route route(Wgs84Position... positions) {
        return new Wgs84Route(format, Route, "name", new ArrayList<>(asList(positions)));
    }

    private static Wgs84Position position(Double longitude, Double latitude, Double elevation, String description, WaypointType type) {
        Wgs84Position position = new Wgs84Position(longitude, latitude, elevation, null, null, description);
        position.setWaypointType(type);
        return position;
    }

    @Test
    public void readsVersion1100() throws IOException {
        Wgs84Route route = readRoute(PLAN_1100);
        assertEquals(Track, route.getCharacteristics());
        assertEquals(3, route.getPositionCount());

        Wgs84Position first = route.getPosition(0);
        assertEquals("EDDH", first.getDescription());
        assertEquals(53.630389, first.getLatitude());
        assertEquals(9.988228, first.getLongitude());
        assertNull(first.getElevation());
        assertEquals(Airport, first.getWaypointType());
        assertEquals(new XPlaneFlightPlanOrigin("ADEP", "1710"), first.getOrigin());

        Wgs84Position second = route.getPosition(1);
        assertEquals(VHFOmnidirectionalRadioRange, second.getWaypointType());
        assertEquals(feetToMeters(7000), second.getElevation());
        assertEquals(new XPlaneFlightPlanOrigin("V1", "1710"), second.getOrigin());
    }

    @Test
    public void readsVersion3WithPadding() throws IOException {
        Wgs84Route route = readRoute("""
                I
                3 version
                1
                4
                1 EDDH 0.000000 53.630389 9.988228
                28 +13.691_+100.760 0.000000 13.691230 100.760811
                0 ---- 0.000000 0.000000 0.000000
                """);
        assertEquals(2, route.getPositionCount());
        assertEquals("+13.691_+100.760", route.getPosition(1).getDescription());
        assertEquals(UserWaypoint, route.getPosition(1).getWaypointType());
    }

    @Test
    public void readsOtherLineEndingsSeparatorsAndStarts() throws IOException {
        assertEquals(3, readRoute("A" + PLAN_1100.substring(1)).getPositionCount());
        assertEquals(3, readRoute(PLAN_1100.replace(" ", "\t")).getPositionCount());
        assertEquals(3, readRoute(PLAN_1100.replace("\n", "\r\n")).getPositionCount());
        assertEquals(3, readRoute("\ufeff" + PLAN_1100).getPositionCount());
        assertEquals(3, readRoute("\ufeff\n\n" + PLAN_1100).getPositionCount());
        assertEquals(3, readRoute(PLAN_1100.replace("CYCLE 1710\n", "")).getPositionCount());
    }

    @Test
    public void declinesOtherContent() throws IOException {
        for (String content : List.of(
                "", "\n\n", "\ufeff", "I", "I\n1100 Version\n", "I\n1100 Version\nCYCLE 1710\nNUMENR 0\n",
                PLAN_1100.replace("I\n", "X\n"), PLAN_1100.replace("1100 Version", "1200 Version"),
                "I\n1100 Version\n1 EDDH ADEP 0.0 91.0 9.0\n", "I\n1100 Version\n1 EDDH ADEP 0.0 NaN 9.0\n",
                "I\n1100 Version\n1 EDDH ADEP 0.0 53.0\n", "I\n1100 Version\nx EDDH ADEP 0.0 53.0 9.0\n",
                "I\n1100 Version\n99999999999999999999 EDDH ADEP 0.0 53.0 9.0\n",
                "<?xml version=\"1.0\"?>\n<gpx version=\"1.1\"/>\n",
                "<LittleNavmap><AircraftPerf/></LittleNavmap>",
                "<flight-plan xmlns=\"http://www8.garmin.com/xmlschemas/FlightPlan/v1\"/>"))
            assertTrue(read(content).isEmpty(), content);
    }

    @Test
    public void doesNotFailOnBinaryData() throws IOException {
        byte[] bytes = new byte[100000];
        new Random(42).nextBytes(bytes);
        ParserContext<Wgs84Route> context = new ParserContextImpl<>();
        format.read(new ByteArrayInputStream(bytes), context);
        assertTrue(context.getRoutes().isEmpty());
    }

    @Test
    public void writesVersion1100() throws IOException {
        assertEquals("""
                I
                1100 Version
                CYCLE 2014
                ADEP EDDH
                ADES EDDW
                NUMENR 4
                1 EDDH ADEP 0.000000 53.630389 9.988228
                2 Buxtehude_Beacon DRCT 1000.000000 53.500000 9.500000
                28 +13.691_-000.761 DRCT 0.000000 13.691230 -0.760811
                1 EDDW ADES 0.000000 53.047501 8.786667
                """, write(route(
                position(9.988228, 53.630389, null, "EDDH", Airport),
                position(9.5, 53.5, feetToMeters(1000), " Buxtehude  Beacon ", NonDirectionalBeacon),
                position(-0.760811, 13.69123, null, null, null),
                position(8.786667, 53.047501, null, "EDDW", Airport))));
    }

    @Test
    public void writesDepAndDesForPointsThatAreNoAirports() throws IOException {
        String written = write(route(
                position(9.0, 53.0, null, "A", Intersection),
                position(9.1, 53.1, null, "B", Airport),
                position(9.2, 53.2, null, "C", Waypoint)));
        assertTrue(written.contains("\nDEP A\nDES C\n"), written);
        assertTrue(written.contains("\n11 A DRCT "), written);
        assertTrue(written.contains("\n1 B DRCT "), written);
        assertTrue(written.contains("\n28 C DRCT "), written);
    }

    @Test
    public void keepsTheCycleOfAReadFile() throws IOException {
        String written = write(readRoute(PLAN_1100));
        assertTrue(written.contains("CYCLE 1710\n"), written);
    }

    @Test
    public void writesPositionsWithoutDataAndSkipsThoseWithoutCoordinates() throws IOException {
        Wgs84Route route = route(
                position(null, null, null, "lost", Airport),
                position(9.0, 53.0, null, null, null),
                position(9.0, null, null, "half", null));
        assertEquals("""
                I
                1100 Version
                CYCLE 2014
                DEP +53.000_+009.000
                DES +53.000_+009.000
                NUMENR 1
                28 +53.000_+009.000 DRCT 0.000000 53.000000 9.000000
                """, write(route));
    }

    @Test
    public void writesOnePositionAndNoPositions() throws IOException {
        assertTrue(write(route(position(9.0, 53.0, null, "EDDH", Airport)))
                .contains("ADEP EDDH\nADES EDDH\nNUMENR 1\n1 EDDH ADEP "));
        assertEquals("I\n1100 Version\nCYCLE 2014\nNUMENR 0\n", write(route()));
    }

    @Test
    public void typesSurviveWritingAndReading() throws IOException {
        List<WaypointType> types = asList(Airport, NonDirectionalBeacon, VHFOmnidirectionalRadioRange, Intersection, UserWaypoint);
        Wgs84Route route = route();
        for (WaypointType type : types)
            route.getPositions().add(position(9.0, 53.0, 100.0, type.name(), type));

        Wgs84Route result = readRoute(write(route));
        for (int i = 0; i < types.size(); i++) {
            assertEquals(types.get(i), result.getPosition(i).getWaypointType());
            assertEquals(100.0, result.getPosition(i).getElevation(), 0.000001);
        }
    }

    @Test
    public void typesSurviveConversionToLittleNavmapAndBack() throws IOException {
        Wgs84Route route = readRoute(PLAN_1100);

        LittleNavmapFlightPlanFormat lnmFormat = new LittleNavmapFlightPlanFormat();
        Wgs84Route converted = (Wgs84Route) NavigationFormatConverter.asFormat(route, lnmFormat);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        lnmFormat.write(converted, output, 0, converted.getPositionCount());
        ParserContext<Wgs84Route> context = new ParserContextImpl<>();
        lnmFormat.read(new ByteArrayInputStream(output.toByteArray()), context);

        Wgs84Route back = (Wgs84Route) NavigationFormatConverter.asFormat(context.getRoutes().get(0), format);
        for (int i = 0; i < route.getPositionCount(); i++) {
            assertEquals(route.getPosition(i).getWaypointType(), back.getPosition(i).getWaypointType());
            assertEquals(route.getPosition(i).getDescription(), back.getPosition(i).getDescription());
        }
        assertTrue(write(back).contains("\n3 DHE DRCT 7000.000000 "), write(back));
    }

    @Test
    public void garminIdentifierAndTypeSurviveConversion() throws IOException {
        GarminFlightPlanPosition beacon = new GarminFlightPlanPosition(8.774, 53.0567, null, "DHE", null);
        beacon.setWaypointType(VHFOmnidirectionalRadioRange);
        GarminFlightPlanRoute route = new GarminFlightPlanRoute("name", null, new ArrayList<>(asList(
                new GarminFlightPlanPosition(9.988228, 53.630389, null, "EDDH", "HAMBURG AIRPORT"),
                beacon)));

        for (NavigationFormat<?> target : asList(format, new LittleNavmapFlightPlanFormat())) {
            Wgs84Route converted = (Wgs84Route) NavigationFormatConverter.asFormat(route, target);
            assertEquals("EDDH", converted.getPosition(0).getDescription());
            assertEquals(Airport, converted.getPosition(0).getWaypointType());
            assertEquals("DHE", converted.getPosition(1).getDescription());
            assertEquals(VHFOmnidirectionalRadioRange, converted.getPosition(1).getWaypointType());
        }
    }

    @Test
    public void positionsCanBeCopiedFromOtherFormats() throws IOException {
        Wgs84Position source = readRoute(PLAN_1100).getPosition(1);
        BaseNavigationPosition gpx = NavigationFormatConverter.convertPositions(List.of(source), new Gpx11Format()).get(0);
        assertEquals("DHE", NavigationFormatConverter.convertPositions(List.of(gpx), format).get(0).getDescription());
        assertEquals("DHE", NavigationFormatConverter.convertPositions(List.of(gpx), new LittleNavmapFlightPlanFormat()).get(0).getDescription());
    }
}
