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

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link TileDownloader} with a server on this computer.
 *
 * @author Christian Pesch
 */

public class TileDownloaderTest {
    private static final byte[] TILE = "tile".getBytes(UTF_8);

    private final TileDownloader downloader = new TileDownloader();

    @Test
    public void testConnectionStaysOpen() throws IOException {
        Set<InetSocketAddress> clients = ConcurrentHashMap.newKeySet();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            clients.add(exchange.getRemoteAddress());
            boolean found = exchange.getRequestURI().getPath().startsWith("/tiles/");
            exchange.sendResponseHeaders(found ? 200 : 404, TILE.length);
            exchange.getResponseBody().write(TILE);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            for (int i = 0; i < 5; i++)
                assertArrayEquals(TILE, downloader.fetch(url + "/tiles/" + i));
            assertTrue(assertThrows(IOException.class, () -> downloader.fetch(url + "/other")).getMessage().contains("Status 404"));
            assertArrayEquals(TILE, downloader.fetch(url + "/tiles/6"));

            assertEquals(1, clients.size());
        } finally {
            server.stop(0);
        }
    }

    private static ProxySelector createProxySelector(Supplier<List<Proxy>> proxies) {
        return new ProxySelector() {
            public List<Proxy> select(URI uri) {
                // Java itself asks for the proxy of a socket, too
                return uri.getScheme().equals("http") ? proxies.get() : List.of(Proxy.NO_PROXY);
            }

            public void connectFailed(URI uri, SocketAddress address, IOException e) {
            }
        };
    }

    @Test
    public void testProxy() throws IOException {
        List<String> requests = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().toString());
            exchange.sendResponseHeaders(200, TILE.length);
            exchange.getResponseBody().write(TILE);
            exchange.close();
        });
        server.start();
        ProxySelector defaultSelector = ProxySelector.getDefault();
        try {
            ProxySelector.setDefault(createProxySelector(() -> List.of(new Proxy(Proxy.Type.HTTP, server.getAddress()))));
            assertArrayEquals(TILE, downloader.fetch("http://tiles.invalid/1"));
            assertEquals(List.of("http://tiles.invalid/1"), requests);

            // without a proxy if the system fails to tell which one
            ProxySelector.setDefault(createProxySelector(() -> {
                throw new IllegalStateException("No proxy configuration");
            }));
            assertArrayEquals(TILE, downloader.fetch("http://127.0.0.1:" + server.getAddress().getPort() + "/2"));
            assertEquals(List.of("http://tiles.invalid/1", "/2"), requests);
        } finally {
            ProxySelector.setDefault(defaultSelector);
            server.stop(0);
        }
    }

    @Test
    public void testServerClosesTheConnection() throws IOException {
        AtomicInteger connections = new AtomicInteger();
        try (ServerSocket server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress())) {
            Thread thread = new Thread(() -> {
                while (!server.isClosed()) {
                    // answers one request and closes the connection without telling before
                    try (Socket socket = server.accept()) {
                        connections.incrementAndGet();
                        InputStream in = socket.getInputStream();
                        String request = "";
                        while (!request.endsWith("\r\n\r\n")) {
                            int value = in.read();
                            if (value == -1)
                                break;
                            request += (char) value;
                        }
                        socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\ntile".getBytes(UTF_8));
                    } catch (IOException e) {
                        // the test is over
                    }
                }
            });
            thread.setDaemon(true);
            thread.start();

            String url = "http://127.0.0.1:" + server.getLocalPort() + "/";
            for (int i = 0; i < 5; i++)
                assertArrayEquals(TILE, downloader.fetch(url + i));
            assertEquals(5, connections.get());
        }
    }
}
