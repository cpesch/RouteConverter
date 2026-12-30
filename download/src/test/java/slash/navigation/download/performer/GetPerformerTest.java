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
package slash.navigation.download.performer;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import slash.navigation.download.Checksum;
import slash.navigation.download.Download;
import slash.navigation.download.DownloadManager;
import slash.navigation.download.FileAndChecksum;
import slash.navigation.download.State;
import slash.navigation.download.executor.DownloadExecutor;
import slash.navigation.rest.RFC2616;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import static java.io.File.createTempFile;
import static java.util.Collections.singletonList;
import static java.util.logging.Level.INFO;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.download.Action.Copy;
import static slash.navigation.download.ChecksumReportPolicy.isReportableChecksum;

/**
 * Hermetic (no external network) tests that a download's scratch temp file is deleted on the
 * failure paths added for the "delete download scratch temp files on failure/removal" fix:
 * a completed-but-invalid transfer ({@link GetPerformer#postProcess}) and a failed transfer
 * that never reaches {@code postProcess} ({@link GetPerformer#run}'s final {@code else} branch).
 *
 * @author Christian Pesch
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
public class GetPerformerTest {
    private static final String BODY = "Lorem ipsum dolor sit amet";
    // second precision: HTTP dates carry no milliseconds, so this round-trips through RFC 1123
    private static final long LAST_MODIFIED = 1_700_000_123_000L;

    private HttpServer server;
    private final AtomicInteger bodiesServed = new AtomicInteger();
    private DownloadManager manager;
    private File target, queueFile;

    @BeforeEach
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", exchange -> {
            byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
            bodiesServed.incrementAndGet();
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
            exchange.close();
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.createContext("/ok-last-modified", exchange -> {
            byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
            bodiesServed.incrementAndGet();
            exchange.getResponseHeaders().add("Last-Modified", RFC2616.formatDate(LAST_MODIFIED));
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
            exchange.close();
        });
        server.start();

        queueFile = createTempFile("queueFile", ".xml");
        manager = new DownloadManager(queueFile);
        target = createTempFile("local", ".txt");
        assertTrue(target.delete());
    }

    @AfterEach
    public void tearDown() {
        manager.dispose();
        server.stop(0);
        if (target.exists())
            target.delete();
        if (queueFile.exists() && !queueFile.delete())
            queueFile.deleteOnExit();
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private List<String> downloadAndCollectInfoMessages(String url) {
        List<String> messages = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= INFO.intValue())
                    messages.add(record.getMessage());
            }

            public void flush() {
            }

            public void close() {
            }
        };
        Logger logger = Logger.getLogger(GetPerformer.class.getName());
        logger.addHandler(handler);
        try {
            Download download = manager.queueForDownload("logged", url, Copy, new FileAndChecksum(target, null), null);
            manager.waitForCompletion(singletonList(download));
        } finally {
            logger.removeHandler(handler);
        }
        return messages;
    }

    @Test
    public void testLogsOneLineForDownload() {
        String url = url("/ok");
        List<String> messages = downloadAndCollectInfoMessages(url);
        assertEquals(1, messages.size(), messages.toString());
        assertTrue(messages.get(0).matches("200 " + Pattern.quote(url) + ", " + BODY.length() + " bytes, \\d+ ms"), messages.get(0));
    }

    @Test
    public void testLogsOneLineForFailedDownload() {
        String url = url("/missing");
        List<String> messages = downloadAndCollectInfoMessages(url);
        assertEquals(1, messages.size(), messages.toString());
        assertTrue(messages.get(0).startsWith("404 " + url + ", "), messages.get(0));
    }

    @Test
    public void testValidateFailureDeletesTempFile() {
        // a checksum that can never match the downloaded bytes forces validate() to fail
        // after a fully completed transfer, exercising postProcess()'s cleanup
        Checksum wrongChecksum = new Checksum(null, (long) BODY.length() + 999L, "wrong-sha1");
        Download download = manager.queueForDownload("mismatching checksum", url("/ok"), Copy,
                new FileAndChecksum(target, wrongChecksum), null);
        manager.waitForCompletion(singletonList(download));

        assertEquals(State.ChecksumError, download.getState());
        assertEquals(1, bodiesServed.get());
        assertFalse(download.getTempFile().exists(), "temp file must be deleted after a failed validation");
    }

    @Test
    public void testValidateFailureCarriesAnnouncedContentLength() {
        // the Content-Length the response announced survives the failed validation, so a listener
        // can tell a completely transferred file from a truncated one (see GitHub #382)
        Checksum wrongChecksum = new Checksum(null, (long) BODY.length() + 999L, "wrong-sha1");
        Download download = manager.queueForDownload("mismatching checksum", url("/ok"), Copy,
                new FileAndChecksum(target, wrongChecksum), null);
        manager.waitForCompletion(singletonList(download));

        assertEquals(State.ChecksumError, download.getState());
        assertEquals((long) BODY.length(), (long) download.getAnnouncedContentLength());
        assertEquals((long) BODY.length(), (long) download.getFile().getActualChecksum().getContentLength());
    }

    @Test
    public void testValidateFailureCarriesAnnouncedLastModifiedEndToEnd() {
        // the genuine-rebuild path (see GitHub #382): a completed transfer whose validation fails
        // must carry the announced Last-Modified through to the actual checksum, because that is
        // what lets a listener prove the file is the build the server announced rather than a
        // truncated fragment of it
        Checksum wrongChecksum = new Checksum(null, (long) BODY.length() + 999L, "wrong-sha1");
        Download download = manager.queueForDownload("mismatching checksum", url("/ok-last-modified"),
                Copy, new FileAndChecksum(target, wrongChecksum), null);
        manager.waitForCompletion(singletonList(download));

        assertEquals(State.ChecksumError, download.getState());
        assertEquals((long) BODY.length(), (long) download.getAnnouncedContentLength());
        assertEquals(LAST_MODIFIED, (long) download.getAnnouncedLastModified());

        Checksum actual = download.getFile().getActualChecksum();
        assertEquals((long) BODY.length(), (long) actual.getContentLength());
        // copy() stamps the target with the announced Last-Modified and createChecksum() reads it
        // back, so the actual checksum's mtime mirrors the announced one
        assertEquals(LAST_MODIFIED, actual.getLastModified().getTimeInMillis());

        // exactly what ChecksumSender.failed() asks the policy, with the real download's values
        assertTrue(isReportableChecksum(download.getState(), download.getAnnouncedContentLength(),
                actual.getContentLength(), download.getAnnouncedLastModified(),
                actual.getLastModified().getTimeInMillis()));
    }

    @Test
    public void testFailedTransferDoesNotCarryAnnouncedValues() throws IOException {
        // a transport failure must not leave announced values behind that could vouch for
        // the content of the failed attempt
        Download download = new Download("missing resource", url("/missing"), Copy,
                new FileAndChecksum(target, null), null);
        manager.getModel().setDownloads(singletonList(download));
        DownloadExecutor executor = new DownloadExecutor(download, manager);
        GetPerformer performer = new GetPerformer();
        performer.setDownloadExecutor(executor);
        performer.run();

        assertEquals(State.Failed, download.getState());
        assertNull(download.getAnnouncedContentLength());
        assertNull(download.getAnnouncedLastModified());
    }

    @Test
    public void testFailedTransferDeletesTempFile() throws IOException {
        // a stale temp file left over from an earlier attempt must not survive a subsequent
        // failed transfer that never reaches postProcess() (run()'s final else branch)
        Download download = new Download("missing resource", url("/missing"), Copy,
                new FileAndChecksum(target, null), null);
        Files.write(download.getTempFile().toPath(), "leftover".getBytes(StandardCharsets.UTF_8));
        assertTrue(download.getTempFile().exists());

        // seed the model directly (queueForDownload()/queue() would build their own Download
        // with a fresh, empty temp file, defeating the pre-populated stale-file setup above)
        // and drive GetPerformer synchronously, exactly as DownloadExecutor.run() does
        manager.getModel().setDownloads(singletonList(download));
        DownloadExecutor executor = new DownloadExecutor(download, manager);
        GetPerformer performer = new GetPerformer();
        performer.setDownloadExecutor(executor);
        performer.run();

        assertEquals(State.Failed, download.getState());
        assertFalse(download.getTempFile().exists(), "stale temp file must be deleted after a failed download");
    }

    @Test
    public void testResumeCompletesAtTheAnnouncedByteAndSucceeds() throws IOException {
        // the off-by-one fix (GitHub #383): a resume must ask for and receive exactly the
        // remaining bytes, ending the temp file at precisely the catalog's content length
        byte[] fullBody = "ABCDEFGHIJKLMNO".getBytes(StandardCharsets.UTF_8); // 15 bytes
        byte[] prefix = Arrays.copyOfRange(fullBody, 0, 10);

        server.createContext("/resume", exchange -> {
            String range = exchange.getRequestHeaders().getFirst("Range");
            String[] bounds = range.substring("bytes=".length()).split("-");
            int start = Integer.parseInt(bounds[0]);
            int end = Integer.parseInt(bounds[1]);
            byte[] slice = Arrays.copyOfRange(fullBody, start, end + 1);
            exchange.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + end + "/" + fullBody.length);
            exchange.sendResponseHeaders(206, slice.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(slice);
            }
            exchange.close();
        });

        Checksum expectedChecksum = new Checksum(null, (long) fullBody.length, null);
        Download download = new Download("resume", url("/resume"), Copy,
                new FileAndChecksum(target, expectedChecksum), null);
        Files.write(download.getTempFile().toPath(), prefix);

        manager.getModel().setDownloads(singletonList(download));
        DownloadExecutor executor = new DownloadExecutor(download, manager);
        GetPerformer performer = new GetPerformer();
        performer.setDownloadExecutor(executor);
        performer.run();

        assertEquals(State.Succeeded, download.getState());
        assertEquals(fullBody.length, target.length());
        assertFalse(download.getTempFile().exists(), "temp file must be deleted after a successful resume");
    }

    @Test
    public void testTruncatedDownloadFailsAndKeepsTempFileForResume() throws IOException {
        // a connection dropping mid-body must not let the partially written file reach
        // bringToTarget(): the existing target must survive and the temp file, being shorter
        // than the announced Content-Length, must be kept for a later resume (GitHub #383).
        //
        // this bypasses HttpServer's own promised-vs-written mismatch handling: that only
        // aborts the connection on close() without necessarily flushing the partial body
        // first, which on some platforms leaves the client blocked reading nothing until
        // its response timeout fires instead of observing a prompt truncated transfer.
        int port = startTruncatingServer(100, 60);

        Download download = manager.queueForDownload("truncated", "http://127.0.0.1:" + port + "/truncated", Copy,
                new FileAndChecksum(target, null), null);
        manager.waitForCompletion(singletonList(download));

        assertEquals(State.Failed, download.getState());
        assertFalse(target.exists(), "target must not be created from a truncated transfer");
        assertTrue(download.getTempFile().exists(), "temp file must survive a truncated transfer for a later resume");
        // the partial body itself is what a resume continues from, so assert it arrived rather
        // than letting a platform that drops it pass this test with an empty temp file
        assertEquals(60, download.getTempFile().length(), "temp file must hold the bytes that did arrive");
    }

    // a raw socket server that sends only `actualBodyBytes` of a `declaredContentLength`
    // response, then half-closes so the client reads those bytes and hits EOF before the
    // announced length -- a deterministic truncation on every platform, unlike
    // HttpServer's own abort-on-close.
    //
    // it must be an orderly FIN (shutdownOutput), never an abortive RST via
    // setSoLinger(true, 0): Windows discards data still sitting in the receiver's buffer
    // when an RST arrives, so the client saw the reset with none of the partial body and
    // left no temp file to resume from -- green on Linux and macOS, red on the Windows
    // build job (first exposed by the prerelease run on 2026-09-13, commit bad612065).
    // TCP orders the FIN behind the bytes already written, so a half-close cannot race them.
    private int startTruncatingServer(int declaredContentLength, int actualBodyBytes) throws IOException {
        ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread thread = new Thread(() -> {
            try (ServerSocket toClose = serverSocket; Socket socket = serverSocket.accept()) {
                BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
                String line;
                while ((line = in.readLine()) != null && !line.isEmpty()) {
                    // consume the request line and headers
                }
                OutputStream out = socket.getOutputStream();
                out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + declaredContentLength + "\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.ISO_8859_1));
                out.write("x".repeat(actualBodyBytes).getBytes(StandardCharsets.UTF_8));
                out.flush();
                // FIN after the flushed bytes: the client reads the partial body, then EOF
                socket.shutdownOutput();
            } catch (IOException e) {
                // best-effort test server; the client-side assertions surface any real failure
            }
        }, "truncating-test-server");
        thread.setDaemon(true);
        thread.start();
        return serverSocket.getLocalPort();
    }
}
