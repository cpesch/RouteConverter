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

    Copyright (C) 2026 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.copilot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.base.*;
import slash.navigation.common.NavigationPosition;
import slash.navigation.geojson.GeoJsonFormat;
import slash.navigation.gpx.Gpx11Format;

import java.io.*;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.*;

public class CoPilot10FormatTest {
    // invented data in the structure of a CoPilot 10 export, which is one line of JSON
    private static final String TRIP = """
            {"Data Version:":"TEST.1.0","Software Version:":"10.0.0.1","Trip":{"Name":"/storage/test/save/Weekend Tour.trp",
            "Options":{"RouteType":0},"Stops":[
            {"Loaded":1,"StopInfo":{"Name":"","Address":"1 Example Street","City":"Sampletown","State":"ZZ",
            "Jurisidiction":"Testshire","Country":"XX","ZipCode":"12345","Longitude":11500000,"Latitude":48250000,"Grid 1":4294967295,"Show":1}},
            {"Loaded":1,"StopInfo":{"Name":"Fuel stop","Address":"Invented Road","City":"Nowhere","State":"ZZ",
            "Jurisidiction":"Testshire","ZipCode":"","Longitude":-98000001,"Latitude":-30000002,"Show":0}},
            {"Loaded":1,"StopInfo":{"Longitude":12000000,"Latitude":49000000}},
            {"Loaded":1,"StopInfo":{"City":"Coordinateless"}}
            ],"ManagedRoute":{"Legs":[]}}}
            """.replace("\n", "");

    private final NavigationFormatRegistry registry = new NavigationFormatRegistry();
    private final NavigationFormatParser parser = new NavigationFormatParser(registry);

    @TempDir
    File directory;

    private File file(String name, String content) throws IOException {
        File result = new File(directory, name);
        Files.writeString(result.toPath(), content, UTF_8);
        return result;
    }

    private BaseRoute<?, ?> readCoPilot10(String content) throws IOException {
        ParserResult result = parser.read(file("trip.trp", content));
        assertTrue(result.isSuccessful());
        assertEquals(CoPilot10Format.class, result.getFormat().getClass());
        assertEquals(1, result.getAllRoutes().size());
        return result.getTheRoute();
    }

    private static List<Wgs84Position> parse(String content) throws IOException {
        ParserContext<Wgs84Route> context = new ParserContextImpl<>();
        new CoPilot10Format().read(new ByteArrayInputStream(content.getBytes(UTF_8)), context);
        List<Wgs84Position> result = new ArrayList<>();
        for (Wgs84Route route : context.getRoutes())
            result.addAll(route.getPositions());
        return result;
    }

    private static void assertPosition(Double longitude, Double latitude, String description, NavigationPosition position) {
        assertEquals(longitude, position.getLongitude());
        assertEquals(latitude, position.getLatitude());
        assertEquals(description, position.getDescription());
        assertNull(position.getElevation());
        assertNull(position.getTime());
    }

    @Test
    public void readsTripAsOneRouteWithPositionsInOrder() throws IOException {
        BaseRoute<?, ?> route = readCoPilot10(TRIP);

        assertEquals("Weekend Tour", route.getName());
        assertEquals(RouteCharacteristics.Route, route.getCharacteristics());
        List<?> positions = route.getPositions();
        assertEquals(4, positions.size());
        assertPosition(11.5, 48.25, "ZZ-12345 Sampletown, Testshire, 1 Example Street", (NavigationPosition) positions.get(0));
        assertPosition(-98.000001, -30.000002, "Fuel stop, ZZ Nowhere, Testshire, Invented Road", (NavigationPosition) positions.get(1));
        // the parser numbers positions without a description
        assertPosition(12.0, 49.0, "Position 3", (NavigationPosition) positions.get(2));
        assertPosition(null, null, "Coordinateless", (NavigationPosition) positions.get(3));
    }

    @Test
    public void describesAStopLikeCoPilot9() throws IOException {
        Wgs84Position expected = new CoPilot9Format().parsePosition(Map.of(
                "State", "ZZ", "Zip", "12345", "City", "Sampletown", "County", "Testshire", "Address", "1 Example Street"));
        assertEquals(expected.getDescription(), parse(TRIP).get(0).getDescription());
    }

    @Test
    public void takesTheRouteNameFromTheFileNameOfTheTripName() throws IOException {
        String path = "/storage/test/save/Weekend Tour.trp";
        assertEquals("Weekend Tour", readCoPilot10(TRIP.replace(path, "C:\\\\Trips\\\\Weekend Tour.TRP")).getName());
        assertEquals("Weekend Tour", readCoPilot10(TRIP.replace(path, "Weekend Tour")).getName());
        String unnamed = readCoPilot10(TRIP.replace(path, "")).getName();
        assertEquals(unnamed, readCoPilot10(TRIP.replace("\"Name\":\"" + path + "\",", "")).getName());
    }

    @Test
    public void toleratesMissingKeys() throws IOException {
        List<Wgs84Position> positions = parse("{\"Data Version:\":\"1.5.1.1\",\"Trip\":{\"Stops\":[{},{\"StopInfo\":{\"Name\":\"Home\"}}]}}");

        assertEquals(2, positions.size());
        assertPosition(null, null, null, positions.get(0));
        assertPosition(null, null, "Home", positions.get(1));
    }

    @Test
    public void readsNoRouteWithoutStops() throws IOException {
        assertEquals(0, parse("{\"Data Version:\":\"x\",\"Trip\":{\"Stops\":[]}}").size());
        assertEquals(0, parse("{\"Data Version:\":\"x\",\"Trip\":{\"Name\":\"a.trp\"}}").size());
        assertEquals(0, parse("{\"Data Version:\":\"x\"}").size());
    }

    @Test
    public void rejectsOtherContentWithoutThrowing() throws IOException {
        String stops = "{\"Stops\":[{\"StopInfo\":{\"Longitude\":1,\"Latitude\":2}}]}";
        for (String content : asList(
                "", "   ", "{}", "[]", "no JSON at all", "{\"Data Version:\"", "Data Version:2.14.6.1\nStart Trip=x\nEnd Trip\n",
                TRIP.substring(0, TRIP.length() / 2),
                "{\"Trip\":" + stops + "}",
                "{\"Data Version\":\"x\",\"Trip\":" + stops + "}",
                "{\"type\":\"FeatureCollection\",\"features\":[]}",
                "{\"semanticSegments\":[]}", "{\"locations\":[]}", "{\"timelineObjects\":[]}"))
            assertEquals(0, parse(content).size(), content);
    }

    @Test
    public void isNotReportedForFilesWithoutPositions() throws IOException {
        for (String content : asList("", "no JSON at all", "{}")) {
            ParserResult result = parser.read(file("junk.trp", content));
            assertEquals(CoPilot7Format.class, result.getFormat().getClass(), content);
        }
    }

    @Test
    public void rejectsCoPilot9Files() throws IOException {
        Wgs84Route route = new Wgs84Route(new CoPilot9Format(), RouteCharacteristics.Route, "Tour",
                new ArrayList<>(List.of(new Wgs84Position(11.5, 48.25, null, null, null, "Sampletown"),
                        new Wgs84Position(12.0, 49.0, null, null, null, "Nowhere"))));
        File target = new File(directory, "copilot9.trp");
        parser.write(route, new CoPilot9Format(), target);

        ParserContext<Wgs84Route> context = new ParserContextImpl<>();
        try (InputStream source = new FileInputStream(target)) {
            new CoPilot10Format().read(source, context);
        }
        assertEquals(0, context.getRoutes().size());
        assertEquals(CoPilot9Format.class, parser.read(target).getFormat().getClass());
    }

    @Test
    public void leavesGeoJsonToTheGeoJsonFormat() throws IOException {
        String geoJson = "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{}," +
                "\"geometry\":{\"type\":\"Point\",\"coordinates\":[11.5,48.25]}}]}";
        assertEquals(0, parse(geoJson).size());
        assertEquals(GeoJsonFormat.class, parser.read(file("places.json", geoJson)).getFormat().getClass());
    }

    @Test
    public void isReadOnly() {
        CoPilot10Format format = new CoPilot10Format();
        assertTrue(format.isSupportsReading());
        assertFalse(format.isSupportsWriting());
        assertTrue(registry.getReadFormats().stream().anyMatch(CoPilot10Format.class::isInstance));
        assertFalse(registry.getWriteFormats().stream().anyMatch(CoPilot10Format.class::isInstance));
        assertThrows(UnsupportedOperationException.class, () -> format.write(null, (PrintWriter) null, 0, 0));
    }

    @Test
    public void convertsToGpx11() throws IOException {
        File target = new File(directory, "converted.gpx");
        parser.write(readCoPilot10(TRIP), new Gpx11Format(), target);

        ParserResult result = parser.read(target);
        assertEquals(Gpx11Format.class, result.getFormat().getClass());
        List<?> positions = result.getTheRoute().getPositions();
        // GPX cannot hold the stop without coordinates
        assertEquals(3, positions.size());
        assertEquals(11.5, ((NavigationPosition) positions.get(0)).getLongitude());
        assertEquals("ZZ-12345 Sampletown, Testshire, 1 Example Street", ((NavigationPosition) positions.get(0)).getDescription());
    }

    @Test
    public void convertsToCoPilot9() throws IOException {
        File target = new File(directory, "converted.trp");
        parser.write(readCoPilot10(TRIP), new CoPilot9Format(), target);

        ParserResult result = parser.read(target);
        assertEquals(CoPilot9Format.class, result.getFormat().getClass());
        List<?> positions = result.getTheRoute().getPositions();
        assertEquals(4, positions.size());
        assertEquals(-98.000001, ((NavigationPosition) positions.get(1)).getLongitude(), 0.000002);
        assertEquals(-30.000002, ((NavigationPosition) positions.get(1)).getLatitude(), 0.000002);
    }
}
