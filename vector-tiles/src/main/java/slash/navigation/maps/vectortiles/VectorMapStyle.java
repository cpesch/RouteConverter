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
package slash.navigation.maps.vectortiles;

/**
 * A map drawn from vector tiles: a MapLibre style and what the user interface needs to know about it.
 *
 * @param id          the stable identifier, used as preference key and cache id
 * @param description the name shown in the map selector
 * @param attribution the copyright text shown in the map selector, may contain HTML links
 * @param styleJson   the MapLibre style document, version 8
 * @author Christian Pesch
 */

public record VectorMapStyle(String id, String description, int minimumZoom, int maximumZoom,
                             String attribution, String styleJson) {
    /**
     * RouteConverter's addition to the metadata of a layer with texts: if true, a name that would cross
     * the edge of a tile is moved into the tile instead of left out. For the few names that must not be
     * missing, like those of countries and large cities.
     */
    public static final String KEEP_IN_TILE = "routeconverter:keep-in-tile";
}
