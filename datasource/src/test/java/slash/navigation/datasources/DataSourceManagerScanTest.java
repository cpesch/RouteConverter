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
package slash.navigation.datasources;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import slash.common.io.Directories;
import slash.navigation.download.Download;
import slash.navigation.download.DownloadManager;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

/**
 * The scan at startup that puts files found in the application directory back into the download queue.
 */
public class DataSourceManagerScanTest {
    private static final String CATALOG = """
            <?xml version="1.0" encoding="UTF-8"?>
            <catalog xmlns="http://api.routeconverter.com/v1/schemas/datasource-catalog">
                <datasource id="srtm1" name="NASA SRTM 1" baseUrl="https://example.org/srtm1/" directory="srtm1" action="Flatten">
                    <file uri="Region_04/N33W118.hgt.zip">
                        <checksum contentLength="1" lastModified="2026-01-10T05:38:58Z" sha1="A"/>
                        <fragment key="N33W118.hgt">
                            <checksum contentLength="1" lastModified="2026-01-10T05:38:58Z" sha1="B"/>
                        </fragment>
                    </file>
                </datasource>
                <datasource id="maps" name="Maps" baseUrl="https://example.org/maps/" directory="maps" action="Extract">
                    <map uri="europe/Germany.zip">
                        <checksum contentLength="1" lastModified="2026-01-10T05:38:58Z" sha1="C"/>
                        <fragment key="Germany.map">
                            <checksum contentLength="1" lastModified="2026-01-10T05:38:58Z" sha1="D"/>
                        </fragment>
                    </map>
                </datasource>
            </catalog>
            """;
    private static final String TILE_URL = "https://example.org/srtm1/Region_04/N33W118.hgt.zip";
    private static final String MAP_URL = "https://example.org/maps/europe/Germany.zip";

    @TempDir
    Path root;
    private MockedStatic<Directories> directories;
    private DownloadManager downloadManager;
    private DataSourceManager dataSourceManager;

    @BeforeEach
    public void setUp() throws Exception {
        directories = mockStatic(Directories.class, CALLS_REAL_METHODS);
        directories.when(Directories::getApplicationDirectory).thenReturn(root.toFile());
        directories.when(() -> Directories.getApplicationDirectory(anyString())).thenAnswer(invocation ->
                Files.createDirectories(root.resolve(invocation.<String>getArgument(0))).toFile());

        downloadManager = new DownloadManager(root.resolve("queue.xml").toFile());
        dataSourceManager = new DataSourceManager(downloadManager);
        dataSourceManager.getDataSourceService().load(new ByteArrayInputStream(CATALOG.getBytes(UTF_8)));
    }

    @AfterEach
    public void tearDown() {
        directories.close();
        downloadManager.dispose();
    }

    private void createFile(String path) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "x");
    }

    @Test
    public void elevationTileIsQueuedWhereItWasDownloadedTo() throws IOException {
        createFile("srtm1/N33W118.hgt");

        dataSourceManager.scanForFilesMissingInQueue();

        Download download = downloadManager.getModel().getDownload(TILE_URL);
        assertNotNull(download);
        assertEquals(new File(root.toFile(), "srtm1"), download.getFile().getFile());
        assertEquals(new File(root.toFile(), "srtm1/N33W118.hgt"), download.getFragments().get(0).getFile());
    }

    @Test
    public void fileThatCannotBeQueuedDoesNotStopTheScan() throws IOException {
        // belongs into maps/europe, which does not exist
        createFile("maps/Germany.map");
        createFile("srtm1/N33W118.hgt");

        dataSourceManager.scanForFilesMissingInQueue();

        assertNull(downloadManager.getModel().getDownload(MAP_URL));
        assertNotNull(downloadManager.getModel().getDownload(TILE_URL));
    }
}
