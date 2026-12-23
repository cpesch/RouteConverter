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
package slash.navigation.converter.gui.panels;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.NavigationFormatRegistry;
import slash.navigation.base.ParserResult;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.nmea.NmeaFormat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class FileOperationsTest {
    private static final String NMEA = """
            $GPGGA,130441.89,5239.3154,N,00907.7011,E,1,08,1.25,16.76,M,46.79,M,,*6D
            $GPRMC,130441.89,A,5239.3154,N,00907.7011,E,,,260707,,*1B
            $GPGGA,130442.89,5239.3254,N,00907.7111,E,1,08,1.25,16.76,M,46.79,M,,*6C
            $GPRMC,130442.89,A,5239.3254,N,00907.7111,E,,,260707,,*1A
            """;
    private static final String GPX = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1">
            <wpt lat="53.5" lon="10.0"/><wpt lat="53.6" lon="10.1"/></gpx>
            """;

    @TempDir
    Path temporary;

    private ParserResult read(String name, String content) throws IOException {
        Path file = temporary.resolve(name);
        Files.writeString(file, content);
        return FileOperations.readPreferredByExtension(new NavigationFormatParser(new NavigationFormatRegistry()), file.toUri().toURL());
    }

    @Test
    public void findsTheFirstExistingFile() throws IOException {
        Path existing = Files.createFile(temporary.resolve("route2.gpx"));
        File missing = temporary.resolve("route1.gpx").toFile();

        assertNull(FileOperations.findExistingFile(new File[]{missing}));
        assertEquals(existing.toFile(), FileOperations.findExistingFile(new File[]{missing, existing.toFile()}));
    }

    @Test
    public void aFileNextToTheZipArchiveIsNotTheOpenedFile() throws IOException {
        File archive = Files.createFile(temporary.resolve("route.zip")).toFile();
        File route = Files.createFile(temporary.resolve("route.gpx")).toFile();

        assertFalse(FileOperations.isSameFile(route, archive));
        assertTrue(FileOperations.isSameFile(route, new File(route.getPath())));
        assertFalse(FileOperations.isSameFile(route, temporary.resolve("missing.gpx").toFile()));
    }

    @Test
    public void appendsFilesWithAMisleadingExtension() throws IOException {
        ParserResult nmea = read("log.csv", NMEA);
        assertTrue(nmea.isSuccessful());
        assertEquals(NmeaFormat.class, nmea.getFormat().getClass());
        assertEquals(2, nmea.getTheRoute().getPositionCount());

        ParserResult gpx = read("route.kml", GPX);
        assertTrue(gpx.isSuccessful());
        assertEquals(Gpx11Format.class, gpx.getFormat().getClass());
        assertEquals(2, gpx.getTheRoute().getPositionCount());
    }
}
