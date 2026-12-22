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

package slash.navigation.base;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import slash.common.type.CompactCalendar;
import slash.navigation.bcr.MTP0809Format;
import slash.navigation.columbus.ColumbusGpsType1Format;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;
import slash.navigation.igc.FlightRecorderDataFormat;
import slash.navigation.photo.PhotoFormat;
import slash.navigation.photo.PhotoPosition;
import slash.navigation.photo.TagState;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static slash.common.system.Platform.isWindows;

/**
 * Unit tests for {@link NavigationFormatParser} read/write paths that do not
 * need external sample files (those live in {@link NavigationFormatParserIT}):
 * reading from a string, an input stream, a file (small, large, and by
 * extension), remote URLs (large bodies, chunked responses, error responses),
 * writing and reading back, and the static file-count helper.
 *
 * @author Christian Pesch
 */
public class NavigationFormatParserTest {
    private final NavigationFormatParser parser = new NavigationFormatParser(new NavigationFormatRegistry());
    private final List<File> temporaryFiles = new ArrayList<>();

    private static final String GPX_11 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\">" +
            "<wpt lat=\"1.0\" lon=\"2.0\"><name>a</name></wpt></gpx>";

    private static final String COLUMBUS_HEADER = "INDEX,TAG,DATE,TIME,LATITUDE N/S,LONGITUDE E/W,HEIGHT,SPEED,HEADING,FIX MODE,VALID,PDOP,HDOP,VDOP,VOX\r\n";

    // a GPX with two independent lists: one route and one track
    private static final String GPX_11_TWO_ROUTES = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\">" +
            "<rte><name>r</name><rtept lat=\"1.0\" lon=\"2.0\"/><rtept lat=\"1.1\" lon=\"2.1\"/></rte>" +
            "<trk><name>t</name><trkseg><trkpt lat=\"3.0\" lon=\"4.0\"/><trkpt lat=\"3.1\" lon=\"4.1\"/></trkseg></trk>" +
            "</gpx>";

    @AfterEach
    public void tearDown() {
        for (File file : temporaryFiles)
            //noinspection ResultOfMethodCallIgnored
            file.delete();
    }

    // a Columbus GPS Type 1 body with the given number of track rows
    private static byte[] columbusBody(int rows) {
        StringBuilder builder = new StringBuilder(COLUMBUS_HEADER);
        for (int i = 1; i <= rows; i++)
            builder.append(i).append(",T,181129,120000,20.956431N,085.108008E,20,0,0,3D,SPS ,1.8,1.5,0.9,\r\n");
        return builder.toString().getBytes(US_ASCII);
    }

    private File temporaryFile(String suffix, byte[] content) throws IOException {
        File file = File.createTempFile("parser-test", suffix);
        temporaryFiles.add(file);
        Files.write(file.toPath(), content);
        return file;
    }

    @Test
    public void testReadFromString() throws IOException {
        ParserResult result = parser.read(GPX_11);
        assertTrue(result.isSuccessful());
        assertEquals(Gpx11Format.class, result.getFormat().getClass());
        assertEquals(1, result.getTheRoute().getPositionCount());
    }

    @Test
    public void testReadFromInputStream() throws IOException {
        ParserResult result = parser.read(new ByteArrayInputStream(GPX_11.getBytes(UTF_8)));
        assertTrue(result.isSuccessful());
        assertEquals(Gpx11Format.class, result.getFormat().getClass());
    }

    @Test
    public void testReadFromFile() throws IOException {
        ParserResult result = parser.read(temporaryFile(".gpx", GPX_11.getBytes(UTF_8)));
        assertTrue(result.isSuccessful());
        assertEquals(Gpx11Format.class, result.getFormat().getClass());
        assertEquals(1, result.getTheRoute().getPositionCount());
    }

    @Test
    public void testReadColumbusFromFileByExtension() throws IOException {
        ParserResult result = parser.read(temporaryFile(".csv", columbusBody(5)));
        assertTrue(result.isSuccessful());
        assertEquals(ColumbusGpsType1Format.class, result.getFormat().getClass());
        assertEquals(5, result.getTheRoute().getPositionCount());
    }

    @Test
    public void testReadLargeFileFromDisk() throws IOException {
        byte[] body = columbusBody(20000);
        assertTrue(body.length > NavigationFormatParser.TOTAL_BUFFER_SIZE);
        ParserResult result = parser.read(temporaryFile(".csv", body));
        assertTrue(result.isSuccessful());
        assertEquals(ColumbusGpsType1Format.class, result.getFormat().getClass());
        assertEquals(20000, result.getTheRoute().getPositionCount());
    }

    @Test
    public void testReadFileLargerThanProbeCap() throws IOException {
        // a large XML comment pads the file past the probe cap; detection must
        // still read the route with the mark() size bounded at TOTAL_BUFFER_SIZE
        String padding = "<!--" + "0".repeat(NavigationFormatParser.TOTAL_BUFFER_SIZE) + "-->";
        ParserResult result = parser.read(temporaryFile(".gpx", (GPX_11 + padding).getBytes(UTF_8)));
        assertTrue(result.isSuccessful());
        assertEquals(Gpx11Format.class, result.getFormat().getClass());
        assertEquals(1, result.getTheRoute().getPositionCount());
    }

    @Test
    public void testMarkSizeFor() {
        assertEquals(0, NavigationFormatParser.markSizeFor(0L));
        assertEquals(1, NavigationFormatParser.markSizeFor(1L));
        assertEquals(NavigationFormatParser.TOTAL_BUFFER_SIZE - 1,
                NavigationFormatParser.markSizeFor((long) NavigationFormatParser.TOTAL_BUFFER_SIZE - 1));
        assertEquals(NavigationFormatParser.TOTAL_BUFFER_SIZE,
                NavigationFormatParser.markSizeFor((long) NavigationFormatParser.TOTAL_BUFFER_SIZE));
        assertEquals(NavigationFormatParser.TOTAL_BUFFER_SIZE,
                NavigationFormatParser.markSizeFor((long) NavigationFormatParser.TOTAL_BUFFER_SIZE + 1));
        // a file above 2 GiB must not overflow the int mark size into a negative value
        assertEquals(NavigationFormatParser.TOTAL_BUFFER_SIZE, NavigationFormatParser.markSizeFor(3_000_000_000L));
        assertEquals(NavigationFormatParser.TOTAL_BUFFER_SIZE, NavigationFormatParser.markSizeFor(Long.MAX_VALUE));
        // an unreadable file reports a length of 0
        assertEquals(0, NavigationFormatParser.markSizeFor(-1L));
    }

    @Test
    public void testReadRemoteFileLargerThanDefaultBuffer() throws Exception {
        byte[] body = columbusBody(20000);
        // the body must exceed the default buffer to exercise the mark()/reset() path
        assertTrue(body.length > NavigationFormatParser.TOTAL_BUFFER_SIZE);
        withServer(body, /* withContentLength */ true, url -> {
            ParserResult result = parser.read(url);
            assertTrue(result.isSuccessful());
            assertEquals(ColumbusGpsType1Format.class, result.getFormat().getClass());
        });
    }

    @Test
    public void testReadRemoteFileChunkedWithoutContentLength() throws Exception {
        byte[] body = columbusBody(20000);
        // a chunked response carries no Content-Length; detection must still work
        withServer(body, /* withContentLength */ false, url -> {
            ParserResult result = parser.read(url);
            assertTrue(result.isSuccessful());
            assertEquals(ColumbusGpsType1Format.class, result.getFormat().getClass());
        });
    }

    @Test
    public void testReadRemoteNotFoundThrows() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            URL url = new URI("http://127.0.0.1:" + server.getAddress().getPort() + "/missing").toURL();
            parser.read(url);
            fail("expected IOException for HTTP 404");
        } catch (IOException expected) {
            // openStream() rejects the error response
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void testWriteAndReadBack() throws IOException {
        ParserResult read = parser.read(GPX_11);
        File target = File.createTempFile("parser-test", ".gpx");
        temporaryFiles.add(target);

        parser.write(read.getTheRoute(), new Gpx11Format(), target);

        ParserResult reread = parser.read(target);
        assertTrue(reread.isSuccessful());
        assertEquals(Gpx11Format.class, reread.getFormat().getClass());
        assertEquals(1, reread.getTheRoute().getPositionCount());
    }

    @Test
    public void testGetNumberOfFilesToWriteFor() throws IOException {
        Gpx11Format format = new Gpx11Format();
        ParserResult result = parser.read(GPX_11);
        // one position and a format with a large per-file limit => a single file
        assertEquals(1, NavigationFormatParser.getNumberOfFilesToWriteFor(result.getTheRoute(), format, false));
    }

    @Test
    public void testGetNumberOfFilesToWriteForSplitsLargeRoute() throws IOException {
        ParserResult result = parser.read(temporaryFile(".csv", columbusBody(250)));
        assertEquals(250, result.getTheRoute().getPositionCount());
        // MTP0809 caps at 1 + 99 + 1 = 101 positions per file => ceil(250 / 101) = 3 files
        assertEquals(3, NavigationFormatParser.getNumberOfFilesToWriteFor(result.getTheRoute(), new MTP0809Format(), false));
    }

    @Test
    public void testReadMultipleRoutes() throws IOException {
        ParserResult result = parser.read(GPX_11_TWO_ROUTES);
        assertTrue(result.isSuccessful());
        assertEquals(Gpx11Format.class, result.getFormat().getClass());
        assertEquals(2, result.getAllRoutes().size());
    }

    @Test
    public void testWriteMultipleRoutesToSingleFile() throws IOException {
        List<BaseRoute<?, ?>> routes = parser.read(GPX_11_TWO_ROUTES).getAllRoutes();
        assertEquals(2, routes.size());
        File target = File.createTempFile("parser-test", ".gpx");
        temporaryFiles.add(target);

        parser.write(routes, new Gpx11Format(), target);

        ParserResult reread = parser.read(target);
        assertTrue(reread.isSuccessful());
        assertEquals(2, reread.getAllRoutes().size());
    }

    @Test
    public void testReadFromStringPreservesNonAsciiCharacters() throws IOException {
        ParserResult result = parser.read("51.0450383,7.0508300,San Nicolò");
        assertTrue(result.isSuccessful());
        assertEquals("San Nicolò", result.getTheRoute().getPositions().get(0).getDescription());
    }

    @Test
    public void testReadEmptyInputIsLenientlySuccessful() throws IOException {
        // documents the firstSuccessfulFormat fallback: with no positions parsed,
        // the parser still reports the first format that did not throw
        ParserResult result = parser.read("");
        assertTrue(result.isSuccessful());
    }

    // simulates a candidate format that, like a real one can on an unrelated large file
    // (rc/RouteConverter#188), reads past the probe cap before declining to handle the source
    private static final class OverrunFormat extends Gpx11Format {
        public void read(InputStream source, ParserContext<GpxRoute> context) throws IOException {
            source.readAllBytes();
            throw new IOException("does not recognize this format");
        }
    }

    @Test
    public void testProbeContinuesAfterAFormatReadsPastTheCap() throws IOException {
        byte[] body = columbusBody(60000);
        assertTrue(body.length > NavigationFormatParser.TOTAL_BUFFER_SIZE);
        File file = temporaryFile(".hst", body);

        List<NavigationFormat<?>> formats = List.of(new OverrunFormat(), new ColumbusGpsType1Format());
        ParserResult result = parser.read(file, formats);

        assertTrue(result.isSuccessful());
        assertEquals(ColumbusGpsType1Format.class, result.getFormat().getClass());
        assertEquals(60000, result.getTheRoute().getPositionCount());
    }

    // simulates the file disappearing between probes, so the reopen attempt after a failed
    // reset() (source.get(), i.e. openFileInputStream) throws instead of returning null
    // (rc/RouteConverter#194)
    private static final class DeletesFileWhileOverrunningFormat extends Gpx11Format {
        private final File file;

        DeletesFileWhileOverrunningFormat(File file) {
            this.file = file;
        }

        public void read(InputStream source, ParserContext<GpxRoute> context) throws IOException {
            source.readAllBytes();
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            throw new IOException("does not recognize this format");
        }
    }

    @Test
    public void testReopenThrowingDuringProbeStopsWithoutPropagating() throws IOException {
        // Windows refuses to unlink a file that is still open, so DeletesFileWhileOverrunningFormat's
        // delete() is a no-op there: the reopen succeeds, probing reaches ColumbusGpsType1Format and
        // the parse is successful. The scenario under test - the source vanishing between probes -
        // cannot be provoked this way on Windows, so skip rather than assert POSIX semantics.
        assumeFalse(isWindows(), "a file cannot be unlinked while open on Windows");

        byte[] body = columbusBody(60000);
        assertTrue(body.length > NavigationFormatParser.TOTAL_BUFFER_SIZE);
        File file = temporaryFile(".hst", body);

        List<NavigationFormat<?>> formats = List.of(new DeletesFileWhileOverrunningFormat(file), new ColumbusGpsType1Format());
        // the file is gone by the time probing tries to reopen it after the failed reset(),
        // so openFileInputStream's UncheckedIOException must stop probing, not propagate
        ParserResult result = parser.read(file, formats);

        assertFalse(result.isSuccessful());
    }

    @Test
    public void testSingleUseInputStreamStillBreaksOnResetFailure() throws IOException {
        byte[] body = columbusBody(60000);
        assertTrue(body.length > NavigationFormatParser.TOTAL_BUFFER_SIZE);

        List<NavigationFormat<?>> formats = List.of(new OverrunFormat(), new ColumbusGpsType1Format());
        // a raw InputStream cannot be re-opened after a failed reset(), so probing still stops
        // at the overrunning candidate instead of reaching the correct format afterwards
        ParserResult result = parser.read(new ByteArrayInputStream(body), formats);

        assertFalse(result.isSuccessful());
    }

    private interface UrlConsumer {
        void accept(URL url) throws Exception;
    }

    private void withServer(byte[] body, boolean withContentLength, UrlConsumer consumer) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/file", exchange -> {
            // responseLength 0 => chunked (no Content-Length); body.length => fixed Content-Length
            exchange.sendResponseHeaders(200, withContentLength ? body.length : 0);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(body);
            }
        });
        server.start();
        try {
            consumer.accept(new URI("http://127.0.0.1:" + server.getAddress().getPort() + "/file").toURL());
        } finally {
            server.stop(0);
        }
    }

    private static GpxRoute route(CompactCalendar... times) {
        List<GpxPosition> positions = new ArrayList<>();
        for (CompactCalendar time : times)
            positions.add(new GpxPosition(8.0, 50.0 + positions.size(), 100.0, null, time, "p" + positions.size()));
        return new GpxRoute(new Gpx11Format(), RouteCharacteristics.Track, "track", null, positions);
    }

    @Test
    public void testAFailedWriteKeepsTheExistingFile() throws IOException {
        File target = temporaryFile(".igc", "old flight".getBytes(UTF_8));
        // the format declines positions without a time
        assertThrows(IOException.class, () ->
                parser.write(route(CompactCalendar.fromMillis(1700000000000L), null), new FlightRecorderDataFormat(), target));
        assertEquals("old flight", Files.readString(target.toPath()));
    }

    @Test
    public void testAFailedWriteOfSeveralListsKeepsTheExistingFile() throws IOException {
        File target = temporaryFile(".gpx", "old routes".getBytes(UTF_8));
        Gpx11Format failing = new Gpx11Format() {
            public void write(List<GpxRoute> routes, OutputStream target) throws IOException {
                target.write(42);
                throw new IOException("Disk is on fire");
            }
        };
        List<BaseRoute<?, ?>> routes = new ArrayList<>();
        routes.add(route((CompactCalendar) null));
        assertThrows(IOException.class, () -> parser.write(routes, failing, target));
        assertEquals("old routes", Files.readString(target.toPath()));
    }

    @Test
    public void testAFailedWriteOfAPhotoKeepsItsFile() throws IOException {
        File photo = temporaryFile(".jpg", "not an image".getBytes(UTF_8));
        PhotoPosition position = new PhotoPosition(TagState.Taggable, null, "photo", null);
        position.setOrigin(photo);
        PhotoFormat format = new PhotoFormat();
        assertThrows(IOException.class, () -> format.write(
                format.createRoute(RouteCharacteristics.Waypoints, "photo", new ArrayList<>(List.of(position))), (OutputStream) null, 0, 1));
        assertEquals("not an image", Files.readString(photo.toPath()));
        assertFalse(new File(photo.getPath() + ".bak").exists());
    }
}
