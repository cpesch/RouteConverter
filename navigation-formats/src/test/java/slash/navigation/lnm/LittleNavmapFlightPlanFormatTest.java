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

package slash.navigation.lnm;

import org.junit.jupiter.api.Test;
import slash.navigation.base.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.*;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.WaypointType.*;
import static slash.navigation.common.UnitConversion.feetToMeters;

/**
 * Tests reading and writing of Little Navmap flight plans.
 *
 * @author Christian Pesch
 */

public class LittleNavmapFlightPlanFormatTest {
    private final LittleNavmapFlightPlanFormat format = new LittleNavmapFlightPlanFormat();

    private static String plan(String... waypoints) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><LittleNavmap><Flightplan><Waypoints>" +
                String.join("", waypoints) + "</Waypoints></Flightplan></LittleNavmap>";
    }

    private static String waypoint(String content) {
        return "<Waypoint>" + content + "</Waypoint>";
    }

    private static final String AIRPORT = waypoint("<Name>Hamburg</Name><Ident>EDDH</Ident><Type>AIRPORT</Type>" +
            "<Pos Lon=\"9.988228\" Lat=\"53.630389\" Alt=\"53.00\"/>");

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
        return output.toString(UTF_8);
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
    public void readsWaypoints() throws IOException {
        Wgs84Route route = readRoute(plan(AIRPORT,
                waypoint("<Name>Meadows</Name><Ident>WUEMME</Ident><Type>USER</Type><Pos Lon=\"8.95\" Lat=\"53.15\"/>"),
                waypoint("<Ident>X</Ident><Type>UNKNOWN</Type><Pos Lon=\"8.9\" Lat=\"53.1\"/>")));
        assertEquals(Track, route.getCharacteristics());

        Wgs84Position airport = route.getPosition(0);
        assertEquals("EDDH", airport.getDescription());
        assertEquals(Airport, airport.getWaypointType());
        assertEquals(9.988228, airport.getLongitude());
        assertEquals(53.630389, airport.getLatitude());
        assertEquals(feetToMeters(53), airport.getElevation());

        assertEquals("Meadows", route.getPosition(1).getDescription());
        assertNull(route.getPosition(1).getElevation());
        assertNull(route.getPosition(2).getWaypointType());
    }

    @Test
    public void readsElementsInAnyOrderAndIgnoresOthers() throws IOException {
        Wgs84Route route = readRoute("<LittleNavmap><Flightplan><Waypoints>" +
                waypoint("<Pos Alt=\"0\" Lat=\"53.6\" Lon=\"9.9\"/><Track>12</Track><Type>NDB</Type><Airway>V1</Airway><Ident>AB</Ident>") +
                "</Waypoints><SimData>XP12</SimData><Header><Description>text</Description><CruisingAlt>1</CruisingAlt></Header>" +
                "</Flightplan></LittleNavmap>");
        assertEquals("AB", route.getPosition(0).getDescription());
        assertEquals(NonDirectionalBeacon, route.getPosition(0).getWaypointType());
    }

    @Test
    public void keepsDescriptionCommentNameAndRegionButNoAirway() throws IOException {
        for (String element : List.of("Description", "Comment")) {
            Wgs84Route route = readRoute(plan(waypoint("<Name>Yard</Name><Ident>ID</Ident><Region>ED</Region><Type>VOR</Type>" +
                    "<Airway>V1</Airway><Track>K</Track><" + element + ">note</" + element + "><Pos Lon=\"9\" Lat=\"53\"/>")));
            String written = write(route);
            assertTrue(written.contains("<" + element + ">note</" + element + ">"), written);
            assertTrue(written.contains("<Name>Yard</Name>"), written);
            assertTrue(written.contains("<Ident>ID</Ident>"), written);
            assertTrue(written.contains("<Region>ED</Region>"), written);
            assertFalse(written.contains("Airway"), written);
            assertFalse(written.contains("Track"), written);
        }
    }

    @Test
    public void renamedUserWaypointKeepsItsNewName() throws IOException {
        Wgs84Route route = readRoute(plan(waypoint("<Name>Old</Name><Ident>ID</Ident><Type>USER</Type><Pos Lon=\"9\" Lat=\"53\"/>")));
        route.getPosition(0).setDescription("New name");
        String written = write(route);
        assertTrue(written.contains("<Name>New name</Name>"), written);
        assertTrue(written.contains("<Ident>New_name</Ident>"), written);
        assertEquals("New name", readRoute(written).getPosition(0).getDescription());
    }

    @Test
    public void declinesAircraftPerformanceFilesAndPlansWithoutCoordinates() throws IOException {
        assertTrue(read("<LittleNavmap><AircraftPerf><Name>C172</Name></AircraftPerf></LittleNavmap>").isEmpty());
        assertTrue(read("<LittleNavmap/>").isEmpty());
        assertTrue(read("<LittleNavmap><Flightplan><Header/></Flightplan></LittleNavmap>").isEmpty());
        assertTrue(read(plan()).isEmpty());
        assertTrue(read(plan(waypoint("<Ident>A</Ident><Type>USER</Type>"))).isEmpty());
        assertTrue(read(plan(waypoint("<Ident>A</Ident><Pos Lon=\"x\" Lat=\"53\"/>"))).isEmpty());
    }

    @Test
    public void declinesOtherContent() {
        for (String content : List.of("", "garbage", "I\n1100 Version\n",
                "<gpx xmlns=\"http://www.topografix.com/GPX/1/1\"/>",
                "<flight-plan xmlns=\"http://www8.garmin.com/xmlschemas/FlightPlan/v1\"/>",
                "<!DOCTYPE LittleNavmap [<!ENTITY e SYSTEM \"file:///etc/hosts\">]>" + "<LittleNavmap/>"))
            assertThrows(IOException.class, () -> read(content), content);
    }

    @Test
    public void writesHeaderAndWaypoints() throws IOException {
        String written = write(route(
                position(9.988228, 53.630389, feetToMeters(53), "EDDH", Airport),
                position(8.95, 53.15, null, "Wuemme Meadows", null)));
        assertEquals("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <LittleNavmap>
                    <Flightplan>
                        <Header>
                            <CruisingAlt>0</CruisingAlt>
                            <CruisingAltF>0</CruisingAltF>
                            <FileVersion>1.0</FileVersion>
                            <ProgramName>RouteConverter</ProgramName>
                        </Header>
                        <Waypoints>
                            <Waypoint>
                                <Name>EDDH</Name>
                                <Ident>EDDH</Ident>
                                <Type>AIRPORT</Type>
                                <Pos Lon="9.988228" Lat="53.630389" Alt="53.0"/>
                            </Waypoint>
                            <Waypoint>
                                <Name>Wuemme Meadows</Name>
                                <Ident>Wuemme_Meadows</Ident>
                                <Type>USER</Type>
                                <Pos Lon="8.95" Lat="53.15"/>
                            </Waypoint>
                        </Waypoints>
                    </Flightplan>
                </LittleNavmap>
                """, written.replace("\r\n", "\n"));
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
            assertEquals(100.0, result.getPosition(i).getElevation(), 0.01);
        }
    }

    @Test
    public void writesPositionsWithoutDataAndSkipsThoseWithoutCoordinates() throws IOException {
        Wgs84Route result = readRoute(write(route(
                position(null, null, null, "lost", Airport),
                position(9.0, 53.0, null, null, null))));
        assertEquals(1, result.getPositionCount());
        assertEquals("+53.000_+009.000", result.getPosition(0).getDescription());
    }

    @Test
    public void writesNoPositions() throws IOException {
        String written = write(route());
        assertTrue(written.contains("<Waypoints/>"), written);
        assertTrue(read(written).isEmpty());
    }
}
