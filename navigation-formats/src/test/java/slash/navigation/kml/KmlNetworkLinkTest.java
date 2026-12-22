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
package slash.navigation.kml;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.base.AllNavigationFormatRegistry;
import slash.navigation.base.BaseRoute;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.ParserResult;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static java.util.stream.Collectors.toList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A network link that cannot or must not be followed costs neither the tracks of the KML file itself
 * nor its format.
 *
 * @author Christian Pesch
 */
public class KmlNetworkLinkTest {
    private static final String KML20 = "http://earth.google.com/kml/2.0";
    private static final String KML21 = "http://earth.google.com/kml/2.1";
    private static final String KML22_BETA = "http://earth.google.com/kml/2.2";
    private static final String KML22 = "http://www.opengis.net/kml/2.2";
    private static final String GPX = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n" +
            "<wpt lat=\"53.5\" lon=\"10.0\"/><wpt lat=\"53.6\" lon=\"10.1\"/><wpt lat=\"53.7\" lon=\"10.2\"/>\n" +
            "<wpt lat=\"53.8\" lon=\"10.3\"/></gpx>\n";

    @TempDir
    Path temporary;

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private final CountDownLatch release = new CountDownLatch(1);
    private final NavigationFormatParser parser = new NavigationFormatParser(new AllNavigationFormatRegistry(), 500, 500, 100_000);

    @BeforeEach
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/missing", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.createContext("/route.gpx", exchange -> {
            requests.incrementAndGet();
            byte[] bytes = GPX.getBytes(UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.createContext("/silent", exchange -> {
            requests.incrementAndGet();
            try {
                release.await();
            } catch (InterruptedException ignored) {
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    public void stopServer() {
        release.countDown();
        server.stop(0);
    }

    private String url(String path) {
        return "http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":" + server.getAddress().getPort() + path;
    }

    private static String track(String name, int positions) {
        StringBuilder coordinates = new StringBuilder();
        for (int i = 0; i < positions; i++)
            coordinates.append("11.").append(i + 1).append(",51.").append(i + 1).append(",0 ");
        return "<Placemark><name>" + name + "</name><LineString><coordinates>" + coordinates + "</coordinates></LineString></Placemark>\n";
    }

    private static String link(String namespace, String href) {
        String element = namespace.equals(KML20) || namespace.equals(KML21) ? "Url" : "Link";
        return "<NetworkLink><name>Remote</name><" + element + "><href>" + href + "</href></" + element + "></NetworkLink>\n";
    }

    private static String document(String namespace, String content) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"" + namespace + "\"><Document><name>D</name>\n" +
                content + "</Document></kml>\n";
    }

    // the folder is read after the links
    private static String documentWithLinks(String namespace, String... hrefs) {
        StringBuilder content = new StringBuilder(track("One", 2));
        for (String href : hrefs)
            content.append(link(namespace, href));
        return document(namespace, content + "<Folder><name>F</name>" + track("Two", 3) + "</Folder>");
    }

    private File write(String name, String content) throws IOException {
        Path file = temporary.resolve(name);
        Files.writeString(file, content, UTF_8);
        return file.toFile();
    }

    private static List<Integer> positionCounts(ParserResult result) {
        return result.getAllRoutes().stream().map(BaseRoute::getPositionCount).sorted().collect(toList());
    }

    private void assertReadsTheFileItself(Class<?> format, String namespace, String... hrefs) throws IOException {
        ParserResult result = parser.read(write("links.kml", documentWithLinks(namespace, hrefs)));
        assertTrue(result.isSuccessful());
        assertEquals(format, result.getFormat().getClass());
        assertEquals(asList(2, 3), positionCounts(result));
    }

    @Test
    public void anUnreachableLinkKeepsTheFormatAndTheTracks() throws IOException {
        String href = url("/missing");
        assertReadsTheFileItself(Kml20Format.class, KML20, href);
        assertReadsTheFileItself(Kml21Format.class, KML21, href);
        assertReadsTheFileItself(Kml22BetaFormat.class, KML22_BETA, href);
        assertReadsTheFileItself(Kml22Format.class, KML22, href);
        assertTrue(requests.get() >= 4, "requests " + requests.get());
    }

    @Test
    public void linksToFilesAndNetworkSharesAreNotFollowed() throws IOException {
        File local = write("local.kml", document(KML22, track("Local", 5)));
        String[] hrefs = {local.toURI().toString(), local.getAbsolutePath(), "local.kml", "file://server/share/local.kml",
                "\\\\server\\share\\local.kml", "//server/share/local.kml", "ftp://127.0.0.1:1/local.kml",
                "jar:" + local.toURI() + "!/local.kml", "http://127.0.0.1:1/a|b.kml", ""};
        assertReadsTheFileItself(Kml20Format.class, KML20, hrefs);
        assertReadsTheFileItself(Kml21Format.class, KML21, hrefs);
        assertReadsTheFileItself(Kml22BetaFormat.class, KML22_BETA, hrefs);
        assertReadsTheFileItself(Kml22Format.class, KML22, hrefs);
    }

    @Test
    public void theLinksAfterAnUnreachableOneAreFollowed() throws IOException {
        ParserResult result = parser.read(write("links.kml",
                documentWithLinks(KML22, url("/missing"), " " + url("/route.gpx") + "\n")));
        assertEquals(Kml22Format.class, result.getFormat().getClass());
        assertEquals(asList(2, 3, 4), positionCounts(result));
        assertEquals(2, requests.get());
    }

    @Test
    public void aServerThatDoesNotAnswerIsAskedOnce() throws IOException {
        assertReadsTheFileItself(Kml22Format.class, KML22, url("/silent"), url("/silent?2"), url("/silent?3"));
        assertEquals(1, requests.get());
    }

    @Test
    public void aFileWithOnlyUnreachableLinksIsNotAnEmptyPositionList() throws IOException {
        for (String namespace : List.of(KML20, KML21, KML22_BETA, KML22)) {
            // the .kml formats only: some formats read any text as an empty position list
            File file = write("links.kml", document(namespace, link(namespace, url("/missing"))));
            assertFalse(parser.read(file).isSuccessful(), namespace);
        }
    }

    @Test
    public void aKmlFileWithLinksAfterAnotherFormatInAZipArchiveIsReadCompletely() throws IOException {
        File file = temporary.resolve("links.zip").toFile();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            zip.putNextEntry(new ZipEntry("a.gpx"));
            zip.write(GPX.getBytes(UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("b.kml"));
            zip.write(document(KML22, track("One", 2) + link(KML22, url("/route.gpx"))).getBytes(UTF_8));
            zip.closeEntry();
        }
        assertEquals(asList(2, 4, 4), positionCounts(parser.read(file)));
        assertEquals(1, requests.get());
    }
}
