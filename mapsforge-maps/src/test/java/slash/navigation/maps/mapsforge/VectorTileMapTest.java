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
import org.junit.jupiter.api.Test;
import slash.navigation.datasources.DataSourceManager;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.vectortiles.VectorMapStyle;
import slash.navigation.maps.mapsforge.impl.VectorTileMap;
import slash.navigation.maps.tileserver.ApiKeyResolver.KeyState;
import slash.navigation.maps.tileserver.TileServer;
import slash.navigation.maps.tileserver.TileServerMapManager;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class VectorTileMapTest {
    // an id nobody has switched off: whether a map is active is read from the preferences of the user
    private static final String ID = "vector-tile-map-test";
    private static final VectorMapStyle STYLE = new VectorMapStyle(ID, "Vector Test", 2, 19,
            "<a href=\"https://example.org\">Example</a>", "{\"version\":8}");

    private MapsforgeMapManager manager;

    private MapsforgeMapManager createManager(List<VectorMapStyle> styles) {
        TileServerMapManager tileServerMapManager = mock(TileServerMapManager.class);
        when(tileServerMapManager.getAvailableMapsModel()).thenReturn(new ItemTableModel<TileServer>(1));
        when(tileServerMapManager.getAvailableVectorMapsModel()).thenReturn(new ItemTableModel<>(1));
        manager = new MapsforgeMapManager(mock(DataSourceManager.class), tileServerMapManager, styles);
        return manager;
    }

    @AfterEach
    public void tearDown() {
        if (manager != null)
            manager.dispose();
    }

    @Test
    public void vectorMapDescribesItsStyle() {
        VectorTileMap map = new VectorTileMap(STYLE);

        assertEquals(MapType.Vector, map.getType());
        assertEquals(ID, map.getUrl());
        assertEquals("Vector Test", map.description());
        assertEquals(STYLE.attribution(), map.getCopyrightText());
        assertEquals(Integer.valueOf(2), map.getZoomLevelMin());
        assertEquals(Integer.valueOf(19), map.getZoomLevelMax());
        assertSame(STYLE, map.getStyle());
        assertNull(map.getBoundingBox());
        assertEquals(KeyState.NOT_KEYED, map.getKeyState());
        assertNull(map.getProviderId());
        assertTrue(map.isActive());
    }

    @Test
    public void vectorMapIsAvailableRightAfterCreation() {
        createManager(List.of(STYLE));

        // the displayed map is restored by looking up its url among the available maps
        assertInstanceOf(VectorTileMap.class, manager.getAvailableMapsModel().getItemByUrl(ID));
        assertInstanceOf(VectorTileMap.class, manager.getAvailableOnlineMapsModel().getItemByUrl(ID));
    }

    @Test
    public void thereIsNoVectorMapWithoutStyles() {
        createManager(List.of());

        assertNull(manager.getAvailableMapsModel().getItemByUrl(ID));
    }

    @Test
    public void vectorMapsDoNotCountAsLoadedTileServers() {
        createManager(List.of(STYLE));

        assertFalse(manager.isDisplayedOnlineMapMissing());
    }
}
