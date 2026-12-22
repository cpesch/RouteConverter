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
package slash.navigation.graphhopper;

import slash.navigation.common.BoundingBox;
import slash.navigation.common.MapDescriptor;
import slash.navigation.datasources.DataSource;
import slash.navigation.datasources.Downloadable;
import slash.navigation.graphhopper.GraphManager.GraphDescriptorComparator;
import slash.navigation.graphhopper.GraphManager.GraphType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.stream.Stream;

import static java.lang.String.format;
import static java.util.stream.Collectors.toSet;
import static slash.navigation.common.RegionMatcher.getOverlap;
import static slash.navigation.common.RegionMatcher.isCovering;

/**
 * Finds {@link Downloadable}s for {@link BoundingBox}es from a given {@link DataSource}
 * and prefers {@link Downloadable}s that are already present.
 *
 * @author Christian Pesch
 */

class DownloadableFinder {
    private static final Logger log = Logger.getLogger(DownloadableFinder.class.getName());
    private static final int FOR_REGION = 0, COVERING = 1, COVERING_UNTRUSTWORTHY = 2, UNKNOWN_BOUNDS = 3, NO_MATCH = 4;
    private static final Comparator<GraphDescriptor> PREFERRED_GRAPH_DESCRIPTOR_COMPARATOR = (d1, d2) -> {
        // prefer local files over downloads
        if(d1.getLocalFile() != null && d2.getLocalFile() == null)
            return -1;
        if(d1.getLocalFile() == null && d2.getLocalFile() != null)
            return 1;

        if(d1.equals(d2))
            return 0;

        // prefer descriptors with trustworthy bounding boxes
        if(d1.hasValidBoundingBox() && !d2.hasValidBoundingBox())
            return -1;
        if(!d1.hasValidBoundingBox() && d2.hasValidBoundingBox())
            return 1;

        return new GraphDescriptorComparator().compare(d1, d2);
    };
    private final GraphManager graphManager;

    public DownloadableFinder(GraphManager graphManager) {
        this.graphManager = graphManager;
    }

    private List<GraphDescriptor> getGraphDescriptorsFor(MapDescriptor mapDescriptor) {
        List<GraphDescriptor> localDescriptors = graphManager.getLocalGraphDescriptors().stream()
                .filter(graphDescriptor -> graphDescriptor.matches(mapDescriptor))
                .toList();
        // prefer the remote graphs with the trustworthy bounding boxes
        List<GraphDescriptor> remoteDescriptors = graphManager.getRemoteGraphDescriptors().stream()
                .filter(graphDescriptor -> graphDescriptor.matches(mapDescriptor) && graphDescriptor.hasValidBoundingBox())
                .sorted(new GraphDescriptorComparator())
                .toList();
        // if there is no other choice use the graphs with the invalid bounding boxes
        if(remoteDescriptors.isEmpty())
            remoteDescriptors = graphManager.getRemoteGraphDescriptors().stream()
                    .filter(graphDescriptor -> graphDescriptor.matches(mapDescriptor))
                    .sorted(new GraphDescriptorComparator())
                    .toList();

        List<GraphDescriptor> result = new ArrayList<>();
        result.addAll(localDescriptors);
        result.addAll(remoteDescriptors);
        return result;
    }

    List<GraphDescriptor> getGraphDescriptorsFor(Collection<MapDescriptor> mapDescriptors) {
        Set<GraphDescriptor> graphDescriptors = mapDescriptors.stream()
                .flatMap(mapDescriptor -> getGraphDescriptorsFor(mapDescriptor).stream())
                .collect(toSet());
        List<GraphDescriptor> result = new ArrayList<>(graphDescriptors.stream().toList());
        result.sort(PREFERRED_GRAPH_DESCRIPTOR_COMPARATOR);
        log.info(format("Found %d graph descriptors: %s for %d map descriptors: %s", result.size(), result, mapDescriptors.size(), mapDescriptors));
        return result;
    }

    /**
     * Finds the graphs that serve a whole map, best first. Unlike {@link #getGraphDescriptorsFor(Collection)},
     * which looks for graphs that contain a route, a graph for the region of the map wins over any graph
     * that merely contains the map: the box of Greenland contains Iceland, that of Iceland's graph doesn't
     * contain Iceland's map.
     */
    List<GraphDescriptor> getGraphDescriptorsForMap(MapDescriptor mapDescriptor) {
        List<GraphDescriptor> result = Stream.concat(graphManager.getLocalGraphDescriptors().stream(),
                        graphManager.getRemoteGraphDescriptors().stream())
                .filter(descriptor -> getRank(descriptor, mapDescriptor) < NO_MATCH)
                .sorted(Comparator.<GraphDescriptor>comparingInt(descriptor -> getRank(descriptor, mapDescriptor))
                        // the graphs for the region are interchangeable, otherwise the closest fit wins
                        .thenComparingInt(descriptor -> getRank(descriptor, mapDescriptor) == COVERING ?
                                -getOverlap(mapDescriptor, descriptor.getBoundingBox()) : 0)
                        // of the untrustworthy, Asia is a better guess than Alaska
                        .thenComparingDouble(descriptor -> getRank(descriptor, mapDescriptor) == COVERING_UNTRUSTWORTHY ?
                                -descriptor.getBoundingBox().getSquareSize() : 0.0)
                        .thenComparing(PREFERRED_GRAPH_DESCRIPTOR_COMPARATOR))
                .toList();
        log.fine(() -> format("Found %d graph descriptors: %s for map descriptor: %s", result.size(), result, mapDescriptor));
        return result;
    }

    /**
     * Finds the graph to download for a map, null if there is none or if a graph for the region
     * is already present.
     */
    GraphDescriptor getMissingGraphDescriptorForMap(MapDescriptor mapDescriptor, Predicate<GraphDescriptor> isPresent) {
        List<GraphDescriptor> descriptors = getGraphDescriptorsForMap(mapDescriptor);
        if (descriptors.isEmpty())
            return null;

        // everything on a par with the first descriptor is an interchangeable source for the same region
        GraphDescriptor first = descriptors.get(0);
        List<GraphDescriptor> alternatives = descriptors.stream()
                .filter(descriptor -> getRank(descriptor, mapDescriptor) == getRank(first, mapDescriptor) &&
                        (isForRegion(first, mapDescriptor) ||
                                getOverlap(mapDescriptor, descriptor.getBoundingBox()) == getOverlap(mapDescriptor, first.getBoundingBox())))
                .toList();
        if (alternatives.stream().anyMatch(isPresent))
            return null;
        return alternatives.stream()
                .filter(descriptor -> descriptor.getRemoteFile().getLatestChecksum() != null &&
                        descriptor.getRemoteFile().getLatestChecksum().getContentLength() != null)
                .findFirst().orElse(first);
    }

    private static boolean isForRegion(GraphDescriptor descriptor, MapDescriptor mapDescriptor) {
        return getRank(descriptor, mapDescriptor) == FOR_REGION;
    }

    // extracts that cross the antimeridian, like those of Alaska and Asia, claim nearly all longitudes
    private static boolean spansGlobe(BoundingBox boundingBox) {
        return boundingBox.northEast().getLongitude() - boundingBox.southWest().getLongitude() > 300.0;
    }

    private static int getRank(GraphDescriptor descriptor, MapDescriptor mapDescriptor) {
        if (descriptor.isForRegionOf(mapDescriptor))
            // the prebuilt Mapsforge graphs have no bounding boxes and are too old for the current
            // GraphHopper, thus they stay the last resort
            return descriptor.getGraphType() == GraphType.ZIP && descriptor.getBoundingBox() == null ? UNKNOWN_BOUNDS : FOR_REGION;
        if (isCovering(mapDescriptor, descriptor.getBoundingBox()))
            return descriptor.hasValidBoundingBox() && !spansGlobe(descriptor.getBoundingBox()) ? COVERING : COVERING_UNTRUSTWORTHY;
        return NO_MATCH;
    }
}
