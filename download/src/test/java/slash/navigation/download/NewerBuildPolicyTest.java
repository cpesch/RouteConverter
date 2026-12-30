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
package slash.navigation.download;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.common.type.CompactCalendar.fromMillis;
import static slash.navigation.download.NewerBuildPolicy.isNewerBuild;

/**
 * The sizes and dates are those of the OpenAndroMaps map of Hamburg: the catalog knew the build of
 * September when the server delivered the one of December.
 */
public class NewerBuildPolicyTest {
    private static final long SEPTEMBER = 1_788_000_000_000L, DECEMBER = 1_796_000_000_000L;
    private static final long SIZE = 40_000_000L;

    private static Checksum checksum(Long lastModified, Long contentLength) {
        return new Checksum(lastModified != null ? fromMillis(lastModified) : null, contentLength, "sha-" + contentLength);
    }

    @Test
    public void laterBuildOfSimilarSizeIsNewer() {
        assertTrue(isNewerBuild(checksum(DECEMBER, SIZE + 1), checksum(SEPTEMBER, SIZE)));
        assertTrue(isNewerBuild(checksum(DECEMBER, SIZE / 2), checksum(SEPTEMBER, SIZE)));
        assertTrue(isNewerBuild(checksum(DECEMBER, SIZE), checksum(SEPTEMBER, null)));
    }

    @Test
    public void sameOrEarlierDateIsNotNewer() {
        assertFalse(isNewerBuild(checksum(SEPTEMBER, SIZE + 1), checksum(SEPTEMBER, SIZE)));
        assertFalse(isNewerBuild(checksum(SEPTEMBER, SIZE), checksum(DECEMBER, SIZE)));
    }

    @Test
    public void pageDeliveredInsteadOfTheFileIsNotNewer() {
        assertFalse(isNewerBuild(checksum(DECEMBER, 12_345L), checksum(SEPTEMBER, SIZE)));
    }

    @Test
    public void unknownDatesAndChecksumsAreNotNewer() {
        assertFalse(isNewerBuild(checksum(null, SIZE), checksum(SEPTEMBER, SIZE)));
        assertFalse(isNewerBuild(checksum(DECEMBER, SIZE), checksum(null, SIZE)));
        assertFalse(isNewerBuild(checksum(DECEMBER, SIZE), null));
        assertFalse(isNewerBuild(null, checksum(SEPTEMBER, SIZE)));
        assertFalse(isNewerBuild(checksum(DECEMBER, null), checksum(SEPTEMBER, SIZE)));
    }
}
