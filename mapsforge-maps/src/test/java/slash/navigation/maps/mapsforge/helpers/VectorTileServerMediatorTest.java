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
package slash.navigation.maps.mapsforge.helpers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.maps.mapsforge.impl.VectorTileMap;
import slash.navigation.maps.tileserver.TileServer;
import slash.navigation.maps.vectortiles.VectorMapStyle;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static slash.navigation.maps.tileserver.TileServerMapManager.resolveCopyrightText;
import static slash.navigation.maps.tileserver.TileServerMapManager.retrieveCopyrightText;

/**
 * Tests for {@link VectorTileServerMediator}.
 *
 * @author Christian Pesch
 */

public class VectorTileServerMediatorTest {
    private static final String ID = "test-vector-server";
    private static final String OLD = "https://tiles.example/1/";
    private static final String NEW = "https://tiles.example/2/";

    private final ItemTableModel<TileServer> servers = new ItemTableModel<>(1);
    private final ItemTableModel<TileDownloadMap> maps = new ItemTableModel<>(1);
    private final VectorTileMap builtIn = new VectorTileMap(createStyle(ID, OLD));

    private static VectorMapStyle createStyle(String id, String tileUrl) {
        return tileUrl.startsWith("https://") ? new VectorMapStyle(id, "Test", 2, 19, "Built-in", tileUrl) : null;
    }

    private static TileServer createServer(String id, String urlPattern, boolean active) {
        return new TileServer(id, "Test", urlPattern, null, List.of("tiles.example"), active, 2, 19,
                "Michelin", retrieveCopyrightText("Michelin"));
    }

    private static TileServer createServer(String name, int minZoom, int maxZoom, String attribution) {
        return new TileServer(ID, name, "https://#{host}/1/", null, List.of("tiles.example"), true, minZoom, maxZoom,
                "Michelin", resolveCopyrightText("Michelin", attribution));
    }

    private VectorTileMap getMap() {
        assertEquals(1, maps.getRowCount());
        return (VectorTileMap) maps.getItem(0);
    }

    @BeforeEach
    public void setUp() {
        maps.addOrUpdateItem(builtIn);
        new VectorTileServerMediator(servers, maps, VectorTileServerMediatorTest::createStyle);
    }

    @Test
    public void testSameAddressKeepsTheMap() {
        servers.addOrUpdateItem(createServer(ID, "https://#{host}/1/", true));

        assertSame(builtIn, getMap());
    }

    @Test
    public void testNewAddressReplacesTheMap() {
        servers.addOrUpdateItem(createServer(ID, "https://#{host}/1/", true));
        servers.update(0, createServer(ID, "https://#{host}/2/", true));

        assertNotSame(builtIn, getMap());
        assertEquals(NEW, getMap().getStyle().styleJson());
    }

    @Test
    public void testServerThatIsThereAlready() {
        servers.addOrUpdateItem(createServer(ID, "https://#{host}/2/", true));
        ItemTableModel<TileDownloadMap> others = new ItemTableModel<>(1);
        others.addOrUpdateItem(builtIn);
        new VectorTileServerMediator(servers, others, VectorTileServerMediatorTest::createStyle);

        assertEquals(NEW, ((VectorTileMap) others.getItem(0)).getStyle().styleJson());
    }

    @Test
    public void testNameZoomLevelsAndAttribution() {
        servers.addOrUpdateItem(createServer("Other", 5, 17, "&copy; Other"));

        VectorTileMap map = getMap();
        assertEquals("Other", map.description());
        assertEquals(5, map.getZoomLevelMin());
        assertEquals(17, map.getZoomLevelMax());
        assertEquals("&copy; Other", map.getCopyrightText());
        assertEquals(OLD, map.getStyle().styleJson());
    }

    @Test
    public void testZoomLevelsOfTheStyleAreTheLimit() {
        servers.addOrUpdateItem(createServer("Test", 0, 25, "&copy; Other"));

        assertEquals(2, getMap().getZoomLevelMin());
        assertEquals(19, getMap().getZoomLevelMax());
    }

    @Test
    public void testMixedUpZoomLevels() {
        servers.addOrUpdateItem(createServer("Test", 12, 4, null));

        assertEquals(12, getMap().getZoomLevelMin());
        assertEquals(12, getMap().getZoomLevelMax());
    }

    @Test
    public void testWithoutAttributionTheBuiltInOneIsKept() {
        servers.addOrUpdateItem(createServer("Other", 2, 19, " "));

        assertEquals("Built-in", getMap().getCopyrightText());
    }

    @Test
    public void testInactiveServer() {
        servers.addOrUpdateItem(createServer(ID, "https://#{host}/1/", false));

        assertFalse(getMap().isActive());
    }

    @Test
    public void testUnusableAddressAndUnknownServer() {
        servers.addOrUpdateItem(createServer(ID, "ftp://#{host}/2/", true));
        servers.addOrUpdateItem(createServer("unknown", "https://#{host}/2/", true));

        assertSame(builtIn, getMap());
    }
}
