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

package slash.navigation.kml;

import org.junit.jupiter.api.Test;
import slash.navigation.base.ParserContext;
import slash.navigation.base.ParserContextImpl;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.common.TestCase.assertDoubleEquals;
import static slash.navigation.base.RouteCharacteristics.Track;

public class Kml21FormatTest {
    private final Kml21Format format = new Kml21Format();

    @Test
    public void testPointCoordinates() throws Exception {
        String string = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<kml xmlns=\"http://earth.google.com/kml/2.1\">\n" +
                "<Document><Placemark><Point>\n" +
                "<coordinates>151.2393322528181, -33.59862693992532, 0\n" +
                "</coordinates>\n" +
                "</Point></Placemark></Document></kml>";
        ParserContext<KmlRoute> context = new ParserContextImpl<>();
        format.read(new ByteArrayInputStream(string.getBytes()), context);
        List<KmlRoute> routes = context.getRoutes();
        assertEquals(1, routes.size());
        KmlRoute route = routes.get(0);
        assertEquals(1, route.getPositionCount());
        KmlPosition position = route.getPositions().get(0);
        assertDoubleEquals(151.2393322528181, position.getLongitude());
        assertDoubleEquals(-33.59862693992532, position.getLatitude());
        assertNull(position.getSpeed());
        assertDoubleEquals(0.0, position.getElevation());
    }

    @Test
    public void testLineStringCoordinates() throws Exception {
        String string = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<kml xmlns=\"http://earth.google.com/kml/2.1\">\n" +
                "<Document><Placemark><LineString>\n" +
                "<coordinates>151.2393322528181, -33.59862693992532, 0 \n" +
                "151.2274390264927, -33.59631160091919, 0 \n\n" +
                "151.2179531903903, -33.59844652615273, 0 \n\n" +
                "</coordinates>\n" +
                "</LineString></Placemark></Document></kml>";
        ParserContext<KmlRoute> context = new ParserContextImpl<>();
        format.read(new ByteArrayInputStream(string.getBytes()), context);
        List<KmlRoute> routes = context.getRoutes();
        assertEquals(1, routes.size());
        KmlRoute route = routes.get(0);
        assertEquals(3, route.getPositionCount());
        KmlPosition position = route.getPositions().get(1);
        assertDoubleEquals(151.2274390264927, position.getLongitude());
        assertDoubleEquals(-33.59631160091919, position.getLatitude());
        assertNull(position.getSpeed());
        assertDoubleEquals(0.0, position.getElevation());
    }

    // ---- write/read round-trips (characterise the write path) ----

    private List<KmlRoute> readKml(String kml) throws Exception {
        ParserContext<KmlRoute> context = new ParserContextImpl<>();
        format.read(new ByteArrayInputStream(kml.getBytes()), context);
        return context.getRoutes();
    }

    private String writeKml(List<KmlRoute> routes) throws Exception {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        format.write(routes, outputStream);
        return outputStream.toString();
    }

    @Test
    public void testWriteReadLineStringRoundTrip() throws Exception {
        String kml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<kml xmlns=\"http://earth.google.com/kml/2.1\">\n" +
                "<Document><name>round-trip</name><Placemark><name>track</name><LineString>\n" +
                "<coordinates>11.1,48.1,100\n11.2,48.2,200\n11.3,48.3,300\n</coordinates>\n" +
                "</LineString></Placemark></Document></kml>";
        List<KmlRoute> first = readKml(kml);
        assertEquals(1, first.size());
        assertEquals(3, first.get(0).getPositionCount());

        String written = writeKml(first);
        assertTrue(written.contains("earth.google.com/kml/2.1"), "writes KML 2.1 namespace");

        List<KmlRoute> second = readKml(written);
        assertEquals(1, second.size());
        KmlRoute route = second.get(0);
        assertEquals(3, route.getPositionCount());
        KmlPosition position = route.getPositions().get(1);
        assertDoubleEquals(11.2, position.getLongitude());
        assertDoubleEquals(48.2, position.getLatitude());
        assertDoubleEquals(200.0, position.getElevation());
    }

    @Test
    public void testWriteReadPreservesRouteName() throws Exception {
        String kml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<kml xmlns=\"http://earth.google.com/kml/2.1\">\n" +
                "<Document><name>my route</name><Placemark><LineString>\n" +
                "<coordinates>11.1,48.1,0\n11.2,48.2,0\n</coordinates>\n" +
                "</LineString></Placemark></Document></kml>";
        List<KmlRoute> second = readKml(writeKml(readKml(kml)));
        assertEquals(1, second.size());
        // the writer prefixes the route characteristics ("Track: ") onto the name
        assertTrue(second.get(0).getName().contains("my route"));
    }

    @Test
    public void testGeometrylessPlacemarkIsSkipped() throws Exception {
        // a placemark without geometry must not produce a spurious empty track (consistent with Kml22Format)
        String kml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<kml xmlns=\"http://earth.google.com/kml/2.1\">\n" +
                "<Document>\n" +
                "<Placemark><name>no geometry</name></Placemark>\n" +
                "<Placemark><LineString><coordinates>11.1,48.1,0\n11.2,48.2,0\n</coordinates></LineString></Placemark>\n" +
                "</Document></kml>";
        List<KmlRoute> routes = readKml(kml);
        assertEquals(1, routes.size());
        assertEquals(2, routes.get(0).getPositionCount());
    }

    @Test
    public void testNestedFolderIsRecursedInto() throws Exception {
        String kml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<kml xmlns=\"http://earth.google.com/kml/2.1\">\n" +
                "<Document><Folder><name>outer</name><Folder><name>inner</name>\n" +
                "<Placemark><LineString><coordinates>11.1,48.1,0\n11.2,48.2,0\n</coordinates></LineString></Placemark>\n" +
                "</Folder></Folder></Document></kml>";
        List<KmlRoute> routes = readKml(kml);
        assertEquals(1, routes.size());
        assertTrue(routes.get(0).getName().contains("outer") && routes.get(0).getName().contains("inner"), "nested folder path must be in the route name");
        assertEquals(2, routes.get(0).getPositionCount());
    }

    @Test
    public void testMultiGeometryCombinesAllChildGeometries() throws Exception {
        // exercises the MultiGeometry recursion branch of the shared element-name geometry dispatcher
        String kml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<kml xmlns=\"http://earth.google.com/kml/2.1\">\n" +
                "<Document><Placemark><MultiGeometry>\n" +
                "<Point><coordinates>1.0,1.0,0</coordinates></Point>\n" +
                "<LineString><coordinates>2.0,2.0,0\n3.0,3.0,0\n</coordinates></LineString>\n" +
                "</MultiGeometry></Placemark></Document></kml>";
        List<KmlRoute> routes = readKml(kml);
        assertEquals(1, routes.size());
        assertEquals(3, routes.get(0).getPositionCount());
        assertDoubleEquals(1.0, routes.get(0).getPositions().get(0).getLongitude());
        assertDoubleEquals(3.0, routes.get(0).getPositions().get(2).getLongitude());
    }

    private List<KmlRoute> readPolygonKml(String geometry) throws Exception {
        String string = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<kml xmlns=\"http://earth.google.com/kml/2.1\">\n" +
                "<Document><Placemark><name>area</name>\n" + geometry + "\n</Placemark></Document></kml>";
        ParserContext<KmlRoute> context = new ParserContextImpl<>();
        format.read(new ByteArrayInputStream(string.getBytes()), context);
        return context.getRoutes();
    }

    @Test
    public void testPolygonOuterBoundaryIsTrack() throws Exception {
        List<KmlRoute> routes = readPolygonKml("<Polygon>" +
                "<outerBoundaryIs><LinearRing><coordinates>10.0,50.0,0 10.1,50.0,0 10.1,50.1,0 10.0,50.1,0 10.0,50.0,0</coordinates></LinearRing></outerBoundaryIs>" +
                "<innerBoundaryIs><LinearRing><coordinates>10.04,50.04,0 10.06,50.04,0 10.06,50.06,0 10.04,50.04,0</coordinates></LinearRing></innerBoundaryIs>" +
                "</Polygon>");
        assertEquals(1, routes.size());
        KmlRoute route = routes.get(0);
        assertEquals(Track, route.getCharacteristics());
        assertTrue(route.getName().contains("area"));
        assertEquals(5, route.getPositionCount());
        KmlPosition first = route.getPositions().get(0);
        KmlPosition last = route.getPositions().get(4);
        assertDoubleEquals(first.getLongitude(), last.getLongitude());
        assertDoubleEquals(first.getLatitude(), last.getLatitude());
        for (KmlPosition position : route.getPositions())
            assertTrue(position.getLongitude() != 10.04 && position.getLongitude() != 10.06, "no inner ring coordinate expected");
    }
}
