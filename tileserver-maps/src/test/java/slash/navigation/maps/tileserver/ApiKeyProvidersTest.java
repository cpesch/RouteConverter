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
package slash.navigation.maps.tileserver;

import org.junit.jupiter.api.Test;
import slash.navigation.maps.tileserver.ApiKeyProviders.Usage;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.tileserver.ApiKeyProviders.MAPBOX;
import static slash.navigation.maps.tileserver.ApiKeyProviders.THUNDERFOREST;
import static slash.navigation.maps.tileserver.ApiKeyProviders.collect;

public class ApiKeyProvidersTest {
    private static final ApiKeyProvider CARTO = new ApiKeyProvider("carto", "CARTO", "api_key", "query", null,
            "https://carto.com/signup", null, "https://example.org/test.png", true);
    private static final ApiKeyProvider TOP_O_MAP = new ApiKeyProvider("topomap", "Top-O-Map", "apikey", "query", null,
            null, null, null, false);
    private static final ApiKeyProvider CATALOG_THUNDERFOREST = new ApiKeyProvider("thunderforest", "Thunderforest", "apikey",
            "query", null, "https://www.thunderforest.com/pricing/", null, "https://example.org/tf.png", false);

    private static TileServer server(String copyright, ApiKeyProvider provider) {
        return new TileServer("id", "Test", "https://#{host}/#{zoom}/#{tilex}/#{tiley}.png", null, List.of("tiles.example.org"),
                true, 0, 18, copyright, "Copyright", provider);
    }

    @Test
    public void testOldCatalogGetsSyntheticThunderforestAndMapboxCountedByCopyright() {
        List<Usage> usages = collect(List.of(server("thunderforest", null), server("Thunderforest", null),
                server("mapbox", null), server("openstreetmap", null)));
        assertEquals(List.of(new Usage(MAPBOX, 1), new Usage(THUNDERFOREST, 2)), usages);
    }

    @Test
    public void testEmptyCatalogStillListsThunderforestAndMapbox() {
        assertEquals(List.of(new Usage(MAPBOX, 0), new Usage(THUNDERFOREST, 0)), collect(List.of()));
    }

    @Test
    public void testCatalogProvidersAreDistinctCountedAndSortedByNameIgnoringCase() {
        List<Usage> usages = collect(List.of(server("x", TOP_O_MAP), server("x", CARTO), server("y", CARTO),
                server("openstreetmap", null)));
        assertEquals(List.of(new Usage(CARTO, 2), new Usage(MAPBOX, 0), new Usage(THUNDERFOREST, 0), new Usage(TOP_O_MAP, 1)), usages);
    }

    @Test
    public void testCatalogThunderforestWinsOverSyntheticAndCountsCopyrightRowsToo() {
        List<Usage> usages = collect(List.of(server("thunderforest", CATALOG_THUNDERFOREST), server("thunderforest", null)));
        Usage thunderforest = usages.get(1);
        assertSame(CATALOG_THUNDERFOREST, thunderforest.provider());
        assertEquals(2, thunderforest.count());
    }

    @Test
    public void testSyntheticProvidersAreTestable() {
        assertEquals("https://tile.thunderforest.com/cycle/0/0/0.png", THUNDERFOREST.testUrl());
        assertTrue(THUNDERFOREST.keyOptional());
        assertEquals("https://api.mapbox.com/v4/mapbox.satellite/0/0/0.png", MAPBOX.testUrl());
        assertFalse(MAPBOX.keyOptional());
    }
}
