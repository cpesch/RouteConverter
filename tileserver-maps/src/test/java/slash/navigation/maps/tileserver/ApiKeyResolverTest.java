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
import slash.navigation.maps.tileserver.ApiKeyResolver.ResolvedKey;

import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.tileserver.ApiKeyResolver.appendApiKey;
import static slash.navigation.maps.tileserver.ApiKeyResolver.resolve;
import static slash.navigation.maps.tileserver.ApiKeyResolver.userAgent;

public class ApiKeyResolverTest {
    private static final ApiKeyProvider STADIA = new ApiKeyProvider("stadia", "Stadia Maps", "Authorization", "header",
            "Stadia-Auth ", "https://example.org/signup", null, null, false);

    private static TileServer server(String copyright, ApiKeyProvider provider) {
        return new TileServer("id", "Test", "https://#{host}/#{zoom}/#{tilex}/#{tiley}.png", null, List.of("tiles.example.org"),
                true, 0, 18, copyright, "Copyright", provider);
    }

    private static Function<String, String> keys(String id, String key) {
        return requested -> id.equals(requested) ? key : null;
    }

    @Test
    public void testProviderWithKeyResolvesTheProvidersParameterAndPlacement() {
        ResolvedKey key = resolve(server("Stadia", STADIA), keys("stadia", "k"));
        assertEquals("k", key.key());
        assertEquals("Authorization", key.parameter());
        assertEquals("header", key.placement());
        assertEquals("Stadia-Auth ", key.headerPrefix());
    }

    @Test
    public void testProviderWithoutKeyResolvesNothing() {
        assertNull(resolve(server("Stadia", STADIA), keys("other", "k")));
    }

    @Test
    public void testProviderWithBlankKeyResolvesNothing() {
        assertNull(resolve(server("Stadia", STADIA), keys("stadia", "  ")));
    }

    @Test
    public void testProviderWithoutPlacementDefaultsToQuery() {
        ApiKeyProvider provider = new ApiKeyProvider("p", "P", "key", null, null, null, null, null, false);
        assertEquals("query", resolve(server("P", provider), keys("p", "k")).placement());
    }

    @Test
    public void testProviderWinsOverTheCopyright() {
        ResolvedKey key = resolve(server("Thunderforest", STADIA), id -> "k");
        assertEquals("header", key.placement());
    }

    @Test
    public void testThunderforestCopyrightWithoutProviderUsesApikey() {
        ResolvedKey key = resolve(server("Thunderforest", null), keys("thunderforest", "k"));
        assertEquals("k", key.key());
        assertEquals("apikey", key.parameter());
        assertEquals("query", key.placement());
    }

    @Test
    public void testMapboxCopyrightWithoutProviderUsesAccessToken() {
        ResolvedKey key = resolve(server("Mapbox", null), keys("mapbox", "k"));
        assertEquals("access_token", key.parameter());
        assertEquals("query", key.placement());
    }

    @Test
    public void testOtherCopyrightWithoutProviderResolvesNothing() {
        assertNull(resolve(server("OpenStreetMap", null), id -> "k"));
        assertNull(resolve(server(null, null), id -> "k"));
    }

    @Test
    public void testLegacyCopyrightWithoutKeyResolvesNothing() {
        assertNull(resolve(server("Thunderforest", null), id -> null));
    }

    @Test
    public void testResolvedKeyDoesNotPrintTheKey() {
        assertFalse(resolve(server("Thunderforest", null), id -> "secret-key").toString().contains("secret-key"));
    }

    @Test
    public void testAppendApiKey() {
        assertEquals("https://example.com/tile", appendApiKey("https://example.com/tile", null, "apikey"));
        assertEquals("https://example.com/tile?apikey=k", appendApiKey("https://example.com/tile", "k", "apikey"));
        assertEquals("https://example.com/tile?a=b&access_token=k", appendApiKey("https://example.com/tile?a=b", "k", "access_token"));
    }

    @Test
    public void testAppendApiKeyEncodesTheKey() {
        assertEquals("https://example.com/tile?key=a%26b%3Dc+d", appendApiKey("https://example.com/tile", "a&b=c d", "key"));
    }

    @Test
    public void testUserAgentNamesRouteConverter() {
        assertTrue(userAgent().startsWith("RouteConverter/"));
    }
}
