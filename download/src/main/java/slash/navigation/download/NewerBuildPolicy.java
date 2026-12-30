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

import slash.common.type.CompactCalendar;

import static slash.navigation.download.ChecksumReportPolicy.isAnnouncedBuild;

/**
 * Decides whether a downloaded file that matches none of the checksums in the catalog is a build that
 * is newer than the catalog, and thus correct, instead of a broken file.
 * <p>
 * Upstreams such as OpenAndroMaps rebuild their maps each month and the catalog learns about it later.
 * Until then every download of a rebuilt map failed with a {@link State#ChecksumError}, although the
 * file was complete and usable. A truncated file, an older one, one of the same date with other content
 * and one that is far smaller than the known builds, such as an error page, are still rejected.
 *
 * @author Christian Pesch
 */
public class NewerBuildPolicy {
    // a page that a server delivers instead of the file is far smaller than half of it
    private static final int MINIMUM_SIZE_DIVISOR = 2;

    private NewerBuildPolicy() {}

    /**
     * @param download a completely processed download, with the values that the HTTP response announced
     * @return true iff the transferred file is the complete file that the server announced
     */
    public static boolean isCompleteBuild(Download download) {
        Checksum actual = download.getFile().getActualChecksum();
        return actual != null && isAnnouncedBuild(download.getAnnouncedContentLength(), actual.getContentLength(),
                download.getAnnouncedLastModified(), asMillis(actual.getLastModified()));
    }

    /**
     * @param actual the checksum of the transferred file
     * @param latestKnown the latest checksum that the catalog knows
     * @return true iff the file was built after the latest known build and has a plausible size
     */
    public static boolean isNewerBuild(Checksum actual, Checksum latestKnown) {
        if (actual == null || latestKnown == null || !actual.laterThan(latestKnown))
            return false;

        return latestKnown.getContentLength() == null || actual.getContentLength() != null &&
                actual.getContentLength() >= latestKnown.getContentLength() / MINIMUM_SIZE_DIVISOR;
    }

    private static Long asMillis(CompactCalendar calendar) {
        return calendar != null ? calendar.getTimeInMillis() : null;
    }
}
