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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link TileStore}.
 *
 * @author Christian Pesch
 */

public class TileStoreTest {
    private static final String URL = "https://example.org/tiles/11/1081/670";

    @TempDir
    File directory;

    private final AtomicInteger fetches = new AtomicInteger();

    private TileStore store(long maximumBytes) {
        return new TileStore(directory, maximumBytes, url -> {
            fetches.incrementAndGet();
            return url.getBytes(UTF_8);
        });
    }

    private long countFiles() throws IOException {
        try (Stream<Path> paths = Files.walk(directory.toPath())) {
            return paths.filter(Files::isRegularFile).count();
        }
    }

    @Test
    public void testLatestAsksTheServerAndFallsBackToTheDisk() throws IOException {
        AtomicInteger version = new AtomicInteger(1);
        TileStore store = new TileStore(directory, 1024, url -> {
            if (version.get() == 0)
                throw new IOException("Status 503 for " + url);
            return ("version " + version.get()).getBytes(UTF_8);
        });

        assertEquals("version 1", new String(store.getLatest(URL), UTF_8));
        version.set(2);
        assertEquals("version 2", new String(store.getLatest(URL), UTF_8));
        assertEquals(1, countFiles());
        // the server is gone
        version.set(0);
        assertEquals("version 2", new String(store.getLatest(URL), UTF_8));
        assertTrue(assertThrows(IOException.class, () -> store.getLatest(URL + "/other")).getMessage().contains("503"));
    }

    @Test
    public void testDownloadsOnceAndReadsFromDiskAfterwards() throws IOException {
        TileStore store = store(1024);

        assertArrayEquals(URL.getBytes(UTF_8), store.get(URL));
        assertArrayEquals(URL.getBytes(UTF_8), store.get(URL));

        assertEquals(1, fetches.get());
        assertArrayEquals(URL.getBytes(UTF_8), Files.readAllBytes(store.getFile(URL).toPath()));
        assertEquals(1, countFiles());
    }

    @Test
    public void testAnotherStoreFindsTheFile() throws IOException {
        store(1024).get(URL);

        assertArrayEquals(URL.getBytes(UTF_8), store(1024).get(URL));

        assertEquals(1, fetches.get());
    }

    @Test
    public void testFilesHaveNamesThatEveryFileSystemTakes() {
        File file = store(1024).getFile("https://example.org/tiles/{z}/a:b?c=d*e");

        assertTrue(file.getName().matches("[0-9a-f]{32}"), file.getName());
        assertEquals(file.getName().substring(0, 2), file.getParentFile().getName());
        assertEquals(directory, file.getParentFile().getParentFile());
        assertFalse(file.equals(store(1024).getFile(URL)));
    }

    @Test
    public void testFailedDownloadIsReportedAndNotKept() throws IOException {
        AtomicInteger attempts = new AtomicInteger();
        TileStore store = new TileStore(directory, 1024, url -> {
            if (attempts.incrementAndGet() == 1)
                throw new IOException("Status 404 for " + url);
            return new byte[]{1};
        });

        IOException exception = assertThrows(IOException.class, () -> store.get(URL));
        assertTrue(exception.getMessage().contains("404"));
        assertEquals(0, countFiles());

        assertArrayEquals(new byte[]{1}, store.get(URL));
        assertEquals(2, attempts.get());
    }

    @Test
    public void testThreadsThatAskForTheSameUrlShareOneDownload() throws Exception {
        int threads = 8;
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        TileStore store = new TileStore(directory, 1024, url -> {
            fetches.incrementAndGet();
            started.countDown();
            try {
                assertTrue(release.await(10, SECONDS));
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            return new byte[]{7};
        });

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Future<byte[]>> results = new ArrayList<>();
            Callable<byte[]> get = () -> store.get(URL);
            results.add(executor.submit(get));
            // the others start while the first one is downloading
            assertTrue(started.await(10, SECONDS));
            for (int i = 1; i < threads; i++)
                results.add(executor.submit(get));
            Thread.sleep(200);
            release.countDown();

            for (Future<byte[]> result : results)
                assertArrayEquals(new byte[]{7}, result.get(10, SECONDS));
        } finally {
            executor.shutdownNow();
        }
        assertEquals(1, fetches.get());
    }

    @Test
    public void testThreadsThatShareAFailedDownloadAllFail() throws Exception {
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        TileStore store = new TileStore(directory, 1024, url -> {
            started.countDown();
            try {
                assertTrue(release.await(10, SECONDS));
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            throw new IOException("Status 503");
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<String> get = () -> assertThrows(IOException.class, () -> store.get(URL)).getMessage();
            Future<String> first = executor.submit(get);
            assertTrue(started.await(10, SECONDS));
            Future<String> second = executor.submit(get);
            Thread.sleep(200);
            release.countDown();

            assertTrue(first.get(10, SECONDS).contains("503"));
            assertTrue(second.get(10, SECONDS).contains("503"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void testDeletesTheFilesUsedLongestAgoBeyondTheSizeLimit() throws IOException {
        // every file has 100 bytes
        TileStore store = new TileStore(directory, 1000, url -> new byte[100]);
        long now = System.currentTimeMillis();
        for (int i = 0; i < 10; i++) {
            store.get(URL + i);
            // the higher the number, the longer ago
            assertTrue(store.getFile(URL + i).setLastModified(now - i * 60_000L));
        }
        assertEquals(10, countFiles());

        store.get(URL + "new");

        // 1100 bytes are too many: back to at most 900
        assertEquals(9, countFiles());
        assertTrue(store.getFile(URL + "new").exists());
        assertTrue(store.getFile(URL + 0).exists());
        assertTrue(store.getFile(URL + 7).exists());
        assertFalse(store.getFile(URL + 8).exists());
        assertFalse(store.getFile(URL + 9).exists());

        // room for one more
        store.get(URL + "more");
        assertEquals(10, countFiles());
    }

    @Test
    public void testCountsTheFilesThatAreThereAlready() throws IOException {
        TileStore first = new TileStore(directory, 1000, url -> new byte[400]);
        first.get(URL + 1);
        assertTrue(first.getFile(URL + 1).setLastModified(System.currentTimeMillis() - 60_000));
        first.get(URL + 2);
        assertTrue(first.getFile(URL + 2).setLastModified(System.currentTimeMillis() - 30_000));

        TileStore second = new TileStore(directory, 1000, url -> new byte[400]);
        second.get(URL + 3);

        assertEquals(2, countFiles());
        assertFalse(second.getFile(URL + 1).exists());
        assertTrue(second.getFile(URL + 2).exists());
        assertTrue(second.getFile(URL + 3).exists());
    }

    @Test
    public void testUsingAFileKeepsIt() throws IOException {
        TileStore store = new TileStore(directory, 1000, url -> new byte[400]);
        long old = System.currentTimeMillis() - 3 * 24 * 60 * 60_000L;
        store.get(URL + 1);
        assertTrue(store.getFile(URL + 1).setLastModified(old));
        store.get(URL + 2);
        assertTrue(store.getFile(URL + 2).setLastModified(old + 60_000));

        // reading the older one makes it the newer one
        store.get(URL + 1);
        store.get(URL + 3);

        assertTrue(store.getFile(URL + 1).exists());
        assertFalse(store.getFile(URL + 2).exists());
        assertTrue(store.getFile(URL + 3).exists());
    }

    /**
     * A timeout is an InterruptedIOException, but nobody has interrupted the thread.
     */
    @Test
    public void testTimeoutFallsBackToTheDisk() throws IOException {
        store(1024).getLatest(URL);
        TileStore store = new TileStore(directory, 1024, url -> {
            throw new SocketTimeoutException("Read timed out");
        });

        assertArrayEquals(URL.getBytes(UTF_8), store.getLatest(URL));
        IOException e = assertThrows(IOException.class, () -> store.get(URL + "/other"));
        assertFalse(e instanceof InterruptedIOException);
        assertTrue(e.getMessage().contains("Read timed out"));
    }

    @Test
    public void testInterruptedDownloadStaysInterrupted() {
        TileStore store = new TileStore(directory, 1024, url -> {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Request aborted");
        });

        try {
            assertThrows(InterruptedIOException.class, () -> store.get(URL));
        } finally {
            assertTrue(Thread.interrupted());
        }
    }

    @Test
    public void testThreadsDownloadThemselvesIfTheDownloadTheyWaitForIsInterrupted() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        TileStore store = new TileStore(directory, 1024, url -> {
            if (fetches.incrementAndGet() == 1) {
                started.countDown();
                try {
                    Thread.sleep(SECONDS.toMillis(10));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException("Request aborted");
                }
            }
            return url.getBytes(UTF_8);
        });
        Thread interrupted = new Thread(() -> assertThrows(InterruptedIOException.class, () -> store.get(URL)));
        interrupted.start();
        assertTrue(started.await(10, SECONDS));

        FutureTask<byte[]> result = new FutureTask<>(() -> store.get(URL));
        Thread waiting = new Thread(result);
        waiting.start();
        awaitWaiting(waiting);
        interrupted.interrupt();

        assertArrayEquals(URL.getBytes(UTF_8), result.get(10, SECONDS));
        assertEquals(2, fetches.get());
    }

    static void awaitWaiting(Thread thread) throws InterruptedException {
        long end = System.nanoTime() + SECONDS.toNanos(10);
        while (thread.getState() != Thread.State.WAITING) {
            assertTrue(System.nanoTime() < end, "the thread must wait");
            Thread.sleep(5);
        }
    }

    @Test
    public void testRemovedFileIsDownloadedAgain() throws IOException {
        TileStore store = store(1024);
        store.get(URL);

        store.remove(URL);
        store.remove(URL);

        assertEquals(0, countFiles());
        store.get(URL);
        assertEquals(2, fetches.get());
    }

    @Test
    public void testReplacedFileCountsOnce() throws IOException {
        // room for two files, but not for three
        TileStore store = store(URL.length() * 2L + 1);
        store.get(URL);
        for (int i = 0; i < 5; i++)
            store.getLatest(URL.replace("670", "671"));

        assertEquals(2, countFiles());
    }
}
