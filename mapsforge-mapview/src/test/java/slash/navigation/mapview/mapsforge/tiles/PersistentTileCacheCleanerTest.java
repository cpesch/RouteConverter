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
package slash.navigation.mapview.mapsforge.tiles;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class PersistentTileCacheCleanerTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final long MAXIMUM_AGE = 1000;
    private static final long OLD = NOW - MAXIMUM_AGE - 1;

    @TempDir
    Path directory;

    private Path file(String name, long modified) throws IOException {
        Path file = directory.resolve(name);
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[100]);
        Files.setLastModifiedTime(file, FileTime.fromMillis(modified));
        return file;
    }

    private void clean(long maximumBytes) throws IOException {
        new PersistentTileCacheCleaner(directory.toFile(), 256, maximumBytes, MAXIMUM_AGE).clean(NOW);
    }

    @Test
    public void deletesOldTilesOfOtherTileSizesOnly() throws IOException {
        Path oldOther = file("osm/512/3/1/2.tile", OLD);
        Path recentOther = file("osm/704/3/1/2.tile", NOW);
        Path oldCurrent = file("osm/256/3/1/2.tile", OLD);

        clean(1000);

        assertFalse(Files.exists(oldOther));
        assertFalse(Files.exists(directory.resolve("osm/512")));
        assertTrue(Files.exists(recentOther));
        assertTrue(Files.exists(oldCurrent));
    }

    @Test
    public void deletesTheOldestTilesOfAllMapsAboveTheLimit() throws IOException {
        Path oldest = file("osm/256/3/1/1.tile", NOW - 30);
        Path older = file("cycle/256/3/1/1.tile", NOW - 20);
        Path newest = file("osm/256/3/1/2.tile", NOW - 10);

        clean(200);
        assertFalse(Files.exists(oldest));
        assertTrue(Files.exists(older));
        assertTrue(Files.exists(newest));

        clean(100);
        assertFalse(Files.exists(older));
        assertTrue(Files.exists(newest));
        // a displayed map might be about to store a tile there
        assertTrue(Files.isDirectory(directory.resolve("cycle/256/3/1")));
    }

    @Test
    public void leavesOtherFilesAlone() throws IOException {
        Path other = file("osm/512/3/1/notes.txt", OLD);
        file("osm/512/3/1/2.tile", OLD);

        clean(0);

        assertTrue(Files.exists(other));
        assertFalse(Files.exists(directory.resolve("osm/512/3/1/2.tile")));
    }

    @Test
    public void doesNothingWithoutADirectory() throws IOException {
        new PersistentTileCacheCleaner(directory.resolve("missing").toFile(), 256, 0, MAXIMUM_AGE).clean(NOW);

        assertFalse(Files.exists(directory.resolve("missing")));
    }
}
