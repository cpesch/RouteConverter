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
package slash.navigation.common;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import static java.lang.Math.round;
import static java.util.Locale.ROOT;

/**
 * Decides whether a file with routing or POI data covers the same region as a map.
 * <p>
 * Bounding boxes alone cannot answer that: providers cut the same region slightly differently, so
 * the box of a map is rarely contained in the box of its companion file, while the box of a
 * neighbour like Greenland or Norway contains all of Iceland or the Faroe Islands.
 *
 * @author Christian Pesch
 */

public class RegionMatcher {
    /**
     * A file that covers less of the map than this is a neighbour, not a companion. Chosen by comparing
     * the choices for all maps of the catalog: with less, maps of several states get the graph of one of
     * them, with more, the map of South Korea gets Japan and many maps get a whole continent.
     */
    private static final double MINIMUM_COVERAGE = 0.7;

    // Geofabrik appends latest or the date of the extract
    private static final Pattern EXTRACT_SUFFIX = Pattern.compile("-(latest|\\d{6})$");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}/]");
    // the coverage overlay compares every map with every file on each move of the map; the paths
    // are those of the catalog and of the local files, thus their number is limited
    private static final Map<String, String> NORMALIZED_PATHS = new ConcurrentHashMap<>();

    private RegionMatcher() {}

    /**
     * Whether the uri or path of a file names the region of the map, regardless of case, separators
     * and the decorations of the providers: europe/FaroeIslands.zip and
     * europe/faroe-islands-latest.osm.pbf name the same region.
     */
    public static boolean isSameRegion(MapDescriptor map, String uri, BoundingBox fileBounds) {
        BoundingBox mapBounds = map.getBoundingBox();
        boolean boundsKnown = mapBounds != null && fileBounds != null;
        if (boundsKnown && mapBounds.intersect(fileBounds) == null)
            return false;

        String mapPath = normalize(map.getIdentifier());
        String filePath = normalize(uri);
        if (isSamePath(mapPath, filePath))
            return true;
        // the last segment alone is ambiguous, there is a Georgia in Asia and one in the USA
        return boundsKnown && !getName(mapPath).isEmpty() && getName(mapPath).equals(getName(filePath));
    }

    /**
     * Whether the file covers enough of the map to serve it without having its name.
     */
    public static boolean isCovering(MapDescriptor map, BoundingBox fileBounds) {
        BoundingBox mapBounds = map.getBoundingBox();
        if (mapBounds == null || fileBounds == null)
            return false;
        if (fileBounds.contains(mapBounds))
            return true;
        BoundingBox intersection = mapBounds.intersect(fileBounds);
        return intersection != null && intersection.getSquareSize() >= MINIMUM_COVERAGE * mapBounds.getSquareSize();
    }

    /**
     * How well the bounding boxes of map and file agree: from 0, disjoint or unknown, to 100, equal.
     * Whole percents, since the boxes of the same region differ a little between providers.
     */
    public static int getOverlap(MapDescriptor map, BoundingBox fileBounds) {
        BoundingBox mapBounds = map.getBoundingBox();
        if (mapBounds == null || fileBounds == null)
            return 0;
        BoundingBox intersection = mapBounds.intersect(fileBounds);
        if (intersection == null)
            return 0;
        double shared = intersection.getSquareSize();
        double union = mapBounds.getSquareSize() + fileBounds.getSquareSize() - shared;
        return union > 0.0 ? (int) round(100.0 * shared / union) : 0;
    }

    private static boolean isSamePath(String path1, String path2) {
        if (path1.isEmpty() || path2.isEmpty())
            return false;
        if (path1.equals(path2))
            return true;
        // germany/saarland is europe/germany/saarland, but georgia is not us/georgia
        String longer = path1.length() > path2.length() ? path1 : path2;
        String shorter = path1.length() > path2.length() ? path2 : path1;
        return shorter.contains("/") && longer.endsWith("/" + shorter);
    }

    private static String getName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static String normalize(String path) {
        return NORMALIZED_PATHS.computeIfAbsent(path, RegionMatcher::computeNormalized);
    }

    private static String computeNormalized(String path) {
        String unified = path.replace('\\', '/').toLowerCase(ROOT);
        int nameIndex = unified.lastIndexOf('/') + 1;
        String name = unified.substring(nameIndex);
        int extensionIndex = name.indexOf('.');
        if (extensionIndex > 0)
            name = name.substring(0, extensionIndex);
        name = EXTRACT_SUFFIX.matcher(name).replaceFirst("");
        return SEPARATORS.matcher(unified.substring(0, nameIndex) + name).replaceAll("");
    }
}
