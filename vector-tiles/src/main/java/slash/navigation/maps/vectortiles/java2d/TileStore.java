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
package slash.navigation.maps.vectortiles.java2d;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.logging.Logger;
import java.util.stream.Stream;

import static java.lang.System.currentTimeMillis;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.util.concurrent.TimeUnit.DAYS;

/**
 * Loads tiles and the other files of a map and keeps them on disk as the server sent them.
 * <p>
 * The directory has a size limit: beyond it, the files that have not been used for the longest time go.
 * Threads that ask for the same URL at the same time share one download. Several applications can use
 * the directory, as every file is written under another name first and then moved into place.
 *
 * @author Christian Pesch
 */

class TileStore {
    private static final Logger log = Logger.getLogger(TileStore.class.getName());
    private static final long TOUCH_INTERVAL = DAYS.toMillis(1);
    private static final String TEMPORARY_SUFFIX = ".tmp";

    /**
     * Downloads a file.
     */
    interface Fetcher {
        /**
         * @throws IOException if the server cannot be reached, does not answer or does not have the file
         */
        byte[] fetch(String url) throws IOException;
    }

    private final File directory;
    private final long maximumBytes;
    private final Fetcher fetcher;
    private final Map<String, CompletableFuture<byte[]>> loading = new ConcurrentHashMap<>();

    // guarded by this
    private long bytes = -1;

    /**
     * @param maximumBytes the size the files in the directory may have together
     */
    TileStore(File directory, long maximumBytes, Fetcher fetcher) {
        this.directory = directory;
        this.maximumBytes = maximumBytes;
        this.fetcher = fetcher;
    }

    /**
     * @return the content of the file behind the URL, from disk if it is there
     * @throws IOException if the file is neither on disk nor can be downloaded
     */
    byte[] get(String url) throws IOException {
        CompletableFuture<byte[]> mine = new CompletableFuture<>();
        CompletableFuture<byte[]> other;
        while ((other = loading.putIfAbsent(url, mine)) != null) {
            byte[] result = await(other, url);
            if (result != null)
                return result;
            // the thread that downloaded has been interrupted, this one has not
        }

        try {
            byte[] result = load(url);
            mine.complete(result);
            return result;
        } catch (Throwable t) {
            // first, as the threads that wait for this download may start their own
            loading.remove(url, mine);
            // also errors: the threads that wait for this download must not wait forever
            mine.completeExceptionally(t);
            throw t;
        } finally {
            loading.remove(url, mine);
        }
    }

    /**
     * Makes sure that the file behind the URL is on disk, without reading it if it is.
     *
     * @throws IOException if the file is not on disk and cannot be downloaded
     */
    void preload(String url) throws IOException {
        if (!loading.containsKey(url) && !getFile(url).isFile())
            get(url);
    }

    /**
     * For a file that changes: asks the server and falls back to what is on disk.
     *
     * @return the content of the file behind the URL, from disk only if the server does not answer
     * @throws IOException if the file can neither be downloaded nor is on disk
     */
    byte[] getLatest(String url) throws IOException {
        File file = getFile(url);
        try {
            byte[] result = fetch(url);
            try {
                write(file, result);
            } catch (IOException | RuntimeException e) {
                log.warning("Cannot keep " + url + " on disk: " + e);
            }
            return result;
        } catch (InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            try {
                byte[] result = Files.readAllBytes(file.toPath());
                log.info("Using the stored copy of " + url + ": " + e.getMessage());
                return result;
            } catch (IOException notOnDisk) {
                throw e;
            }
        }
    }

    /**
     * Forgets a file whose content turned out to be of no use, so that it is downloaded again.
     */
    void remove(String url) {
        File file = getFile(url);
        synchronized (this) {
            long size = file.length();
            try {
                if (Files.deleteIfExists(file.toPath()) && bytes != -1)
                    bytes -= size;
            } catch (IOException e) {
                log.warning("Cannot delete " + file + ": " + e);
            }
        }
    }

    /**
     * @throws InterruptedIOException only if the thread has been interrupted: a timeout is one, too, but
     *                                means that the server failed
     */
    private byte[] fetch(String url) throws IOException {
        byte[] result;
        try {
            result = fetcher.fetch(url);
        } catch (InterruptedIOException e) {
            if (Thread.currentThread().isInterrupted())
                throw e;
            throw new IOException("No answer for " + url + ": " + e.getMessage(), e);
        }
        if (result == null)
            throw new IOException("No content for " + url);
        return result;
    }

    /**
     * @return the result of another thread, null if that one has been interrupted
     */
    private static byte[] await(CompletableFuture<byte[]> future, String url) throws IOException {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while waiting for " + url);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof InterruptedIOException)
                return null;
            throw new IOException("Cannot load " + url + ": " + e.getCause().getMessage(), e.getCause());
        }
    }

    private byte[] load(String url) throws IOException {
        File file = getFile(url);
        try {
            byte[] result = Files.readAllBytes(file.toPath());
            // the time of the last use decides what goes first; once a day is exact enough
            long now = currentTimeMillis();
            if (now - file.lastModified() > TOUCH_INTERVAL && !file.setLastModified(now))
                log.fine("Cannot touch " + file);
            return result;
        } catch (IOException e) {
            // not on disk, or not readable
        }

        byte[] result = fetch(url);
        try {
            write(file, result);
        } catch (IOException | RuntimeException e) {
            log.warning("Cannot keep " + url + " on disk: " + e);
        }
        return result;
    }

    // visible for testing
    File getFile(String url) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(url.getBytes(UTF_8));
            String name = HexFormat.of().formatHex(hash, 0, 16);
            // not too many files in one directory
            return new File(new File(directory, name.substring(0, 2)), name);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void write(File file, byte[] content) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        Path temporary = Files.createTempFile(file.getParentFile().toPath(), file.getName(), TEMPORARY_SUFFIX);
        long replaced;
        try {
            Files.write(temporary, content);
            replaced = file.length();
            Files.move(temporary, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }

        synchronized (this) {
            if (bytes == -1)
                bytes = scan().stream().mapToLong(Entry::size).sum();
            else
                bytes += content.length - replaced;
            if (bytes > maximumBytes)
                bytes = trim();
        }
    }

    private record Entry(Path path, long size, long lastModified) {
    }

    private List<Entry> scan() throws IOException {
        List<Entry> result = new ArrayList<>();
        if (!directory.isDirectory())
            return result;
        try (Stream<Path> paths = Files.walk(directory.toPath(), 2)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                File file = path.toFile();
                if (file.isFile())
                    result.add(new Entry(path, file.length(), file.lastModified()));
            }
        }
        return result;
    }

    /**
     * Deletes the files with the oldest last use until a tenth of the limit is free again, so that
     * this does not run for every new file.
     *
     * @return the size of the remaining files
     */
    private long trim() throws IOException {
        List<Entry> entries = scan();
        entries.sort(Comparator.comparingLong(Entry::lastModified));
        long size = entries.stream().mapToLong(Entry::size).sum();
        long now = currentTimeMillis();
        int deleted = 0;
        for (Entry entry : entries) {
            boolean abandoned = entry.path().toString().endsWith(TEMPORARY_SUFFIX) && now - entry.lastModified() > TOUCH_INTERVAL;
            if (size <= maximumBytes - maximumBytes / 10 && !abandoned)
                continue;
            // a download in progress of another application
            if (entry.path().toString().endsWith(TEMPORARY_SUFFIX) && !abandoned)
                continue;
            try {
                Files.deleteIfExists(entry.path());
                size -= entry.size();
                deleted++;
            } catch (IOException e) {
                log.fine("Cannot delete " + entry.path() + ": " + e);
            }
        }
        log.info("Deleted " + deleted + " cached files of vector maps, " + size / 1024 + " KB remain in " + directory);
        return size;
    }
}
