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
package slash.navigation.maps.mapsforge;

import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;

import java.util.Collection;

/**
 * Says whether several {@link LocalMap}s can be displayed together as one map and, if not, why.
 *
 * @author Christian Pesch
 */

public enum MapCombination {
    POSSIBLE,
    /** Only {@code .map} files can be combined, for example no {@code .mbtiles} files. */
    OTHER_TYPE,
    /** A map directly in the maps directory: the folder of a map is the only hint which themes fit. */
    NO_FOLDER,
    /** The maps are from different folders: a theme for the maps of one provider rarely fits another's. */
    DIFFERENT_FOLDERS,
    TOO_MANY;

    public static final int MAXIMUM_MAPS = 16;

    /**
     * @return {@link #POSSIBLE} for a single map or none, too
     */
    public static MapCombination of(Collection<? extends LocalMap> maps) {
        if (maps.size() < 2)
            return POSSIBLE;
        if (!maps.stream().allMatch(MapsforgeFileMap.class::isInstance))
            return OTHER_TYPE;
        if (!maps.stream().allMatch(map -> map.description().contains("/")))
            return NO_FOLDER;
        if (maps.stream().map(LocalMap::getProvider).distinct().count() > 1)
            return DIFFERENT_FOLDERS;
        return maps.size() > MAXIMUM_MAPS ? TOO_MANY : POSSIBLE;
    }
}
