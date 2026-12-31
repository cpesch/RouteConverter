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
import static slash.navigation.maps.tileserver.ApiKeyProviders.collect;

public class ApiKeyProvidersTest {
    private static final ApiKeyProvider CARTO = new ApiKeyProvider("carto", "CARTO", "api_key", "query", null,
            "https://carto.com/signup", null, "https://example.org/test.png", true);
    private static final ApiKeyProvider TOP_O_MAP = new ApiKeyProvider("topomap", "Top-O-Map", "apikey", "query", null,
            null, null, null, false);

    private static TileServer server(String copyright, ApiKeyProvider provider) {
        return new TileServer("id", "Test", "https://#{host}/#{zoom}/#{tilex}/#{tiley}.png", null, List.of("tiles.example.org"),
                true, 0, 18, copyright, "Copyright", provider);
    }

    @Test
    public void testCatalogProvidersAreDistinctCountedAndSortedByNameIgnoringCase() {
        List<Usage> usages = collect(List.of(server("x", TOP_O_MAP), server("x", CARTO), server("y", CARTO),
                server("openstreetmap", null)));
        assertEquals(List.of(new Usage(CARTO, 2), new Usage(TOP_O_MAP, 1)), usages);
    }

    @Test
    public void testServersWithoutProviderListNone() {
        assertEquals(List.of(), collect(List.of()));
        assertEquals(List.of(), collect(List.of(server("Thunderforest", null), server("Mapbox", null))));
    }
}
