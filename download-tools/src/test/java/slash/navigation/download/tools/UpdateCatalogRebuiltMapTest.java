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
package slash.navigation.download.tools;

import com.sun.net.httpserver.HttpExchange;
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
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.lang.Math.min;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.download.tools.UpdateCatalogMapZipTest.mapsforgeMap;

/**
 * Runs {@link UpdateCatalog} twice against a local server that rebuilds a map zip in between: the
 * second run has to describe the new map, not the one whose header is left in the mirror directory.
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
public class UpdateCatalogRebuiltMapTest {
    private static final long OCTOBER = 1_790_000_000_000L, DECEMBER = 1_796_000_000_000L;

    @TempDir
    public File directory;
    private HttpServer server;
    private byte[] zip;
    private long lastModified;
    private String posted;

    @BeforeEach
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/maps/Hamburg.zip", this::serveZip);
        server.createContext("/v1/", exchange -> {
            posted = new String(exchange.getRequestBody().readAllBytes(), UTF_8);
            exchange.sendResponseHeaders(200, 2);
            exchange.getResponseBody().write("{}".getBytes(UTF_8));
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    public void tearDown() {
        server.stop(0);
    }

    private void serveZip(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Last-Modified", RFC2616.formatDate(lastModified));
        String range = exchange.getRequestHeaders().getFirst("Range");
        if (exchange.getRequestMethod().equals("HEAD")) {
            exchange.getResponseHeaders().add("Content-Length", Integer.toString(zip.length));
            exchange.sendResponseHeaders(200, -1);
        } else {
            String[] bounds = range.substring("bytes=".length()).split("-");
            int start = Integer.parseInt(bounds[0]), end = min(zip.length, Integer.parseInt(bounds[1]) + 1);
            exchange.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + (end - 1) + "/" + zip.length);
            exchange.sendResponseHeaders(206, end - start);
            exchange.getResponseBody().write(Arrays.copyOfRange(zip, start, end));
        }
        exchange.close();
    }

    private byte[] build(long time, byte[] map) throws IOException {
        lastModified = time;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            ZipEntry entry = new ZipEntry("Hamburg_oam.osm.map");
            entry.setTime(time);
            // stored: its header holds the size, so the map is described from the first range alone
            CRC32 crc = new CRC32();
            crc.update(map);
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(map.length);
            entry.setCrc(crc.getValue());
            out.putNextEntry(entry);
            out.write(map);
        }
        return bytes.toByteArray();
    }

    private void updateCatalog() throws Exception {
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        File snapshot = new File(directory, "snapshot"), dataSources = new File(snapshot, "datasources");
        assertTrue(dataSources.isDirectory() || dataSources.mkdirs());
        Files.writeString(new File(dataSources, "maps.xml").toPath(),
                "<catalog xmlns=\"http://api.routeconverter.com/v1/schemas/datasource-catalog\">" +
                        "<datasource id=\"maps\" name=\"Maps\" baseUrl=\"" + url + "maps/\" directory=\"maps\" action=\"Extract\">" +
                        "<map uri=\"Hamburg.zip\"/></datasource></catalog>");
        new UpdateCatalog() {
            protected File getSnapshotDirectory() {
                return snapshot;
            }
        }.run(new String[]{"--id", "maps", "--server", url, "--username", "user", "--password", "test",
                "--mirror", new File(directory, "mirror").getPath()});
    }

    @Test
    public void describesTheMapOfTheCurrentBuild() throws Exception {
        byte[] october = mapsforgeMap(10), december = mapsforgeMap(20);
        assertFalse(october.length == december.length);

        zip = build(OCTOBER, october);
        updateCatalog();
        assertTrue(posted.contains("contentLength=\"" + october.length + "\""), posted);

        zip = build(DECEMBER, december);
        updateCatalog();
        assertTrue(posted.contains("contentLength=\"" + december.length + "\""), posted);
        assertFalse(posted.contains("contentLength=\"" + october.length + "\""), posted);
    }
}
