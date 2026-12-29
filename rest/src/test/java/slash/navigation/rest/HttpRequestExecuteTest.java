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
package slash.navigation.rest;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.charset.Charset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests {@link HttpRequest} against a local server: no retries, the charset of
 * the response body and the handling of a failing proxy selector.
 */
public class HttpRequestExecuteTest {
    private static final String UMLAUTS = "Grüße aus Köln";

    private final AtomicInteger requestCount = new AtomicInteger();
    private HttpServer server;

    @BeforeEach
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
    }

    @AfterEach
    public void tearDown() {
        server.stop(0);
    }

    private String respondWith(int statusCode, String contentType, byte[] body) {
        server.createContext("/", exchange -> {
            requestCount.incrementAndGet();
            if (contentType != null)
                exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(statusCode, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        return url(server.getAddress().getPort());
    }

    private static String url(int port) {
        return "http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":" + port + "/";
    }

    private void assertNotRetried(int statusCode) throws IOException {
        Get get = new Get(respondWith(statusCode, "text/plain", "busy".getBytes(UTF_8)));
        assertEquals("busy", get.executeAsString());
        assertEquals(statusCode, get.getStatusCode());
        assertEquals(1, requestCount.get());
    }

    private void assertDecodedAs(Charset charset, String contentType) throws IOException {
        Get get = new Get(respondWith(200, contentType, UMLAUTS.getBytes(charset)));
        assertEquals(UMLAUTS, get.executeAsString());
    }

    @Test
    public void doesNotRetryServiceUnavailable() throws IOException {
        assertNotRetried(503);
    }

    @Test
    public void doesNotRetryTooManyRequests() throws IOException {
        assertNotRetried(429);
    }

    @Test
    public void doesNotRetryDroppedConnection() throws Exception {
        try (ServerSocket serverSocket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            Thread acceptor = new Thread(() -> {
                try {
                    while (true) {
                        try (Socket socket = serverSocket.accept()) {
                            // read the request, then close without a response
                            socket.getInputStream().read(new byte[8192]);
                            requestCount.incrementAndGet();
                        }
                    }
                } catch (IOException e) {
                    // the test closed the server socket
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();

            assertThrows(IOException.class, () -> new Get(url(serverSocket.getLocalPort())).executeAsString());
        }
        assertEquals(1, requestCount.get());
    }

    @Test
    public void decodesWithCharsetOfContentType() throws IOException {
        assertDecodedAs(ISO_8859_1, "application/json; charset=ISO-8859-1");
    }

    @Test
    public void decodesJsonWithoutCharsetAsUtf8() throws IOException {
        assertDecodedAs(UTF_8, "application/json");
    }

    @Test
    public void decodesHtmlWithoutCharsetAsUtf8() throws IOException {
        assertDecodedAs(UTF_8, "text/html");
    }

    @Test
    public void decodesFormWithoutCharsetAsLatin1() throws IOException {
        assertDecodedAs(ISO_8859_1, "application/x-www-form-urlencoded");
    }

    @Test
    public void decodesUnknownContentTypeWithoutCharsetAsUtf8() throws IOException {
        assertDecodedAs(UTF_8, "application/x-unknown");
    }

    @Test
    public void decodesMissingContentTypeAsUtf8() throws IOException {
        assertDecodedAs(UTF_8, null);
    }

    @Test
    public void connectsDirectlyIfProxySelectorFails() throws IOException {
        ProxySelector before = ProxySelector.getDefault();
        ProxySelector.setDefault(new ProxySelector() {
            public List<Proxy> select(URI uri) {
                // the JDK asks for socket: URIs, too
                if ("http".equals(uri.getScheme()))
                    throw new IllegalStateException("broken proxy configuration");
                return List.of(Proxy.NO_PROXY);
            }

            public void connectFailed(URI uri, SocketAddress address, IOException e) {
            }
        });
        try {
            assertDecodedAs(UTF_8, "application/json");
        } finally {
            ProxySelector.setDefault(before);
        }
    }
}
