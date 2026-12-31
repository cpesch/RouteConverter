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
package slash.navigation.converter.gui.helpers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.download.Download;
import slash.navigation.download.DownloadManager;
import slash.navigation.download.State;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static slash.navigation.download.State.Failed;
import static slash.navigation.download.State.NotModified;
import static slash.navigation.download.State.Succeeded;

public class TileServerCatalogLoaderTest {
    @TempDir
    private File directory;
    private File maps, overlays;
    private final DownloadManager downloadManager = mock(DownloadManager.class);
    private final Download mapsDownload = mock(Download.class);
    private final Download overlaysDownload = mock(Download.class);
    // the content of the map servers catalog at each scan
    private final List<String> scans = new ArrayList<>();

    @BeforeEach
    public void setUp() {
        maps = new File(directory, "mapservers.xml");
        overlays = new File(directory, "overlayservers.xml");
        when(downloadManager.queueForDownload(any(), eq("maps"), any(), any(), any())).thenReturn(mapsDownload);
        when(downloadManager.queueForDownload(any(), eq("overlays"), any(), any(), any())).thenReturn(overlaysDownload);
    }

    private static void write(File file, String content) {
        try {
            Files.writeString(file.toPath(), content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void downloadEndsWith(State mapsState, State overlaysState) {
        when(mapsDownload.getState()).thenReturn(mapsState);
        when(overlaysDownload.getState()).thenReturn(overlaysState);
        doAnswer(invocation -> {
            if (Succeeded.equals(mapsState))
                write(maps, "new");
            if (Succeeded.equals(overlaysState))
                write(overlays, "new");
            return null;
        }).when(downloadManager).waitForCompletion(any());
    }

    private boolean load() {
        return new TileServerCatalogLoader(downloadManager, () -> {
            try {
                scans.add(Files.readString(maps.toPath()));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }).load("maps", maps, "overlays", overlays);
    }

    @Test
    public void testNewCatalogIsScannedAfterTheOldOne() {
        write(maps, "old");
        write(overlays, "old");
        downloadEndsWith(Succeeded, NotModified);
        assertTrue(load());
        assertEquals(List.of("old", "new"), scans);
    }

    @Test
    public void testUnchangedCatalogIsScannedOnce() {
        write(maps, "old");
        write(overlays, "old");
        downloadEndsWith(NotModified, NotModified);
        assertTrue(load());
        assertEquals(List.of("old"), scans);
    }

    @Test
    public void testOfflineUsesTheOldCatalog() {
        write(maps, "old");
        write(overlays, "old");
        downloadEndsWith(Failed, Failed);
        assertTrue(load());
        assertEquals(List.of("old"), scans);
    }

    @Test
    public void testFirstStartScansAfterTheDownload() {
        downloadEndsWith(Succeeded, Succeeded);
        assertTrue(load());
        assertEquals(List.of("new"), scans);
    }

    @Test
    public void testFirstStartOfflineScansNothing() {
        downloadEndsWith(Failed, Failed);
        assertFalse(load());
        assertEquals(List.of(), scans);
    }

    @Test
    public void testTimeoutKeepsTheOldCatalog() {
        write(maps, "old");
        write(overlays, "old");
        doThrow(new IllegalStateException("timeout")).when(downloadManager).waitForCompletion(any());
        assertTrue(load());
        assertEquals(List.of("old"), scans);
    }
}
