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
package slash.navigation.maps.mapsforge.impl;

import org.junit.jupiter.api.Test;
import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.Tag;
import org.mapsforge.core.model.Tile;
import org.mapsforge.map.datastore.MapDataStore;
import org.mapsforge.map.datastore.MapReadResult;
import org.mapsforge.map.datastore.PointOfInterest;
import org.mapsforge.map.reader.MapFile;

import java.util.List;

import static java.util.Collections.nCopies;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static slash.navigation.maps.mapsforge.MapType.Mapsforge;
import static slash.navigation.maps.mapsforge.impl.MapsforgeMapSet.isMapSetUrl;

public class MapsforgeMapSetTest {
    private static final Tile TILE = new Tile(0, 0, (byte) 0, 256);

    private final MapsforgeFileMap germany = map("mapsforge5/europe/germany.map", new BoundingBox(47, 5, 55, 15), 10);
    private final MapsforgeFileMap austria = map("mapsforge5/europe/austria.map", new BoundingBox(46, 9, 49, 17), 11);
    private final MapsforgeFileMap france = map("mapsforge5/europe/France.map", new BoundingBox(41, -5, 51, 9), 12);

    private static MapsforgeFileMap map(String description, BoundingBox boundingBox, int ownLatitude) {
        MapReadResult readResult = new MapReadResult();
        // the same object at the border is in all maps, the other one in a single map only
        readResult.pois.add(poi(48));
        readResult.pois.add(poi(ownLatitude));

        MapFile mapFile = mock(MapFile.class);
        when(mapFile.boundingBox()).thenReturn(boundingBox);
        when(mapFile.startPosition()).thenReturn(new LatLong(ownLatitude, 0));
        when(mapFile.startZoomLevel()).thenReturn((byte) ownLatitude);
        when(mapFile.supportsTile(any())).thenReturn(true);
        when(mapFile.readMapData(any(Tile.class))).thenReturn(readResult);

        MapsforgeFileMap map = mock(MapsforgeFileMap.class);
        when(map.description()).thenReturn(description);
        when(map.getUrl()).thenReturn("file:/maps/" + description);
        when(map.getProvider()).thenReturn("mapsforge5");
        when(map.getCopyrightText()).thenReturn("OpenStreetMap");
        when(map.getMapFile()).thenReturn(mapFile);
        return map;
    }

    private static PointOfInterest poi(int latitude) {
        return new PointOfInterest((byte) 0, List.of(new Tag("name", "poi" + latitude)), new LatLong(latitude, 7));
    }

    @Test
    public void testDescribesItsMaps() {
        MapsforgeMapSet mapSet = MapsforgeMapSet.of(List.of(germany, france, austria));

        assertEquals("austria.map + 2", mapSet.description());
        assertEquals(List.of(austria, france, germany), mapSet.getMaps());
        assertEquals(Mapsforge, mapSet.getType());
        assertEquals("mapsforge5", mapSet.getProvider());
        assertEquals("OpenStreetMap", mapSet.getCopyrightText());
        assertEquals(new slash.navigation.common.BoundingBox(17.0, 55.0, -5.0, 41.0), mapSet.getBoundingBox());
    }

    @Test
    public void testUrlDependsOnTheMapsButNotOnTheirOrder() {
        String url = MapsforgeMapSet.of(List.of(germany, france, austria)).getUrl();

        assertTrue(url.matches("mapset:[0-9a-f]{40}"), url);
        assertEquals(url, MapsforgeMapSet.of(List.of(austria, germany, france)).getUrl());
        assertNotEquals(url, MapsforgeMapSet.of(List.of(austria, germany)).getUrl());
    }

    @Test
    public void testIsMapSetUrl() {
        assertTrue(isMapSetUrl("mapset:0123"));
        assertFalse(isMapSetUrl("file:/maps/germany.map"));
        assertFalse(isMapSetUrl(null));
    }

    @Test
    public void testNeedsTwoDifferentMaps() {
        assertThrows(IllegalArgumentException.class, () -> MapsforgeMapSet.of(List.of()));
        assertThrows(IllegalArgumentException.class, () -> MapsforgeMapSet.of(nCopies(2, germany)));
        // MultiMapDataStore refuses to add the same map twice
        assertEquals(2, MapsforgeMapSet.of(List.of(germany, austria, germany)).getMaps().size());
    }

    @Test
    public void testMapDataStoreMergesTheMapsWithoutDuplicates() {
        MapDataStore mapDataStore = MapsforgeMapSet.of(List.of(germany, france, austria)).createMapDataStore();

        assertEquals(new BoundingBox(41, -5, 55, 17), mapDataStore.boundingBox());
        assertEquals(new LatLong(11, 0), mapDataStore.startPosition());
        List<Double> latitudes = mapDataStore.readMapData(TILE).pois.stream().map(poi -> poi.position.latitude).sorted().toList();
        assertEquals(List.of(10.0, 11.0, 12.0, 48.0), latitudes);
    }

    @Test
    public void testDoesNotCloseOrDeleteItsMaps() throws Exception {
        MapsforgeMapSet mapSet = MapsforgeMapSet.of(List.of(germany, austria));

        mapSet.createMapDataStore().close();
        mapSet.close();
        assertThrows(UnsupportedOperationException.class, mapSet::delete);

        for (MapsforgeFileMap map : mapSet.getMaps()) {
            verify(map, never()).close();
            verify(map, never()).delete();
        }
    }
}
