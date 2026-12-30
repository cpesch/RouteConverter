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

    Copyright (C) 2026 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.maps.tileserver.helpers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.logging.Logger;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import static java.lang.String.format;
import static java.lang.String.join;
import static java.util.prefs.Preferences.MAX_KEY_LENGTH;
import static slash.common.helpers.ExceptionHelper.getLocalizedMessage;
import static slash.common.io.Transfer.encodeUmlauts;
import static slash.common.io.Transfer.formatSize;
import static slash.common.io.Transfer.trim;

/**
 * Counts the tiles that are downloaded from each tile server.
 * <p>
 * Tiles are downloaded by several threads at once, so the session is counted in memory and added to the totals in
 * the preferences only once, by {@link #saveSession()} at shutdown. The log names servers and numbers only: the
 * URL of a tile reveals the location and may contain an API key.
 *
 * @author Christian Pesch
 */

public class TileUsage {
    private static final Logger log = Logger.getLogger(TileUsage.class.getName());
    private static final String REQUESTED_PREFERENCE = "tilesRequested-";
    private static final String DOWNLOADED_PREFERENCE = "tilesDownloaded-";
    private static final String BYTES_PREFERENCE = "tileBytes-";

    private final Preferences preferences;
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();

    private static class InstanceHolder {
        private static final TileUsage INSTANCE = new TileUsage(Preferences.userNodeForPackage(TileUsage.class));
    }

    public static TileUsage getInstance() {
        return InstanceHolder.INSTANCE;
    }

    // visible for testing
    TileUsage(Preferences preferences) {
        this.preferences = preferences;
    }

    /**
     * The tiles of one tile server in this session. A tile that is requested but not downloaded failed, was
     * canceled or is still on its way.
     */
    public static class Counter {
        private final LongAdder requested = new LongAdder();
        private final LongAdder downloaded = new LongAdder();
        private final LongAdder bytes = new LongAdder();

        public void requested() {
            requested.increment();
        }

        public void downloaded(long size) {
            downloaded.increment();
            bytes.add(size);
        }

        public long getRequested() {
            return requested.sum();
        }

        public long getDownloaded() {
            return downloaded.sum();
        }

        public long getBytes() {
            return bytes.sum();
        }
    }

    public Counter getCounter(String tileServerId) {
        return counters.computeIfAbsent(tileServerId, id -> new Counter());
    }

    // the id is part of a preferences key, whose length is limited
    private static String preferenceId(String tileServerId) {
        return trim(encodeUmlauts(tileServerId), MAX_KEY_LENGTH - DOWNLOADED_PREFERENCE.length());
    }

    private static String usage(String tileServerId, long downloaded, long requested, long bytes) {
        return format("%s %d/%d %s", tileServerId, downloaded, requested, formatSize(bytes));
    }

    private static void logUsage(String title, List<String> usages) {
        if (!usages.isEmpty())
            log.info(title + " (downloaded/requested): " + join(", ", usages));
    }

    /**
     * Logs the totals of all earlier sessions.
     */
    public void logUsage() {
        List<String> usages = new ArrayList<>();
        try {
            for (String key : new TreeSet<>(List.of(preferences.keys()))) {
                if (!key.startsWith(REQUESTED_PREFERENCE))
                    continue;
                String id = key.substring(REQUESTED_PREFERENCE.length());
                usages.add(usage(id, preferences.getLong(DOWNLOADED_PREFERENCE + id, 0),
                        preferences.getLong(key, 0), preferences.getLong(BYTES_PREFERENCE + id, 0)));
            }
        } catch (BackingStoreException e) {
            log.severe("Could not log tile usage: " + getLocalizedMessage(e));
        }
        logUsage("Tile usage", usages);
    }

    private void add(String key, long value) {
        preferences.putLong(key, preferences.getLong(key, 0) + value);
    }

    /**
     * Logs the usage of this session, adds it to the totals and starts counting from zero.
     */
    public void saveSession() {
        List<String> usages = new ArrayList<>();
        for (Map.Entry<String, Counter> entry : new TreeMap<>(counters).entrySet()) {
            Counter counter = entry.getValue();
            long requested = counter.requested.sumThenReset();
            long downloaded = counter.downloaded.sumThenReset();
            long bytes = counter.bytes.sumThenReset();
            if (requested == 0 && downloaded == 0)
                continue;

            usages.add(usage(entry.getKey(), downloaded, requested, bytes));
            String id = preferenceId(entry.getKey());
            add(REQUESTED_PREFERENCE + id, requested);
            add(DOWNLOADED_PREFERENCE + id, downloaded);
            add(BYTES_PREFERENCE + id, bytes);
        }
        logUsage("Tile usage of this session", usages);
    }
}
