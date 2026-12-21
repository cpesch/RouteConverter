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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static java.lang.String.CASE_INSENSITIVE_ORDER;
import static java.util.Comparator.comparing;
import static java.util.Locale.ROOT;

/**
 * Collects the distinct {@link ApiKeyProvider}s of the tile servers of a catalog, with the number of tile servers
 * that use each. Thunderforest and Mapbox are always listed, as their keys apply to rows of old or custom catalogs
 * by copyright as well.
 *
 * @author Christian Pesch
 */

public final class ApiKeyProviders {
    public static final String THUNDERFOREST_ID = "thunderforest";
    public static final String MAPBOX_ID = "mapbox";
    // without a key, Thunderforest serves a watermarked tile with 200, so the Test compares it with the keyed one
    static final ApiKeyProvider THUNDERFOREST = new ApiKeyProvider(THUNDERFOREST_ID, "Thunderforest", "apikey",
            ApiKeyResolver.PLACEMENT_QUERY, null, "https://www.thunderforest.com/docs/apikeys/", null,
            "https://tile.thunderforest.com/cycle/0/0/0.png", true);
    static final ApiKeyProvider MAPBOX = new ApiKeyProvider(MAPBOX_ID, "Mapbox", "access_token",
            ApiKeyResolver.PLACEMENT_QUERY, null, "https://console.mapbox.com/account/access-tokens/", null,
            "https://api.mapbox.com/v4/mapbox.satellite/0/0/0.png", false);

    public record Usage(ApiKeyProvider provider, int count) {
    }

    private ApiKeyProviders() {
    }

    /**
     * @return the provider id whose key a tile server uses, or null when it needs no key
     */
    static String providerId(TileServer server) {
        if (server.apiKeyProvider() != null)
            return server.apiKeyProvider().id();
        String copyright = server.copyright() != null ? server.copyright().toLowerCase(ROOT) : "";
        if (copyright.contains(THUNDERFOREST_ID))
            return THUNDERFOREST_ID;
        if (copyright.contains(MAPBOX_ID))
            return MAPBOX_ID;
        return null;
    }

    /**
     * @return one entry per provider id, sorted by name, ignoring case
     */
    public static List<Usage> collect(Collection<TileServer> servers) {
        Map<String, ApiKeyProvider> providers = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (TileServer server : servers) {
            String id = providerId(server);
            if (id == null)
                continue;
            if (server.apiKeyProvider() != null)
                providers.putIfAbsent(id, server.apiKeyProvider());
            counts.merge(id, 1, Integer::sum);
        }
        providers.putIfAbsent(THUNDERFOREST_ID, THUNDERFOREST);
        providers.putIfAbsent(MAPBOX_ID, MAPBOX);

        List<Usage> result = new ArrayList<>();
        for (ApiKeyProvider provider : providers.values())
            result.add(new Usage(provider, counts.getOrDefault(provider.id(), 0)));
        result.sort(comparing(usage -> usage.provider().name() != null ? usage.provider().name() : usage.provider().id(),
                CASE_INSENSITIVE_ORDER));
        return result;
    }
}
