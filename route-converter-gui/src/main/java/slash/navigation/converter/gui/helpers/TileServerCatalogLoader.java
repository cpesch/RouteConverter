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

import slash.navigation.download.Download;
import slash.navigation.download.DownloadManager;
import slash.navigation.download.FileAndChecksum;

import java.io.File;
import java.util.List;
import java.util.logging.Logger;

import static slash.navigation.download.Action.Copy;
import static slash.navigation.download.State.Succeeded;

/**
 * Downloads the catalogs of the map and overlay servers and has them scanned: at once those of the last session, so
 * that the maps show without waiting for the network, and again if the server had newer ones.
 *
 * @author Christian Pesch
 */

public class TileServerCatalogLoader {
    private static final Logger log = Logger.getLogger(TileServerCatalogLoader.class.getName());
    private final DownloadManager downloadManager;
    private final Runnable scanner;

    public TileServerCatalogLoader(DownloadManager downloadManager, Runnable scanner) {
        this.downloadManager = downloadManager;
        this.scanner = scanner;
    }

    /**
     * Blocks until the downloads have finished, so never call it on the EDT.
     *
     * @return whether both catalogs are there and have been scanned
     */
    public boolean load(String mapServersUrl, File mapServers, String overlayServersUrl, File overlayServers) {
        boolean scanned = mapServers.exists() && overlayServers.exists();
        List<Download> downloads = List.of(
                downloadManager.queueForDownload("RouteConverter Map Servers", mapServersUrl, Copy, new FileAndChecksum(mapServers, null), null),
                downloadManager.queueForDownload("RouteConverter Overlay Servers", overlayServersUrl, Copy, new FileAndChecksum(overlayServers, null), null));
        if (scanned)
            scanner.run();

        try {
            downloadManager.waitForCompletion(downloads);
        } catch (IllegalStateException e) {
            log.warning("Could not wait for tile server catalogs: " + e);
        }

        boolean available = mapServers.exists() && overlayServers.exists();
        boolean updated = downloads.stream().anyMatch(download -> Succeeded.equals(download.getState()));
        if (available && (!scanned || updated))
            scanner.run();
        return available;
    }
}
