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

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.rest.RFC2616;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.singletonList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.common.type.CompactCalendar.fromMillis;
import static slash.navigation.download.Action.Copy;
import static slash.navigation.download.Action.Extract;
import static slash.navigation.download.State.ChecksumError;
import static slash.navigation.download.State.NotModified;
import static slash.navigation.download.State.Outdated;
import static slash.navigation.download.State.Succeeded;

/**
 * Downloads files that the server has rebuilt after the catalog was updated, against a local
 * {@link HttpServer}: they succeed and stay valid when the queue is loaded and compared with the
 * catalog at the next start.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
public class DownloadManagerNewerBuildTest {
    private static final long HOUR = 3_600_000L, DAY = 24 * HOUR;
    // even seconds: a zip entry cannot hold odd ones
    private static final long NEW_BUILD = 1_796_000_000_000L, OLD_BUILD = NEW_BUILD - 90 * DAY, NEXT_BUILD = NEW_BUILD + 30 * DAY;
    private static final byte[] NEW_MAP = "the map with the data of December".getBytes(UTF_8);
    private static final String MAP = "Hamburg_oam.osm.map", ETAG = "\"december\"";

    @TempDir
    public File directory;
    private HttpServer server;
    private DownloadManager manager;
    private byte[] body;
    private Long lastModified = NEW_BUILD;

    @BeforeEach
    public void setUp() throws IOException {
        body = NEW_MAP;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("ETag", ETAG);
            if (lastModified != null)
                exchange.getResponseHeaders().add("Last-Modified", RFC2616.formatDate(lastModified));
            if (ETAG.equals(exchange.getRequestHeaders().getFirst("If-None-Match")))
                exchange.sendResponseHeaders(304, -1);
            else {
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
            exchange.close();
        });
        server.start();
        manager = newManager();
    }

    @AfterEach
    public void tearDown() throws InterruptedException {
        server.stop(0);
        disposeManager();
    }

    // the thread of a completed download may still be writing queue.xml: Windows then fails to
    // delete the directory, and a restarted manager could read an incomplete queue
    private void disposeManager() throws InterruptedException {
        manager.dispose();
        assertTrue(manager.awaitTermination());
    }

    private DownloadManager newManager() {
        DownloadManager result = new DownloadManager(new File(directory, "queue.xml"));
        result.loadQueue();
        return result;
    }

    private void restart() throws InterruptedException {
        disposeManager();
        manager.saveQueue();
        manager = newManager();
    }

    private String url(String name) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/" + name;
    }

    private static byte[] zip() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            ZipEntry entry = new ZipEntry(MAP);
            entry.setTime(NEW_BUILD - HOUR);
            out.putNextEntry(entry);
            out.write(NEW_MAP);
        }
        return bytes.toByteArray();
    }

    // new instances for each use, as the catalog creates them
    private FileAndChecksum map(Checksum... checksums) {
        return FileAndChecksum.forChecksums(new File(directory, "Hamburg.map"), List.of(checksums));
    }

    private FileAndChecksum mapsDirectory(Checksum... checksums) {
        File maps = new File(directory, "maps");
        assertTrue(maps.isDirectory() || maps.mkdir());
        return FileAndChecksum.forChecksums(maps, List.of(checksums));
    }

    private List<FileAndChecksum> fragment(Checksum... checksums) {
        return singletonList(FileAndChecksum.forChecksums(new File(new File(directory, "maps"), MAP), List.of(checksums)));
    }

    private static Checksum build(long lastModified, long contentLength, String sha1) {
        return new Checksum(fromMillis(lastModified), contentLength, sha1);
    }

    private Download copy(Checksum... checksums) {
        Download download = manager.queueForDownload("map", url("Hamburg.map"), Copy, map(checksums), null);
        manager.waitForCompletion(singletonList(download));
        return download;
    }

    private Download extract(Checksum archive, Checksum map) {
        Download download = manager.queueForDownload("zip", url("Hamburg.zip"), Extract, mapsDirectory(archive), fragment(map));
        manager.waitForCompletion(singletonList(download));
        return download;
    }

    @Test
    public void newerFileSucceeds() {
        assertEquals(Succeeded, copy(build(OLD_BUILD, NEW_MAP.length + 5, "old")).getState());
    }

    @Test
    public void sameDateWithOtherContentFails() {
        assertEquals(ChecksumError, copy(build(NEW_BUILD, NEW_MAP.length, "other")).getState());
    }

    @Test
    public void olderFileFails() {
        assertEquals(ChecksumError, copy(build(NEXT_BUILD, NEW_MAP.length, "next")).getState());
    }

    @Test
    public void farSmallerFileFails() {
        assertEquals(ChecksumError, copy(build(OLD_BUILD, 1_000_000L, "old")).getState());
    }

    @Test
    public void fileWithoutAnnouncedLastModifiedFails() {
        lastModified = null;
        assertEquals(ChecksumError, copy(build(OLD_BUILD, NEW_MAP.length, "old")).getState());
    }

    @Test
    public void newerFileStaysValidAfterRestart() throws Exception {
        Checksum old = build(OLD_BUILD, NEW_MAP.length + 5, "old");
        copy(old);
        restart();

        Download download = manager.addOrUpdateInQueue("map", url("Hamburg.map"), Copy, map(old), null);
        manager.scanForOutdatedFilesInQueue();
        assertEquals(Succeeded, download.getState());
    }

    @Test
    public void newerFileIsOutdatedOnceTheCatalogKnowsALaterBuild() throws Exception {
        copy(build(OLD_BUILD, NEW_MAP.length + 5, "old"));
        restart();

        Download download = manager.addOrUpdateInQueue("map", url("Hamburg.map"), Copy,
                map(build(NEXT_BUILD, NEW_MAP.length, "next")), null);
        manager.scanForOutdatedFilesInQueue();
        assertEquals(Outdated, download.getState());
    }

    @Test
    public void damagedFileIsOutdatedAlthoughItWasAccepted() throws Exception {
        Checksum old = build(OLD_BUILD, NEW_MAP.length + 5, "old");
        File file = copy(old).getFile().getFile();
        restart();

        Files.writeString(file.toPath(), "damaged");
        assertTrue(file.setLastModified(NEW_BUILD));
        Download download = manager.addOrUpdateInQueue("map", url("Hamburg.map"), Copy, map(old), null);
        manager.scanForOutdatedFilesInQueue();
        assertEquals(Outdated, download.getState());
    }

    @Test
    public void newerArchiveSucceedsAndStaysValid() throws Exception {
        body = zip();
        Checksum oldArchive = build(OLD_BUILD, body.length + 5, "old"), oldMap = build(OLD_BUILD, NEW_MAP.length + 5, "old map");
        assertEquals(Succeeded, extract(oldArchive, oldMap).getState());
        restart();

        Download download = manager.addOrUpdateInQueue("zip", url("Hamburg.zip"), Extract, mapsDirectory(oldArchive), fragment(oldMap));
        manager.scanForOutdatedFilesInQueue();
        assertEquals(Succeeded, download.getState());

        // downloading it again neither fetches it once more nor forgets that it was accepted
        assertEquals(NotModified, extract(oldArchive, oldMap).getState());
        restart();
        download = manager.addOrUpdateInQueue("zip", url("Hamburg.zip"), Extract, mapsDirectory(oldArchive), fragment(oldMap));
        manager.scanForOutdatedFilesInQueue();
        assertEquals(NotModified, download.getState());
    }

    @Test
    public void knownArchiveWithUnknownContentSucceeds() throws IOException {
        body = zip();
        Checksum oldMap = build(OLD_BUILD, NEW_MAP.length + 5, "old map");
        assertEquals(Succeeded, extract(build(NEW_BUILD, body.length, null), oldMap).getState());
    }

    @Test
    public void olderArchiveFails() throws IOException {
        body = zip();
        assertEquals(ChecksumError, extract(build(NEXT_BUILD, body.length + 5, "next"),
                build(NEXT_BUILD, NEW_MAP.length + 5, "next map")).getState());
    }
}
