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
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.base.AllNavigationFormatRegistry;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.ParserResult;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.base.RouteCharacteristics.Route;

public class Igo8RouteFormatTest {
    private static final String POINT_1 = "<Placemark><name>A</name><Point><coordinates>10.0,53.5,0</coordinates></Point></Placemark>";
    private static final String POINT_2 = "<Placemark><name>B</name><Point><coordinates>10.1,53.6,0</coordinates></Point></Placemark>";

    @TempDir
    Path temporary;

    private final NavigationFormatParser parser = new NavigationFormatParser(new AllNavigationFormatRegistry());

    private ParserResult read(byte[] bytes) throws IOException {
        File file = temporary.resolve("route.kml").toFile();
        Files.write(file.toPath(), bytes);
        ParserResult result = parser.read(file);
        assertTrue(result.isSuccessful());
        return result;
    }

    private ParserResult read(String documentName, String content) throws IOException {
        return read(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document>" +
                "<name>" + documentName + "</name>" + content + "</Document></kml>").getBytes(UTF_8));
    }

    private static String folder(String name) {
        return "<Folder>" + (name != null ? "<name>" + name + "</name>" : "") + POINT_1 + POINT_2 + "</Folder>";
    }

    private static void assertRoute(Class<?> format, String name, ParserResult result) {
        assertEquals(format, result.getFormat().getClass());
        assertEquals(1, result.getAllRoutes().size());
        assertEquals(name, result.getTheRoute().getName());
        assertEquals(2, result.getTheRoute().getPositionCount());
    }

    @Test
    public void readsWhatItWrites() throws IOException {
        // Route, Track and Waypoints are prefixes that Google Earth folders lose
        for (String name : List.of("Harz", "Route 1", "Track/Harz", "Waypoints: Harz", "iGO-Route")) {
            Igo8RouteFormat format = new Igo8RouteFormat();
            KmlRoute route = new KmlRoute(format, Route, name, null, List.of(
                    new KmlPosition(10.0, 53.5, null, null, null, "A"),
                    new KmlPosition(10.1, 53.6, null, null, null, "B")));
            ByteArrayOutputStream target = new ByteArrayOutputStream();
            format.write(route, target, 0, 2);

            assertRoute(Igo8RouteFormat.class, name, read(target.toByteArray()));
        }
    }

    @Test
    public void readsFilesWithoutANameForTheRoute() throws IOException {
        assertRoute(Igo8RouteFormat.class, "iGO-Route", read("iGO-Route", folder("Waypoints")));
        assertRoute(Igo8RouteFormat.class, "iGO-Route", read("iGO-Route", folder(null)));
    }

    @Test
    public void leavesOtherFilesToGoogleEarth() throws IOException {
        assertRoute(Kml22Format.class, "Holiday/Harz", read("Holiday", folder("Harz")));
        assertRoute(Kml22Format.class, "iGO-Route 2/Harz", read("iGO-Route 2", folder("Harz")));

        ParserResult twoLists = read("iGO-Route", folder("Harz") + folder("Eifel"));
        assertEquals(Kml22Format.class, twoLists.getFormat().getClass());
        assertEquals(2, twoLists.getAllRoutes().size());
    }

    @Test
    public void aGoogleEarthFileWithoutPositionsIsNoIgo8Route() throws IOException {
        assertEquals(Kml22Format.class, read("Holiday", "").getFormat().getClass());
    }
}
