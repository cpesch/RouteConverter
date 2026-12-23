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

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static java.util.Comparator.comparingLong;

/**
 * Keeps the tiles that survive restarts from piling up: every map limits its own tiles only, and
 * nobody else removes those of maps that are no longer displayed or of another display scale.
 * The tiles are in directories map/tile size/zoom/x.
 *
 * @author Christian Pesch
 */

class PersistentTileCacheCleaner {
    private static final Logger log = Logger.getLogger(PersistentTileCacheCleaner.class.getName());
    private static final String TILE_EXTENSION = ".tile";

    private final Path directory;
    private final String tileSize;
    private final long maximumBytes;
    private final long maximumAge;

    private record CachedTile(Path path, long bytes, long downloaded) {
    }

    /**
     * @param maximumAge the milliseconds after which a tile would be downloaded again anyway: older
     *                   ones of another tile size are deleted
     */
    PersistentTileCacheCleaner(File directory, int tileSize, long maximumBytes, long maximumAge) {
        this.directory = directory.toPath();
        this.tileSize = Integer.toString(tileSize);
        this.maximumBytes = maximumBytes;
        this.maximumAge = maximumAge;
    }

    void clean(long now) throws IOException {
        if (!Files.isDirectory(directory))
            return;

        List<CachedTile> tiles = new ArrayList<>();
        int deleted = 0;
        for (CachedTile tile : findTiles()) {
            if (isOtherTileSize(tile.path()) && tile.downloaded() + maximumAge < now && delete(tile))
                deleted++;
            else
                tiles.add(tile);
        }

        long bytes = tiles.stream().mapToLong(CachedTile::bytes).sum();
        tiles.sort(comparingLong(CachedTile::downloaded));
        for (CachedTile tile : tiles) {
            if (bytes <= maximumBytes)
                break;
            if (delete(tile)) {
                bytes -= tile.bytes();
                deleted++;
            }
        }

        if (deleted > 0) {
            deleteEmptyDirectories();
            log.info("Deleted " + deleted + " cached tiles, kept " + bytes + " bytes in " + directory);
        }
    }

    private boolean isOtherTileSize(Path path) {
        Path relative = directory.relativize(path);
        return relative.getNameCount() > 2 && !relative.getName(1).toString().equals(tileSize);
    }

    private List<CachedTile> findTiles() throws IOException {
        List<CachedTile> result = new ArrayList<>();
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (attributes.isRegularFile() && file.toString().endsWith(TILE_EXTENSION))
                    result.add(new CachedTile(file, attributes.size(), attributes.lastModifiedTime().toMillis()));
                return FileVisitResult.CONTINUE;
            }

            public FileVisitResult visitFileFailed(Path file, IOException e) {
                // a displayed map deletes its own tiles, too
                return FileVisitResult.CONTINUE;
            }
        });
        return result;
    }

    private boolean delete(CachedTile tile) {
        try {
            Files.deleteIfExists(tile.path());
            return true;
        } catch (IOException e) {
            log.fine("Cannot delete cached tile " + tile.path() + ": " + e);
            return false;
        }
    }

    // not those of the current tile size: a displayed map might be about to store a tile there
    private void deleteEmptyDirectories() throws IOException {
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                return FileVisitResult.CONTINUE;
            }

            public FileVisitResult postVisitDirectory(Path path, IOException e) throws IOException {
                if (directory.relativize(path).getNameCount() > 1 && isInOtherTileSize(path)) {
                    try {
                        Files.delete(path);
                    } catch (DirectoryNotEmptyException | NoSuchFileException ignored) {
                        // intentionally left empty
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private boolean isInOtherTileSize(Path path) {
        return !directory.relativize(path).getName(1).toString().equals(tileSize);
    }
}
