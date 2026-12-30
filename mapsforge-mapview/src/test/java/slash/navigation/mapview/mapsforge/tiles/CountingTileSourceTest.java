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

package slash.navigation.mapview.mapsforge.tiles;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapsforge.core.model.Tile;
import org.mapsforge.map.layer.download.tilesource.TileSource;
import slash.navigation.maps.mapsforge.models.TileServerMapSource;
import slash.navigation.maps.tileserver.TileServer;
import slash.navigation.maps.tileserver.helpers.TileUsage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mapsforge.map.awt.graphics.AwtGraphicFactory.INSTANCE;

/**
 * Requests tiles like mapsforge's TileDownloader does: URL of the tile, stream of the connection, decoding.
 */
public class CountingTileSourceTest {
    private final TileUsage.Counter counter = new TileUsage.Counter();
    private HttpServer server;
    private byte[] png;
    private TileSource tileSource;

    @BeforeEach
    public void setUp() throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB), "png", outputStream);
        png = outputStream.toByteArray();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/1/0/0.png", exchange -> {
            exchange.sendResponseHeaders(200, png.length);
            exchange.getResponseBody().write(png);
            exchange.close();
        });
        server.createContext("/1/1/0.png", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.createContext("/1/0/1.png", exchange -> {
            byte[] text = "no image".getBytes(UTF_8);
            exchange.sendResponseHeaders(200, text.length);
            exchange.getResponseBody().write(text);
            exchange.close();
        });
        server.start();

        TileServer tileServer = new TileServer("test", "Test", "http://#{host}/#{zoom}/#{tilex}/#{tiley}.png", null,
                List.of("127.0.0.1:" + server.getAddress().getPort()), true, 0, 18, "test", "Copyright");
        tileSource = new CountingTileSource(new TileServerMapSource(tileServer), counter);
    }

    @AfterEach
    public void tearDown() {
        server.stop(0);
    }

    private void download(int tileX, int tileY) throws IOException {
        Tile tile = new Tile(tileX, tileY, (byte) 1, 256);
        try (InputStream inputStream = tileSource.getTileUrl(tile).openConnection().getInputStream()) {
            new BufferingTileGraphicFactory(INSTANCE, counter).createTileBitmap(inputStream, 256, false);
        }
    }

    private void assertCounted(long requested, long downloaded, long bytes) {
        assertEquals(requested, counter.getRequested());
        assertEquals(downloaded, counter.getDownloaded());
        assertEquals(bytes, counter.getBytes());
    }

    @Test
    public void countsDownloadedTile() throws IOException {
        download(0, 0);
        assertCounted(1, 1, png.length);
    }

    @Test
    public void countsMissingTileAsRequestedOnly() {
        assertThrows(IOException.class, () -> download(1, 0));
        assertCounted(1, 0, 0);
    }

    @Test
    public void countsTileThatIsNoImageAsRequestedOnly() {
        assertThrows(Exception.class, () -> download(0, 1));
        assertCounted(1, 0, 0);
    }
}
