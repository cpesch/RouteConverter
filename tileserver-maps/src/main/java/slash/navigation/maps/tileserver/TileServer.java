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

import slash.navigation.maps.item.Item;

import java.util.List;

import static slash.common.io.Files.asLogString;

/**
 * Description of a tile server that serves an online map; {@code apiKeyProvider} is null when it needs no key.
 *
 * @author Christian Pesch
 */

public record TileServer(String id, String description, String urlPattern, String hidpiUrlPattern, List<String> hosts, boolean active,
                         int minZoom, int maxZoom, String copyright, String copyrightText,
                         ApiKeyProvider apiKeyProvider) implements Item {

    public TileServer(String id, String description, String urlPattern, String hidpiUrlPattern, List<String> hosts, boolean active,
                      int minZoom, int maxZoom, String copyright, String copyrightText) {
        this(id, description, urlPattern, hidpiUrlPattern, hosts, active, minZoom, maxZoom, copyright, copyrightText, null);
    }

    public String getUrl() {
        return asLogString(hosts());
    }
}
