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
package slash.navigation.maps.mapsforge;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.datasources.DataSourceManager;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;
import slash.navigation.maps.tileserver.TileServerMapManager;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static slash.navigation.maps.mapsforge.MapsforgeMapManager.isMissingOnlineMap;

public class MapsforgeMapManagerOfflineMapsTest {
    @TempDir
    public File directory;
    private MapsforgeMapManager mapManager;

    private static class ClosableMap extends MapsforgeFileMap {
        private boolean closed;

        private ClosableMap(File file) {
            super(file.getName(), file.toURI().toString(), file, "provider", "OpenStreetMap");
        }

        public synchronized void close() {
            closed = true;
            super.close();
        }
    }

    @BeforeEach
    public void setUp() {
        TileServerMapManager tileServerMapManager = mock(TileServerMapManager.class);
        when(tileServerMapManager.getAvailableMapsModel()).thenReturn(new ItemTableModel<>(1));
        when(tileServerMapManager.getAvailableVectorMapsModel()).thenReturn(new ItemTableModel<>(1));
        mapManager = new MapsforgeMapManager(mock(DataSourceManager.class), tileServerMapManager);
    }

    @AfterEach
    public void tearDown() {
        mapManager.dispose();
    }

    private ClosableMap scan(String name, String content) throws IOException {
        File file = new File(directory, name);
        Files.writeString(file.toPath(), content);
        // the time of the last change could be the same if a test changes a file quickly
        assertTrue(file.setLastModified(1_700_000_000_000L));
        return new ClosableMap(file);
    }

    private List<LocalMap> availableMaps() {
        return List.copyOf(mapManager.getAvailableOfflineMapsModel().getItems());
    }

    @Test
    public void testRescanKeepsUnchangedMaps() throws IOException {
        ClosableMap first = scan("a.map", "a");
        mapManager.replaceOfflineMaps(List.of(first), null);

        ClosableMap second = scan("b.map", "b");
        mapManager.replaceOfflineMaps(List.of(second, scan("a.map", "a")), null);

        assertEquals(List.of(first, second), availableMaps());
        assertFalse(first.closed);
    }

    @Test
    public void testRescanClosesChangedAndMissingMaps() throws IOException {
        ClosableMap changed = scan("a.map", "a");
        ClosableMap missing = scan("b.map", "b");
        mapManager.replaceOfflineMaps(List.of(changed, missing), null);

        ClosableMap update = scan("a.map", "a new version");
        mapManager.replaceOfflineMaps(List.of(update), null);

        assertEquals(List.of(update), availableMaps());
        assertTrue(changed.closed);
        assertTrue(missing.closed);
        assertFalse(update.closed);
    }

    @Test
    public void testRescanDoesNotCloseTheDisplayedMaps() throws IOException {
        ClosableMap a = scan("a.map", "a");
        ClosableMap b = scan("b.map", "b");
        ClosableMap c = scan("c.map", "c");
        mapManager.replaceOfflineMaps(List.of(a, b, c), null);

        mapManager.replaceOfflineMaps(List.of(), MapsforgeMapSet.of(List.of(a, b)));

        assertFalse(a.closed);
        assertFalse(b.closed);
        assertTrue(c.closed);

        mapManager.replaceOfflineMaps(List.of(a), null);
        mapManager.replaceOfflineMaps(List.of(), a);
        assertFalse(a.closed);
    }

    @Test
    public void testRescanFiresASingleEvent() throws IOException {
        mapManager.replaceOfflineMaps(List.of(scan("a.map", "a"), scan("b.map", "b")), null);
        int[] events = {0};
        mapManager.getAvailableMapsModel().addTableModelListener(e -> events[0]++);

        mapManager.replaceOfflineMaps(List.of(scan("a.map", "a"), scan("b.map", "b"), scan("c.map", "c")), null);

        assertEquals(1, events[0]);
    }

    @Test
    public void testFindsMapSet() throws IOException {
        ClosableMap a = scan("a.map", "a");
        ClosableMap b = scan("b.map", "b");
        ClosableMap c = scan("c.map", "c");
        String storedUrls = a.getUrl() + "\n" + b.getUrl();
        assertNull(mapManager.findMapSet(storedUrls));

        mapManager.replaceOfflineMaps(List.of(a, b, c), null);
        LocalMap found = mapManager.findMapSet(storedUrls);
        assertEquals(List.of(a, b), assertInstanceOf(MapsforgeMapSet.class, found).getMaps());
        // the map view compares the instances to find out if it has to render again
        assertSame(found, mapManager.findMapSet(storedUrls));

        ClosableMap update = scan("b.map", "a new version");
        mapManager.replaceOfflineMaps(List.of(a, update, c), found);
        LocalMap updated = mapManager.findMapSet(storedUrls);
        assertNotSame(found, updated);
        assertEquals(List.of(a, update), assertInstanceOf(MapsforgeMapSet.class, updated).getMaps());

        mapManager.replaceOfflineMaps(List.of(a, c), null);
        assertSame(a, mapManager.findMapSet(storedUrls));
        assertNull(mapManager.findMapSet(""));
    }

    @Test
    public void testMapSetIsNotAMissingOnlineMap() {
        assertFalse(isMissingOnlineMap("mapset:0123", List.of("https://a/tiles"), "https://openstreetmap.org/tiles"));
    }

    @Test
    public void testStoredMapSetIsFoundAgain() throws IOException {
        ClosableMap a = scan("a.map", "a");
        ClosableMap b = scan("b.map", "b");
        mapManager.replaceOfflineMaps(List.of(a, b, scan("c.map", "c")), null);
        MapsforgeMapSet mapSet = MapsforgeMapSet.of(List.of(b, a));

        LocalMap found = mapManager.findMapSet(MapsforgeMapManager.toStoredUrls(mapSet));

        assertEquals(mapSet.getUrl(), found.getUrl());
        assertEquals(mapSet.getMaps(), assertInstanceOf(MapsforgeMapSet.class, found).getMaps());
    }

    @Test
    public void testMapSetIsSelectableBeforeTheAvailableMaps() throws IOException {
        ClosableMap a = scan("a.map", "a");
        ClosableMap b = scan("b.map", "b");
        mapManager.replaceOfflineMaps(List.of(a, b), null);
        int availableMaps = mapManager.getAvailableMapsModel().getRowCount();
        String storedUrls = a.getUrl() + "\n" + b.getUrl();

        mapManager.updateMapSets(storedUrls);
        assertSame(mapManager.findMapSet(storedUrls), mapManager.getSelectableMapsModel().getItem(0));
        assertSame(a, mapManager.getSelectableMapsModel().getItem(1));
        assertEquals(availableMaps + 1, mapManager.getSelectableMapsModel().getRowCount());
        // the available maps don't change, the map view listens to them
        assertEquals(availableMaps, mapManager.getAvailableMapsModel().getRowCount());

        // a single map is no map set
        mapManager.updateMapSets(a.getUrl());
        assertEquals(availableMaps, mapManager.getSelectableMapsModel().getRowCount());
    }
}
