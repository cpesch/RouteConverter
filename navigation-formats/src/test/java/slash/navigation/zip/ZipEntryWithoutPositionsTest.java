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
package slash.navigation.zip;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import slash.navigation.base.BaseRoute;
import slash.navigation.base.NavigationFormat;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.NavigationFormatRegistry;
import slash.navigation.base.ParserContextImpl;
import slash.navigation.base.ParserResult;
import slash.navigation.base.Wgs84Route;
import slash.navigation.excel.MicrosoftExcel2008Format;
import slash.navigation.geojson.GeoJsonFormat;
import slash.navigation.kml.Kml22Format;
import slash.navigation.kml.Kmz20Format;
import slash.navigation.kml.Kmz21Format;
import slash.navigation.kml.Kmz22BetaFormat;
import slash.navigation.kml.Kmz22Format;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static slash.navigation.base.RouteCharacteristics.Waypoints;
import static java.util.Arrays.asList;
import static java.util.stream.Collectors.toList;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Entries of a ZIP archive that no format reads positions from, like the settings and README
 * files of a Google Takeout archive, do not take part in the format reported for the archive.
 *
 * @author Christian Pesch
 */
public class ZipEntryWithoutPositionsTest {
    private static final String KML22 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><name>D</name>\n" +
            "<Placemark><name>C</name><Point><coordinates>11.1,51.1,0</coordinates></Point></Placemark>\n" +
            "<Placemark><name>E</name><Point><coordinates>11.2,51.2,0</coordinates></Point></Placemark>\n" +
            "</Document></kml>\n";
    // synthetic shapes of Takeout files without positions
    private static final String SETTINGS_JSON = "{\"createdTime\": \"2024-01-01T00:00:00.000Z\", \"deviceSettings\": []}";
    private static final String README_TXT = "This archive contains your data.\nSee the other files.\n";

    private final NavigationFormatParser parser = new NavigationFormatParser(new NavigationFormatRegistry());
    private final List<File> files = new ArrayList<>();

    @AfterEach
    public void tearDown() {
        for (File file : files)
            assertTrue(file.delete());
    }

    private File zip(String... namesAndContents) throws IOException {
        File file = File.createTempFile("zipentrywithoutpositions", ".zip");
        files.add(file);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                zip.putNextEntry(new ZipEntry(namesAndContents[i]));
                zip.write(namesAndContents[i + 1].getBytes(UTF_8));
                zip.closeEntry();
            }
        }
        return file;
    }

    @Test
    public void entriesWithoutPositionsDoNotNameTheArchiveFormat() throws IOException {
        ParserResult result = parser.read(zip("Takeout/Zeitachse/Settings.json", SETTINGS_JSON,
                "Takeout/README.txt", README_TXT, "Takeout/places.kml", KML22));
        assertTrue(result.isSuccessful());
        assertEquals(Kml22Format.class, result.getFormat().getClass());
        assertEquals(1, result.getAllRoutes().size());
        assertEquals(2, result.getTheRoute().getPositionCount());
    }

    @Test
    public void archiveWithoutPositionsIsNotRecognized() throws IOException {
        ParserResult result = parser.read(zip("Takeout/Zeitachse/Settings.json", SETTINGS_JSON, "Takeout/README.txt", README_TXT));
        assertFalse(result.isSuccessful());
    }

    @Test
    public void archiveWithAnEmptyGpxIsNotRecognized() throws IOException {
        ParserResult result = parser.read(zip("empty.gpx", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\"></gpx>\n"));
        assertFalse(result.isSuccessful());
    }

    @Test
    public void emptyArchiveIsNotRecognized() throws IOException {
        ParserResult result = parser.read(zip());
        assertFalse(result.isSuccessful());
    }

    @Test
    public void listsAreNamedAfterTheirEntryWithWindowsSeparators() {
        ParserContextImpl<BaseRoute<?, ?>> context = new ParserContextImpl<>();
        List<BaseRoute<?, ?>> routes = new ArrayList<>();
        routes.add(new Wgs84Route(new GeoJsonFormat(), Waypoints, null, new ArrayList<>()));
        ZipFormat.nameAfterEntry(routes, "Takeout\\Gps Location\\gps_location_2024-01-09.csv", context);
        assertEquals("gps_location_2024-01-09", routes.get(0).getName());
    }

    @Test
    public void listsAreNamedAfterTheirEntry() throws IOException {
        ParserResult result = parser.read(zip("Takeout/Gps Location/gps_location_2024-01-09.csv",
                "Latitude,Longitude,Time\n50.2,8.4,09.01.24 09:14:11\n50.3,8.5,09.01.24 09:14:12\n",
                "Takeout/places.kml", KML22));
        assertTrue(result.isSuccessful());
        assertEquals(asList("D", "gps_location_2024-01-09"),
                result.getAllRoutes().stream().map(BaseRoute::getName).sorted().collect(toList()));
    }

    private File writeEmptyPositionList(NavigationFormat<?> format) throws IOException {
        File file = File.createTempFile("zipentrywithoutpositions", format.getExtension());
        files.add(file);
        parser.write(format.createRoute(Waypoints, "Empty", new ArrayList<>()), format, file);
        return file;
    }

    @Test
    public void emptyPositionListOfAZipBasedFormatIsReadAgain() throws IOException {
        for (NavigationFormat<?> format : List.of(new Kmz22Format(), new Kmz22BetaFormat(), new Kmz21Format(), new Kmz20Format(), new MicrosoftExcel2008Format())) {
            File file = writeEmptyPositionList(format);
            NavigationFormatRegistry registry = parser.getNavigationFormatRegistry();
            // opening it, opening it after it has been saved, converting it on the command line
            for (List<? extends NavigationFormat<?>> formats : List.of(registry.getReadFormatsPreferredByExtension(format.getExtension()),
                    registry.getReadFormatsWithPreferredFormat(format), registry.getReadFormatsForExtension(format.getExtension()))) {
                ParserResult result = parser.read(file, formats);
                assertTrue(result.isSuccessful(), format.getName());
                assertEquals(format.getClass(), result.getFormat().getClass());
                assertEquals(0, result.getTheRoute().getPositionCount());
            }
        }
    }

    @Test
    public void emptyKmlIsAnEmptyPositionListInAKmzButNotInAZip() throws IOException {
        String kml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><name>D</name></Document></kml>\n";
        File zip = zip("doc.kml", kml);
        assertFalse(parser.read(zip).isSuccessful());

        File kmz = File.createTempFile("zipentrywithoutpositions", ".kmz");
        files.add(kmz);
        Files.copy(zip.toPath(), kmz.toPath(), REPLACE_EXISTING);
        ParserResult result = parser.read(kmz, parser.getNavigationFormatRegistry().getReadFormatsPreferredByExtension(".kmz"));
        assertTrue(result.isSuccessful());
        assertEquals(Kmz22Format.class, result.getFormat().getClass());
        assertEquals(0, result.getTheRoute().getPositionCount());
    }

    @Test
    public void archiveWithoutKmlNamedKmzIsNotRecognized() throws IOException {
        File kmz = File.createTempFile("zipentrywithoutpositions", ".kmz");
        files.add(kmz);
        Files.copy(zip("README.txt", README_TXT).toPath(), kmz.toPath(), REPLACE_EXISTING);
        assertFalse(parser.read(kmz, parser.getNavigationFormatRegistry().getReadFormatsPreferredByExtension(".kmz")).isSuccessful());
    }
}
