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

/**
 * Collects the distinct {@link ApiKeyProvider}s of the tile servers of a catalog, with the number of tile servers
 * that use each.
 *
 * @author Christian Pesch
 */

public final class ApiKeyProviders {
    public record Usage(ApiKeyProvider provider, int count) {
    }

    private ApiKeyProviders() {
    }

    /**
     * @return one entry per provider id, sorted by name, ignoring case
     */
    public static List<Usage> collect(Collection<TileServer> servers) {
        Map<String, ApiKeyProvider> providers = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (TileServer server : servers) {
            ApiKeyProvider provider = server.apiKeyProvider();
            if (provider == null)
                continue;
            providers.putIfAbsent(provider.id(), provider);
            counts.merge(provider.id(), 1, Integer::sum);
        }

        List<Usage> result = new ArrayList<>();
        for (ApiKeyProvider provider : providers.values())
            result.add(new Usage(provider, counts.get(provider.id())));
        result.sort(comparing(usage -> usage.provider().name() != null ? usage.provider().name() : usage.provider().id(),
                CASE_INSENSITIVE_ORDER));
        return result;
    }
}
