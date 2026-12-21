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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;

import static java.util.Locale.ROOT;
import static slash.common.io.Transfer.trim;

/**
 * Resolves the API key of a {@link TileServer}: from its {@link ApiKeyProvider} when the catalog names one, else
 * from the copyright for Thunderforest and Mapbox rows of custom or old catalogs.
 *
 * @author Christian Pesch
 */

public final class ApiKeyResolver {
    public static final String PLACEMENT_QUERY = "query";
    public static final String PLACEMENT_HEADER = "header";
    public static final String PLACEMENT_BASIC = "basic";
    public static final String PLACEMENT_TEMPLATE = "template";

    /**
     * A key and how to send it; never log it.
     */
    public record ResolvedKey(String key, String parameter, String placement, String headerPrefix) {
        @Override
        public String toString() {
            return "ResolvedKey[parameter=" + parameter + ", placement=" + placement + "]";
        }
    }

    /**
     * Whether a tile server needs a key and whether one is stored.
     */
    public enum KeyState {
        /** the tile server needs no key */
        NOT_KEYED,
        /** the tile server needs a key and none is stored */
        MISSING,
        /** no key is stored, but the provider serves watermarked tiles without one */
        WATERMARK,
        /** a key is stored */
        PRESENT
    }

    private ApiKeyResolver() {
    }

    /**
     * @return the provider whose key a tile server uses: its catalog provider, else the built-in Thunderforest or
     * Mapbox provider matched by copyright, else null when it needs no key
     */
    static ApiKeyProvider provider(TileServer server) {
        if (server.apiKeyProvider() != null)
            return server.apiKeyProvider();
        String copyright = server.copyright() != null ? server.copyright().toLowerCase(ROOT) : "";
        if (copyright.contains(ApiKeyProviders.THUNDERFOREST_ID))
            return ApiKeyProviders.THUNDERFOREST;
        if (copyright.contains(ApiKeyProviders.MAPBOX_ID))
            return ApiKeyProviders.MAPBOX;
        return null;
    }

    /**
     * @return the id of the provider whose key a tile server uses, or null when it needs no key
     */
    public static String providerId(TileServer server) {
        ApiKeyProvider provider = provider(server);
        return provider != null ? provider.id() : null;
    }

    /**
     * @param keyLookup returns the key stored for a provider id, or null
     */
    public static KeyState keyState(TileServer server, Function<String, String> keyLookup) {
        ApiKeyProvider provider = provider(server);
        if (provider == null)
            return KeyState.NOT_KEYED;
        if (trim(keyLookup.apply(provider.id())) != null)
            return KeyState.PRESENT;
        return provider.keyOptional() ? KeyState.WATERMARK : KeyState.MISSING;
    }

    /**
     * @param keyLookup returns the key stored for a provider id, or null
     * @return the key and how to send it, or null when the tile server needs no key or none is stored
     */
    public static ResolvedKey resolve(TileServer server, Function<String, String> keyLookup) {
        ApiKeyProvider provider = server.apiKeyProvider();
        if (provider != null) {
            String key = trim(keyLookup.apply(provider.id()));
            if (key == null)
                return null;
            String placement = trim(provider.placement());
            return new ResolvedKey(key, provider.parameter(), placement != null ? placement : PLACEMENT_QUERY, provider.headerPrefix());
        }

        String copyright = server.copyright() != null ? server.copyright().toLowerCase(ROOT) : "";
        if (copyright.contains("thunderforest"))
            return resolveLegacy(keyLookup, "thunderforest", "apikey");
        if (copyright.contains("mapbox"))
            return resolveLegacy(keyLookup, "mapbox", "access_token");
        return null;
    }

    private static ResolvedKey resolveLegacy(Function<String, String> keyLookup, String providerId, String parameter) {
        String key = trim(keyLookup.apply(providerId));
        return key != null ? new ResolvedKey(key, parameter, PLACEMENT_QUERY, null) : null;
    }

    public static String appendApiKey(String url, String apiKey, String parameter) {
        if (apiKey == null)
            return url;
        String encodedApiKey = URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
        return url + (url.contains("?") ? "&" : "?") + parameter + "=" + encodedApiKey;
    }

    /**
     * Identify compliantly to tile providers (esp. OpenStreetMap's usage policy); never masquerade as a browser.
     * Resolved on every call: the version comes from the "rest" system property, which is set during startup.
     */
    public static String userAgent() {
        return "RouteConverter/" + System.getProperty("rest", "3.0") + " (+https://www.routeconverter.com/)";
    }
}
