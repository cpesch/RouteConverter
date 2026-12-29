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
package slash.navigation.pois.mapsforge;

import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.Tag;
import org.mapsforge.core.model.Tile;
import org.mapsforge.core.util.MercatorProjection;
import org.mapsforge.map.datastore.MapReadResult;
import org.mapsforge.map.datastore.PointOfInterest;
import org.mapsforge.map.datastore.Way;
import org.mapsforge.map.reader.MapFile;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.NavigationPosition;
import slash.navigation.geocoding.CategorizedNavigationPosition;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.util.Collections.emptyList;
import static slash.navigation.maps.mapsforge.helpers.MapUtil.toBoundingBox;
import static slash.navigation.pois.mapsforge.MapsforgeGeocodingHelper.*;
import static slash.navigation.pois.mapsforge.MapsforgeTagMatcher.*;

/**
 * Searches embedded named features directly from Mapsforge {@code .map} files.
 * This class owns map-file tile queries, POI/way matching, result ranking and reverse lookup.
 *
 * @author Christian Pesch
 */
class MapsforgeMapLookup {
    static final int MAX_RESULTS = 50;
    static final int MAX_TILES_TO_QUERY = 256;
    static final int TARGET_QUERY_ZOOM = 14;
    static final int MIN_QUERY_ZOOM = 0;
    static final int REVERSE_LOOKUP_RADIUS_METERS = 1000;
    private static final int TILE_SIZE = 256;

    List<CategorizedNavigationPosition> search(List<MapFile> mapFiles, String query, BoundingBox bounds, NavigationPosition center) {
        return searchMatches(mapFiles, bounds, query, center, true).stream()
                .distinct()
                .limit(MAX_RESULTS)
                .map(FeatureMatch::position)
                .toList();
    }

    String lookup(List<MapFile> mapFiles, NavigationPosition position) {
        BoundingBox searchBounds = createBoundsAround(position, REVERSE_LOOKUP_RADIUS_METERS);
        List<FeatureMatch> matches = searchMatches(mapFiles, searchBounds, null, position, false);
        if (matches.isEmpty())
            return null;

        FeatureMatch nearest = matches.get(0);
        return nearest.distanceMeters() <= REVERSE_LOOKUP_RADIUS_METERS ? nearest.description() : null;
    }

    /**
     * A {@code .map} file has no category table, but its header lists every tag its POIs carry.
     * The category tags among those of all files become the categories: their key as the top-level category,
     * {@code key=value} below it.
     */
    List<PoiCategory> readCategories(List<MapFile> mapFiles) {
        Map<String, Set<String>> valuesByKey = new TreeMap<>();
        for (MapFile mapFile : mapFiles) {
            Tag[] poiTags = readPoiTags(mapFile);
            if (poiTags == null)
                continue;
            for (Tag tag : poiTags) {
                // variable values like ele=%f are placeholders, not categories
                if (tag == null || !isCategoryKey(tag.key) || tag.value == null || tag.value.isBlank() || tag.value.startsWith("%"))
                    continue;
                valuesByKey.computeIfAbsent(tag.key, key -> new TreeSet<>()).add(tag.value);
            }
        }

        List<PoiCategory> result = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : valuesByKey.entrySet()) {
            String key = entry.getKey();
            List<PoiCategory> values = entry.getValue().stream()
                    .map(value -> new PoiCategory(key + "=" + value, asLabel(value), emptyList()))
                    .toList();
            result.add(new PoiCategory(key, asLabel(key), values));
        }
        return result;
    }

    // package-private for testing: only the map file reader itself can create a MapFileInfo
    Tag[] readPoiTags(MapFile mapFile) {
        return mapFile.getMapFileInfo().poiTags;
    }

    byte readMaximumZoomLevel(MapFile mapFile) {
        return mapFile.getMapFileInfo().zoomLevelMax;
    }

    private static String asLabel(String tagPart) {
        return tagPart.replace('_', ' ');
    }

    /**
     * Finds the POIs of the selected categories within the bounds: at most {@code limitPerGroup}
     * per tag key, those nearest to the center of the bounds first. Reads at the highest zoom level
     * of a file since a query only returns the POIs that appear up to its zoom level, and most
     * appear late. Ways are left out: named ones are mostly streets, the overlay shows places.
     */
    CategoryPoiResult searchCategories(List<MapFile> mapFiles, BoundingBox bounds, Set<String> keys, int limitPerGroup) {
        if (bounds == null || keys.isEmpty())
            return CategoryPoiResult.EMPTY;

        List<String> groupKeys = readCategories(mapFiles).stream().map(PoiCategory::key).toList();
        Map<Integer, Set<FeatureMatch>> matchesByGroup = new TreeMap<>();
        for (MapFile mapFile : mapFiles)
            collectCategoryMatches(matchesByGroup, mapFile, bounds, keys, groupKeys);

        List<CategoryPoi> pois = new ArrayList<>();
        boolean truncated = false;
        for (Map.Entry<Integer, Set<FeatureMatch>> entry : matchesByGroup.entrySet()) {
            List<FeatureMatch> matches = new ArrayList<>(entry.getValue());
            matches.sort(Comparator.comparingDouble(FeatureMatch::distanceMeters));
            if (matches.size() > limitPerGroup)
                truncated = true;
            for (FeatureMatch match : matches.subList(0, min(matches.size(), limitPerGroup)))
                pois.add(new CategoryPoi(match.position(), entry.getKey()));
        }
        return new CategoryPoiResult(pois, truncated);
    }

    private void collectCategoryMatches(Map<Integer, Set<FeatureMatch>> matchesByGroup, MapFile mapFile, BoundingBox bounds,
                                        Set<String> keys, List<String> groupKeys) {
        BoundingBox fileBounds = limitToMapFile(bounds, mapFile);
        if (fileBounds == null)
            return;

        TileRange tileRange = createTileRange(fileBounds, readMaximumZoomLevel(mapFile));
        MapReadResult readResult = mapFile.readPoiData(tileRange.upperLeft(), tileRange.lowerRight());
        if (readResult == null)
            return;

        NavigationPosition center = bounds.getCenter();
        for (PointOfInterest poi : readResult.deduplicate().pois) {
            if (poi == null || poi.position == null)
                continue;
            Tag tag = findSelectedTag(poi.tags, keys);
            int group = tag != null ? groupKeys.indexOf(tag.key) : -1;
            if (group == -1)
                continue;

            CategorizedNavigationPosition position = buildDescriptionAndCategory(poi.position, poi.tags, emptyList(), null, "Unnamed POI");
            if (!bounds.contains(position))
                continue;
            matchesByGroup.computeIfAbsent(group, g -> new LinkedHashSet<>()).add(toFeatureMatch(position, poi.position, center));
        }
    }

    private static Tag findSelectedTag(List<Tag> tags, Set<String> keys) {
        if (tags == null)
            return null;
        for (Tag tag : tags) {
            if (tag != null && isCategoryKey(tag.key) && (keys.contains(tag.key) || keys.contains(tag.key + "=" + tag.value)))
                return tag;
        }
        return null;
    }

    private List<FeatureMatch> searchMatches(List<MapFile> mapFiles, BoundingBox bounds, String query,
                                             NavigationPosition reference, boolean requireQueryMatch) {
        List<FeatureMatch> matches = new ArrayList<>();
        for (MapFile mapFile : mapFiles) {
            // a smaller area is read at a higher zoom level, which finds more
            BoundingBox fileBounds = limitToMapFile(bounds, mapFile);
            if (fileBounds == null)
                continue;

            TileRange tileRange = determineTileRange(fileBounds);
            MapReadResult readResult = mapFile.readNamedItems(tileRange.upperLeft(), tileRange.lowerRight());
            if (readResult == null)
                continue;

            MapReadResult deduplicated = readResult.deduplicate();
            collectPoiMatches(matches, deduplicated.pois, query, bounds, reference, requireQueryMatch);
            collectWayMatches(matches, deduplicated.ways, query, bounds, reference, requireQueryMatch);
        }
        matches.sort(Comparator.comparingDouble(FeatureMatch::distanceMeters).thenComparing(FeatureMatch::description));
        return matches;
    }

    private static BoundingBox limitToMapFile(BoundingBox bounds, MapFile mapFile) {
        if (bounds == null)
            return null;
        org.mapsforge.core.model.BoundingBox fileBounds = mapFile.boundingBox();
        return fileBounds != null ? bounds.intersect(toBoundingBox(fileBounds)) : bounds;
    }

    private void collectPoiMatches(List<FeatureMatch> matches, List<PointOfInterest> pois, String query,
                                   BoundingBox bounds, NavigationPosition reference, boolean requireQueryMatch) {
        for (PointOfInterest poi : pois) {
            if (poi == null || poi.position == null)
                continue;

            Match tagMatch = findMatch(poi.tags, emptyList(), query, false);
            CategorizedNavigationPosition position = buildDescriptionAndCategory(poi.position, poi.tags, emptyList(), tagMatch, "Unnamed feature");
            if (!bounds.contains(position))
                continue;

            if (requireQueryMatch && tagMatch == null)
                continue;

            matches.add(toFeatureMatch(position, poi.position, reference));
        }
    }

    private void collectWayMatches(List<FeatureMatch> matches, List<Way> ways, String query,
                                   BoundingBox bounds, NavigationPosition reference, boolean requireQueryMatch) {
        for (Way way : ways) {
            LatLong point = determineWayPoint(way);
            if (point == null)
                continue;

            Match tagMatch = findMatch(way.tags, emptyList(), query, false);
            CategorizedNavigationPosition position = buildDescriptionAndCategory(point, way.tags, emptyList(), tagMatch, "Unnamed feature");
            if (!bounds.contains(position))
                continue;

            if (requireQueryMatch && tagMatch == null)
                continue;

            matches.add(toFeatureMatch(position, point, reference));
        }
    }

    private FeatureMatch toFeatureMatch(CategorizedNavigationPosition position, LatLong point, NavigationPosition reference) {
        String description = buildDescription(position.getDescription(), position.getCategory());
        return new FeatureMatch(position, description, distanceMeters(reference, point));
    }

    private LatLong determineWayPoint(Way way) {
        if (way == null)
            return null;
        if (way.labelPosition != null)
            return way.labelPosition;
        if (way.latLongs == null)
            return null;
        for (LatLong[] latLongs : way.latLongs) {
            if (latLongs != null && latLongs.length > 0)
                return latLongs[0];
        }
        return null;
    }

    private TileRange determineTileRange(BoundingBox bounds) {
        byte zoom = TARGET_QUERY_ZOOM;

        TileRange range = createTileRange(bounds, zoom);
        while (countTiles(range) > MAX_TILES_TO_QUERY && zoom > MIN_QUERY_ZOOM) {
            zoom--;
            range = createTileRange(bounds, zoom);
        }
        return range;
    }

    private TileRange createTileRange(BoundingBox bounds, byte zoom) {
        int maxTile = Tile.getMaxTileNumber(zoom);
        int tileXMin = clampTileNumber(MercatorProjection.longitudeToTileX(bounds.southWest().getLongitude(), zoom), maxTile);
        int tileXMax = clampTileNumber(MercatorProjection.longitudeToTileX(bounds.northEast().getLongitude(), zoom), maxTile);
        int tileYMin = clampTileNumber(MercatorProjection.latitudeToTileY(bounds.northEast().getLatitude(), zoom), maxTile);
        int tileYMax = clampTileNumber(MercatorProjection.latitudeToTileY(bounds.southWest().getLatitude(), zoom), maxTile);
        Tile upperLeft = new Tile(min(tileXMin, tileXMax), min(tileYMin, tileYMax), zoom, TILE_SIZE);
        Tile lowerRight = new Tile(max(tileXMin, tileXMax), max(tileYMin, tileYMax), zoom, TILE_SIZE);
        return new TileRange(upperLeft, lowerRight);
    }

    private long countTiles(TileRange range) {
        return ((long) range.lowerRight().tileX - range.upperLeft().tileX + 1L) *
                ((long) range.lowerRight().tileY - range.upperLeft().tileY + 1L);
    }

    private int clampTileNumber(int value, int maxTile) {
        return Math.max(0, Math.min(maxTile, value));
    }

    private record TileRange(Tile upperLeft, Tile lowerRight) {
    }

    /**
     * Equal to a match with the same description at the same place: maps of neighbouring regions share features.
     */
    private record FeatureMatch(CategorizedNavigationPosition position, String description, double distanceMeters) {
        public boolean equals(Object o) {
            return o instanceof FeatureMatch other && Objects.equals(description, other.description) &&
                    Objects.equals(position.getLongitude(), other.position.getLongitude()) &&
                    Objects.equals(position.getLatitude(), other.position.getLatitude());
        }

        public int hashCode() {
            return Objects.hash(description, position.getLongitude(), position.getLatitude());
        }
    }
}

