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
package slash.navigation.maps.mapsforge.impl;

import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.map.datastore.MapDataStore;
import org.mapsforge.map.datastore.MultiMapDataStore;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.MapType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

import static org.mapsforge.map.datastore.MultiMapDataStore.DataPolicy.DEDUPLICATE;
import static slash.navigation.maps.mapsforge.MapType.Mapsforge;
import static slash.navigation.maps.mapsforge.helpers.MapUtil.toBoundingBox;

/**
 * A {@link LocalMap} that renders several {@link MapsforgeFileMap}s of one provider as one map.
 * <p>
 * It only borrows its maps: they stay in the list of the available maps, which opens and closes them.
 *
 * @author Christian Pesch
 */

public class MapsforgeMapSet extends LocaleResourceImpl implements LocalMap {
    private static final String URL_PREFIX = "mapset:";

    private final List<MapsforgeFileMap> maps;

    private MapsforgeMapSet(List<MapsforgeFileMap> maps) {
        super(createDescription(maps), createUrl(maps), maps.get(0).getCopyrightText());
        this.maps = maps;
    }

    /**
     * @param maps at least two different maps in any order
     */
    public static MapsforgeMapSet of(Collection<MapsforgeFileMap> maps) {
        List<MapsforgeFileMap> sorted = maps.stream().
                distinct().
                sorted(Comparator.comparing(MapsforgeMapSet::getName, String.CASE_INSENSITIVE_ORDER).
                        thenComparing(MapsforgeFileMap::getUrl)).
                toList();
        if (sorted.size() < 2)
            throw new IllegalArgumentException("Map set needs at least two maps, but got " + sorted);
        return new MapsforgeMapSet(sorted);
    }

    public static boolean isMapSetUrl(String url) {
        return url != null && url.startsWith(URL_PREFIX);
    }

    private static String getName(MapsforgeFileMap map) {
        String description = map.description();
        return description.substring(description.lastIndexOf('/') + 1);
    }

    private static String createDescription(List<MapsforgeFileMap> maps) {
        return getName(maps.get(0)) + " + " + (maps.size() - 1);
    }

    // the URL also names the directory of the tile cache: the URLs of all maps would be too long for that
    private static String createUrl(List<MapsforgeFileMap> maps) {
        String urls = maps.stream().map(MapsforgeFileMap::getUrl).sorted().collect(Collectors.joining("\n"));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(urls.getBytes(StandardCharsets.UTF_8));
            return URL_PREFIX + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform supports SHA-1", e);
        }
    }

    public List<MapsforgeFileMap> getMaps() {
        return maps;
    }

    /**
     * @return the maps of a map set, a single {@link MapsforgeFileMap} itself or an empty list for every other map
     */
    public static List<MapsforgeFileMap> getMapsforgeFileMaps(LocalMap map) {
        if (map instanceof MapsforgeMapSet mapSet)
            return mapSet.getMaps();
        return map instanceof MapsforgeFileMap fileMap && fileMap.getType() == Mapsforge ? List.of(fileMap) : List.of();
    }

    public MapType getType() {
        return Mapsforge;
    }

    public String getProvider() {
        return maps.get(0).getProvider();
    }

    public Integer getZoomLevelMin() {
        return null;
    }

    public Integer getZoomLevelMax() {
        return null;
    }

    public slash.navigation.common.BoundingBox getBoundingBox() {
        return toBoundingBox(maps.stream().
                map(map -> map.getMapFile().boundingBox()).
                reduce(BoundingBox::extendBoundingBox).
                orElseThrow());
    }

    /**
     * Creates a new store over all maps. The bounding boxes of neighbouring countries overlap, so a tile at
     * the border needs the data of all maps that touch it, without the objects that are in more than one.
     */
    public MapDataStore createMapDataStore() {
        MultiMapDataStore mapDataStore = new MultiMapDataStore(DEDUPLICATE);
        for (int i = 0; i < maps.size(); i++)
            mapDataStore.addMapDataStore(maps.get(i).getMapFile(), i == 0, i == 0);
        return mapDataStore;
    }

    public void close() {
        // intentionally left empty since the maps are only borrowed
    }

    public void delete() {
        throw new UnsupportedOperationException("Delete the maps of a map set one by one");
    }

    public String toString() {
        return getClass().getSimpleName() + "[url=" + getUrl() + ", maps=" + maps + "]";
    }
}
