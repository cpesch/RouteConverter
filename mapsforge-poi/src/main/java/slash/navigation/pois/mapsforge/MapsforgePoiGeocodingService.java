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

import slash.navigation.common.BoundingBox;
import slash.navigation.common.NavigationPosition;
import slash.navigation.geocoding.BaseGeocodingService;
import slash.navigation.geocoding.GeocodingResult;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;

import javax.naming.ServiceUnavailableException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import static java.util.Collections.emptyList;
import static slash.navigation.pois.mapsforge.MapsforgeGeocodingHelper.distanceMeters;
import static slash.navigation.pois.mapsforge.MapsforgeGeocodingHelper.normalize;
import static slash.navigation.pois.mapsforge.MapsforgeGeocodingHelper.toLatLong;
import static slash.navigation.pois.mapsforge.MapsforgeMapLookup.MAX_RESULTS;

/**
 * Searches Mapsforge {@code .poi} databases for offline geocoding.
 *
 * @author Christian Pesch
 */
public class MapsforgePoiGeocodingService extends BaseGeocodingService {
    private final MapsforgeMapManager mapsforgeMapManager;
    private final Supplier<BoundingBox> visibleBoundsSupplier;
    private final MapsforgePoiLookup lookup;

    public MapsforgePoiGeocodingService(MapsforgePoiLookup lookup,
                                        MapsforgeMapManager mapsforgeMapManager,
                                        Supplier<BoundingBox> visibleBoundsSupplier) {
        this.lookup = lookup;
        this.mapsforgeMapManager = mapsforgeMapManager;
        this.visibleBoundsSupplier = visibleBoundsSupplier;
    }

    public String getName() {
        return "Mapsforge POI";
    }

    public boolean isDownload() {
        return true;
    }

    public boolean isOverQueryLimit() {
        return false;
    }

    public List<GeocodingResult> getPositionsFor(String address) throws IOException, ServiceUnavailableException {
        String query = normalize(address);
        if (query.isEmpty())
            return emptyList();

        SearchContext context = getSearchContext();
        if (context == null)
            return null;

        NavigationPosition center = context.searchBounds().getCenter();
        List<GeocodingResult> results = search(context.poiFiles(), query, context.visibleBounds(), center);
        if (results.isEmpty() && !Objects.equals(context.visibleBounds(), context.searchBounds()))
            results = search(context.poiFiles(), query, context.searchBounds(), center);
        return results;
    }

    private List<GeocodingResult> search(List<MapsforgePoiLookup.PoiFile> poiFiles, String query, BoundingBox bounds,
                                         NavigationPosition center) throws IOException {
        List<GeocodingResult> results = new ArrayList<>();
        for (MapsforgePoiLookup.PoiFile poiFile : poiFiles)
            results.addAll(asGeocodingResults(lookup.search(poiFile.file(), query, bounds, center), poiFile.dataSourceName()));
        // the results of a single file are sorted and limited already
        return poiFiles.size() < 2 ? results : mergeResults(results, center);
    }

    private static List<GeocodingResult> mergeResults(List<GeocodingResult> results, NavigationPosition center) {
        // files of neighbouring regions share POIs
        Set<List<Object>> found = new HashSet<>();
        return results.stream()
                .filter(result -> found.add(Arrays.asList(result.getPosition().getDescription(),
                        result.getPosition().getLongitude(), result.getPosition().getLatitude())))
                .sorted(Comparator.comparingDouble(result -> distanceMeters(center, toLatLong(result.getPosition()))))
                .limit(MAX_RESULTS)
                .toList();
    }

    public String getAddressFor(NavigationPosition position) throws IOException, ServiceUnavailableException {
        if (position == null || !position.hasCoordinates())
            return null;

        LocalMap localMap = mapsforgeMapManager.getDisplayedMapModel().getItem();
        for (MapsforgePoiLookup.PoiFile poiFile : findPoiFiles(localMap, position)) {
            String address = lookup.lookup(poiFile.file(), position);
            if (address != null)
                return address;
        }
        return null;
    }

    /**
     * @param position limits the maps of a map set to those that contain the position, unless it is {@code null}
     */
    private List<MapsforgePoiLookup.PoiFile> findPoiFiles(LocalMap localMap, NavigationPosition position) {
        // displaying a map set never starts a download for each of its maps
        if (localMap instanceof MapsforgeMapSet mapSet)
            return mapSet.getMaps().stream()
                    .map(LocalMap::getBoundingBox)
                    .filter(boundingBox -> position == null || boundingBox.contains(position))
                    .map(boundingBox -> lookup.findPoiFile(boundingBox, false))
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();

        BoundingBox mapBoundingBox = localMap != null ? localMap.getBoundingBox() : null;
        MapsforgePoiLookup.PoiFile poiFile = mapBoundingBox != null ? lookup.findPoiFile(mapBoundingBox) : null;
        return poiFile != null ? List.of(poiFile) : emptyList();
    }

    private SearchContext getSearchContext() {
        BoundingBox visibleBounds = visibleBoundsSupplier.get();
        LocalMap localMap = mapsforgeMapManager.getDisplayedMapModel().getItem();
        BoundingBox mapBoundingBox = localMap != null ? localMap.getBoundingBox() : null;
        if (mapBoundingBox != null) {
            List<MapsforgePoiLookup.PoiFile> poiFiles = findPoiFiles(localMap, null);
            if (poiFiles.isEmpty())
                return null;

            BoundingBox visibleMapBounds = mapBoundingBox.intersect(visibleBounds);
            return new SearchContext(poiFiles, mapBoundingBox, visibleMapBounds != null ? visibleMapBounds : mapBoundingBox);
        }

        // an online map has no bounding box: like the POI overlay, search the downloaded POI file
        // covering the visible area, and never start a download for it
        if (visibleBounds == null)
            return null;

        MapsforgePoiLookup.PoiFile poiFile = lookup.findPoiFile(visibleBounds, false);
        if (poiFile == null)
            return null;

        BoundingBox fileBounds = lookup.readBounds(poiFile.file());
        return new SearchContext(List.of(poiFile), fileBounds != null ? fileBounds : visibleBounds, visibleBounds);
    }

    private record SearchContext(List<MapsforgePoiLookup.PoiFile> poiFiles, BoundingBox searchBounds, BoundingBox visibleBounds) {
    }
}
