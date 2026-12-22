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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.common.RegionMatcher.getOverlap;
import static slash.navigation.common.RegionMatcher.isCovering;
import static slash.navigation.common.RegionMatcher.isSameRegion;

public class RegionMatcherTest {
    private static final BoundingBox BOX = new BoundingBox(10.0, 10.0, 0.0, 0.0);
    private static final BoundingBox ELSEWHERE = new BoundingBox(50.0, 50.0, 40.0, 40.0);

    private static MapDescriptor map(String identifier, BoundingBox boundingBox) {
        return new MapDescriptor() {
            public String getIdentifier() {
                return identifier;
            }

            public BoundingBox getBoundingBox() {
                return boundingBox;
            }
        };
    }

    @Test
    public void ignoresSpellingAndDecorationsOfTheProviders() {
        MapDescriptor map = map("europe/FaroeIslands.zip", null);

        assertTrue(isSameRegion(map, "europe/faroe-islands-latest.osm.pbf", BOX));
        assertTrue(isSameRegion(map, "mapsforge/europe/FaroeIslands.Poi.zip", null));
        assertTrue(isSameRegion(map, "C:\\graphhopper\\europe\\faroe-islands-261214.osm.pbf", BOX));
        assertFalse(isSameRegion(map, "europe/norway-latest.osm.pbf", BOX));
    }

    @Test
    public void nameAloneNeedsIntersectingBoundingBoxes() {
        MapDescriptor map = map("usa/Georgia.zip", BOX);

        assertTrue(isSameRegion(map, "north-america/us/georgia-latest.osm.pbf", BOX));
        assertFalse(isSameRegion(map, "asia/georgia-latest.osm.pbf", ELSEWHERE));
        assertFalse(isSameRegion(map, "asia/georgia-latest.osm.pbf", null));
    }

    @Test
    public void coversMostOfTheMap() {
        MapDescriptor map = map("alps.map", BOX);

        assertTrue(isCovering(map, new BoundingBox(20.0, 20.0, -20.0, -20.0)));
        assertTrue(isCovering(map, new BoundingBox(7.0, 10.0, 0.0, 0.0)));
        assertFalse(isCovering(map, new BoundingBox(6.0, 10.0, 0.0, 0.0)));
        assertFalse(isCovering(map, ELSEWHERE));
        assertFalse(isCovering(map, null));
        assertFalse(isCovering(map("alps.map", null), BOX));
    }

    @Test
    public void measuresOverlapInPercent() {
        MapDescriptor map = map("alps.map", BOX);

        assertEquals(100, getOverlap(map, BOX));
        assertEquals(50, getOverlap(map, new BoundingBox(5.0, 10.0, 0.0, 0.0)));
        assertEquals(0, getOverlap(map, ELSEWHERE));
        assertEquals(0, getOverlap(map, null));
    }
}
