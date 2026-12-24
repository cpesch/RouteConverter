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
package slash.navigation.converter.gui.helpers;

import slash.navigation.common.NavigationPosition;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Groups positions that are only a few meters apart, so that a service that costs money is asked once per group.
 *
 * @author Christian Pesch
 */

class NearbyPositions {
    private static final double MAXIMUM_DISTANCE_METERS = 10.0;
    // a bit more than the maximum distance; avoids calculating the distance to every group
    private static final double MAXIMUM_LATITUDE_DIFFERENCE = 0.0001;

    // by identity since positions change while they are completed
    private final Map<NavigationPosition, NavigationPosition> representatives = new IdentityHashMap<>();
    private int groupCount;

    /**
     * @param positions the positions to group, all with coordinates
     */
    NearbyPositions(List<NavigationPosition> positions) {
        NavigableMap<Double, List<NavigationPosition>> groups = new TreeMap<>();
        for (NavigationPosition position : positions) {
            NavigationPosition representative = findRepresentative(groups, position);
            if (representative == null) {
                representative = position;
                groups.computeIfAbsent(position.getLatitude(), latitude -> new ArrayList<>()).add(position);
                groupCount++;
            }
            representatives.put(position, representative);
        }
    }

    private static NavigationPosition findRepresentative(NavigableMap<Double, List<NavigationPosition>> groups, NavigationPosition position) {
        double latitude = position.getLatitude();
        for (List<NavigationPosition> candidates : groups.subMap(latitude - MAXIMUM_LATITUDE_DIFFERENCE, true,
                latitude + MAXIMUM_LATITUDE_DIFFERENCE, true).values()) {
            for (NavigationPosition candidate : candidates) {
                Double distance = position.calculateDistance(candidate);
                if (distance != null && distance <= MAXIMUM_DISTANCE_METERS)
                    return candidate;
            }
        }
        return null;
    }

    int getPositionCount() {
        return representatives.size();
    }

    int getGroupCount() {
        return groupCount;
    }

    /**
     * @return the first position of the group, or the position itself if it does not belong to a group
     */
    NavigationPosition getRepresentative(NavigationPosition position) {
        return representatives.getOrDefault(position, position);
    }
}
