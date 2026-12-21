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

/**
 * The provider of the API key a {@link TileServer} needs, as the catalog's {@code <apiKey>} describes it.
 *
 * @param id          the provider id, which names the key in the {@link slash.common.helpers.APIKeyRegistry}
 * @param name        the provider name shown to the user
 * @param parameter   the query parameter, header or placeholder that carries the key
 * @param placement   one of {@code query}, {@code header}, {@code basic} or {@code template}
 * @param keyOptional whether the tile server serves tiles without a key, too
 * @author Christian Pesch
 */

public record ApiKeyProvider(String id, String name, String parameter, String placement, String headerPrefix,
                             String signupUrl, String termsUrl, String testUrl, boolean keyOptional) {
}
