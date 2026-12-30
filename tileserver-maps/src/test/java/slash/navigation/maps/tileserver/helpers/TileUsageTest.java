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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.common.prefs.InMemoryPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

import static java.util.stream.IntStream.range;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class TileUsageTest {
    private final Preferences preferences = new InMemoryPreferences();
    private final TileUsage usage = new TileUsage(preferences);
    private final List<String> messages = new ArrayList<>();
    private final Logger logger = Logger.getLogger(TileUsage.class.getName());
    private final Handler handler = new Handler() {
        public void publish(LogRecord record) {
            messages.add(record.getMessage());
        }

        public void flush() {
        }

        public void close() {
        }
    };

    @BeforeEach
    public void setUp() {
        logger.addHandler(handler);
    }

    @AfterEach
    public void tearDown() {
        logger.removeHandler(handler);
    }

    private void count(String tileServerId, int requested, int downloaded, int size) {
        TileUsage.Counter counter = usage.getCounter(tileServerId);
        range(0, requested).parallel().forEach(i -> counter.requested());
        range(0, downloaded).parallel().forEach(i -> counter.downloaded(size));
    }

    @Test
    public void testLogsNothingWithoutTiles() {
        usage.getCounter("Unused");
        usage.saveSession();
        usage.logUsage();
        assertEquals(List.of(), messages);
    }

    @Test
    public void testLogsSessionSortedByServer() {
        count("OpenStreetMap", 1000, 990, 1);
        count("CyclOSM", 2, 0, 0);
        usage.saveSession();
        assertEquals(List.of("Tile usage of this session (downloaded/requested): " +
                "CyclOSM 0/2 0 Bytes, OpenStreetMap 990/1000 990 Bytes"), messages);
    }

    @Test
    public void testAddsSessionsToTotals() {
        count("OpenStreetMap", 5, 4, 100);
        usage.saveSession();
        count("OpenStreetMap", 3, 3, 100);
        usage.saveSession();
        // a session is saved only once
        usage.saveSession();
        messages.clear();

        new TileUsage(preferences).logUsage();
        assertEquals(List.of("Tile usage (downloaded/requested): OpenStreetMap 7/8 700 Bytes"), messages);
    }

    @Test
    public void testSavesServerWithLongId() {
        String id = "x".repeat(200);
        count(id, 2, 1, 10);
        usage.saveSession();
        messages.clear();

        new TileUsage(preferences).logUsage();
        assertEquals(List.of("Tile usage (downloaded/requested): " + "x".repeat(64) + " 1/2 10 Bytes"), messages);
    }
}
