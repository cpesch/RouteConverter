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
import slash.navigation.maps.vectortiles.VectorMapStyle;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.vectortiles.java2d.TileBuilder.polygon;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POLYGON;

/**
 * Tests for {@link JavaTileRenderer} with a server that exists in memory only.
 *
 * @author Christian Pesch
 */

public class JavaTileRendererTest {
    private static final int BLUE = 0x0000ff, RED = 0xff0000, GREEN = 0x00ff00, WHITE = 0xffffff;
    private static final String TILES = "https://example.org/tiles/";
    private static final String LAYERS =
            "{\"id\":\"background\",\"type\":\"background\",\"paint\":{\"background-color\":\"#0000ff\"}}," +
                    "{\"id\":\"relief\",\"type\":\"raster\",\"source\":\"relief\",\"maxzoom\":9,\"paint\":{\"raster-opacity\":1}}," +
                    "{\"id\":\"land\",\"type\":\"fill\",\"source\":\"map\",\"source-layer\":\"land\",\"paint\":{\"fill-color\":\"#ff0000\"}}," +
                    "{\"id\":\"wood\",\"type\":\"fill\",\"source\":\"map\",\"source-layer\":\"wood\",\"minzoom\":14,\"paint\":{\"fill-pattern\":\"green\"}}";

    @TempDir
    File directory;

    private final Map<String, byte[]> server = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile CountDownLatch requested, release;

    private JavaTileRenderer createRenderer(double displayScale) throws IOException {
        return createRenderer(displayScale, StyleTest.SOURCES);
    }

    private JavaTileRenderer createRenderer(double displayScale, String sources) throws IOException {
        String json = "{\"version\":8,\"sprite\":\"https://example.org/sprites/map\"," + sources + ",\"layers\":[" + LAYERS + "]}";
        TileStore store = new TileStore(directory, 1024 * 1024, url -> {
            requests.add(url);
            if (requested != null) {
                requested.countDown();
                try {
                    assertTrue(release.await(10, SECONDS));
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
            }
            byte[] bytes = server.get(url);
            if (bytes == null)
                throw new IOException("Status 404 for " + url);
            return bytes;
        });
        return new JavaTileRenderer(new VectorMapStyle("test", "Test", 2, 19, "", json), displayScale, store);
    }

    /**
     * A tile with 512 coordinates and land in its upper left quarter, apart from a margin of 16.
     */
    private static byte[] tile() {
        return new TileBuilder().layer("land", 512)
                .feature(POLYGON, Map.of(), polygon(16, 16, 256, 16, 256, 256, 16, 256))
                .layer("wood", 512)
                .feature(POLYGON, Map.of(), polygon(300, 300, 500, 300, 500, 500, 300, 500)).build();
    }

    private static byte[] png(int rgb, int size) throws IOException {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++)
                image.setRGB(x, y, 0xff000000 | rgb);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static void assertPixel(int expected, BufferedImage image, int x, int y) {
        assertEquals(Integer.toHexString(expected), Integer.toHexString(image.getRGB(x, y) & 0xffffff), "pixel " + x + "/" + y);
    }

    @Test
    public void testFourMapTilesFromOneVectorTile() throws IOException {
        server.put(TILES + "11/1081/670", tile());
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            BufferedImage upperLeft = renderer.renderTile(12, 2162, 1340, 256);
            BufferedImage upperRight = renderer.renderTile(12, 2163, 1340, 256);
            BufferedImage lowerLeft = renderer.renderTile(12, 2162, 1341, 256);
            BufferedImage lowerRight = renderer.renderTile(12, 2163, 1341, 256);

            assertEquals(List.of(TILES + "11/1081/670"), requests);
            for (BufferedImage image : List.of(upperLeft, upperRight, lowerLeft, lowerRight)) {
                assertEquals(256, image.getWidth());
                assertEquals(256, image.getHeight());
            }
            // the land ends in the middle of the vector tile, which is where the upper left map tile ends
            assertPixel(BLUE, upperLeft, 8, 8);
            assertPixel(RED, upperLeft, 20, 20);
            assertPixel(RED, upperLeft, 250, 250);
            assertPixel(BLUE, upperRight, 5, 100);
            assertPixel(BLUE, lowerLeft, 100, 5);
            assertPixel(BLUE, lowerRight, 100, 100);
        }
    }

    @Test
    public void testTileSizeAndDisplayScale() throws IOException {
        server.put(TILES + "11/1081/670", tile());
        try (JavaTileRenderer renderer = createRenderer(2.0)) {
            BufferedImage image = renderer.renderTile(12, 2162, 1340, 699);

            assertEquals(699, image.getWidth());
            assertEquals(699, image.getHeight());
            assertPixel(BLUE, image, 15, 15);
            assertPixel(RED, image, 50, 50);
            assertPixel(RED, image, 690, 690);
            assertPixel(BLUE, renderer.renderTile(12, 2163, 1341, 699), 350, 350);
            assertEquals(1, requests.size());
        }
    }

    @Test
    public void testATileThatIsAskedForAgainIsDrawnAgain() throws IOException {
        server.put(TILES + "11/1081/670", tile());
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            BufferedImage first = renderer.renderTile(12, 2162, 1340, 256);
            BufferedImage second = renderer.renderTile(12, 2162, 1340, 256);

            assertNotSame(first, second);
            assertPixel(RED, second, 20, 20);
            // from disk, not from the server
            assertEquals(1, requests.size());
            assertPixel(BLUE, renderer.renderTile(12, 2163, 1340, 256), 100, 100);
        }
    }

    @Test
    public void testThreadsShareTheVectorTile() throws Exception {
        server.put(TILES + "11/1081/670", tile());
        requested = new CountDownLatch(1);
        release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            List<Future<BufferedImage>> images = new ArrayList<>();
            Callable<BufferedImage> upperLeft = () -> renderer.renderTile(12, 2162, 1340, 256);
            images.add(executor.submit(upperLeft));
            assertTrue(requested.await(10, SECONDS));
            images.add(executor.submit(() -> renderer.renderTile(12, 2163, 1340, 256)));
            images.add(executor.submit(() -> renderer.renderTile(12, 2162, 1341, 256)));
            images.add(executor.submit(() -> renderer.renderTile(12, 2163, 1341, 256)));
            Thread.sleep(200);
            release.countDown();

            assertPixel(RED, images.get(0).get(10, SECONDS), 100, 100);
            for (int i = 1; i < 4; i++)
                assertPixel(BLUE, images.get(i).get(10, SECONDS), 100, 100);
            assertEquals(1, requests.size());
        } finally {
            executor.shutdownNow();
        }
    }

    private void awaitRequests(int count) throws InterruptedException {
        for (int i = 0; i < 1000 && requests.size() < count; i++)
            Thread.sleep(10);
        // there must not be more either
        Thread.sleep(100);
        assertEquals(count, requests.size(), requests.toString());
    }

    @Test
    public void testPreload() throws Exception {
        for (int x = 1081; x <= 1082; x++)
            server.put(TILES + "11/" + x + "/670", tile());
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            renderer.preload(12, 2162, 1340, 2165, 1341, 256);
            awaitRequests(2);
            assertEquals(Set.of(TILES + "11/1081/670", TILES + "11/1082/670"), Set.copyOf(requests));

            assertPixel(RED, renderer.renderTile(12, 2162, 1340, 256), 100, 100);
            assertPixel(RED, renderer.renderTile(12, 2164, 1340, 256), 100, 100);
            renderer.preload(12, 2162, 1340, 2165, 1341, 256);
            awaitRequests(2);
        }
    }

    @Test
    public void testPreloadOfTheRelief() throws Exception {
        server.put(TILES + "5/16/10", new TileBuilder().build());
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            renderer.preload(6, 32, 20, 33, 21, 256);
            // the vector tile and four tiles of the relief, which the server does not have
            awaitRequests(5);
            // what has failed is not loaded ahead again
            renderer.preload(6, 32, 20, 33, 21, 256);
            awaitRequests(5);
        }
    }

    @Test
    public void testPreloadOfAnotherViewReplacesTheEarlierOne() throws Exception {
        requested = new CountDownLatch(6);
        release = new CountDownLatch(1);
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            // 100 vector tiles, of which as many are loaded at the same time as there are connections
            renderer.preload(12, 2000, 1000, 2019, 1019, 256);
            assertTrue(requested.await(10, SECONDS));
            renderer.preload(12, 2162, 1340, 2163, 1341, 256);
            release.countDown();
            awaitRequests(7);
            assertEquals(TILES + "11/1081/670", requests.get(6));
        }
    }

    @Test
    public void testPreloadAfterClose() throws Exception {
        JavaTileRenderer renderer = createRenderer(1.0);
        renderer.close();
        renderer.preload(12, 2162, 1340, 2163, 1341, 256);
        awaitRequests(0);
    }

    @Test
    public void testRelief() throws IOException {
        // style zoom 5: the vector tile of zoom 5, raster tiles of 256 pixels from zoom 6
        server.put(TILES + "5/16/10", new TileBuilder().build());
        server.put("https://example.org/relief/6/32/20", png(GREEN, 4));
        server.put("https://example.org/relief/6/33/20", png(WHITE, 4));
        server.put("https://example.org/relief/6/33/21", "no image".getBytes(UTF_8));
        // 6/32/21 is missing
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            assertPixel(GREEN, renderer.renderTile(6, 32, 20, 256), 100, 100);
            assertPixel(WHITE, renderer.renderTile(6, 33, 20, 256), 100, 100);
            assertPixel(BLUE, renderer.renderTile(6, 32, 21, 256), 100, 100);
            assertPixel(BLUE, renderer.renderTile(6, 33, 21, 256), 100, 100);
        }
        assertEquals(5, requests.size());
    }

    @Test
    public void testPatternFromTheSprite() throws IOException {
        server.put(TILES + "15/17296/10727", tile());
        server.put("https://example.org/sprites/map.json", "{\"green\":{\"x\":0,\"y\":0,\"width\":4,\"height\":4,\"pixelRatio\":1}}".getBytes(UTF_8));
        server.put("https://example.org/sprites/map.png", png(GREEN, 4));
        server.put("https://example.org/sprites/map@2x.json", "{\"green\":{\"x\":0,\"y\":0,\"width\":8,\"height\":8,\"pixelRatio\":2}}".getBytes(UTF_8));
        server.put("https://example.org/sprites/map@2x.png", png(WHITE, 8));

        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            assertPixel(GREEN, renderer.renderTile(16, 34593, 21455, 256), 100, 100);
            assertTrue(requests.contains("https://example.org/sprites/map.png"));
        }
        // a display with a high resolution gets the images made for it
        try (JavaTileRenderer renderer = createRenderer(2.0)) {
            assertPixel(WHITE, renderer.renderTile(16, 34593, 21455, 512), 200, 200);
            assertTrue(requests.contains("https://example.org/sprites/map@2x.json"));
        }
    }

    @Test
    public void testMapWithoutTheSprite() throws IOException {
        server.put(TILES + "15/17296/10727", tile());
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            assertPixel(BLUE, renderer.renderTile(16, 34593, 21455, 256), 100, 100);
            assertPixel(RED, renderer.renderTile(16, 34592, 21454, 256), 100, 100);
        }
    }

    @Test
    public void testFailures() throws IOException {
        server.put(TILES + "11/1081/671", "<html>No tile</html>".getBytes(UTF_8));
        JavaTileRenderer renderer = createRenderer(1.0);

        assertTrue(assertThrows(IOException.class, () -> renderer.renderTile(12, 2162, 1340, 256)).getMessage().contains("404"));
        assertThrows(IOException.class, () -> renderer.renderTile(12, 2162, 1342, 256));
        assertThrows(IOException.class, () -> renderer.renderTile(-1, 0, 0, 256));
        assertThrows(IOException.class, () -> renderer.renderTile(25, 0, 0, 256));
        assertThrows(IOException.class, () -> renderer.renderTile(12, 4096, 0, 256));
        assertThrows(IOException.class, () -> renderer.renderTile(12, 0, -1, 256));
        assertThrows(IOException.class, () -> renderer.renderTile(12, 0, 0, 0));

        // works once the server has the tile
        server.put(TILES + "11/1081/670", tile());
        assertPixel(RED, renderer.renderTile(12, 2162, 1340, 256), 100, 100);

        renderer.close();
        renderer.close();
        assertTrue(assertThrows(IOException.class, () -> renderer.renderTile(12, 2163, 1340, 256)).getMessage().contains("closed"));
    }

    @Test
    public void testSourceThatIsDescribedElsewhere() throws IOException {
        String description = "https://example.org/planet";
        String sources = "\"sources\":{\"map\":{\"type\":\"vector\",\"url\":\"" + description + "\"}," +
                "\"relief\":{\"type\":\"raster\",\"tiles\":[\"https://example.org/relief/{z}/{x}/{y}.png\"],\"maxzoom\":6}}";
        // no download before the first tile is asked for
        JavaTileRenderer renderer = createRenderer(1.0, sources);
        assertEquals(List.of(), requests);

        // the description cannot be loaded: the next tile does not try again right away
        assertTrue(assertThrows(IOException.class, () -> renderer.renderTile(12, 2162, 1340, 256)).getMessage().contains("404"));
        assertThrows(IOException.class, () -> renderer.renderTile(12, 2162, 1340, 256));
        assertEquals(List.of(description), requests);
        renderer.close();

        // tiles that end at zoom 10 and move from week to week: the map tile is the first of four in a row
        server.put(description, ("{\"tilejson\":\"3.0.0\",\"tiles\":[\"https://example.org/week1/{z}/{x}/{y}.pbf\"]," +
                "\"minzoom\":0,\"maxzoom\":10}").getBytes(UTF_8));
        server.put("https://example.org/week1/10/540/335.pbf", tile());
        try (JavaTileRenderer first = createRenderer(1.0, sources)) {
            assertPixel(RED, first.renderTile(12, 2160, 1340, 256), 100, 100);
        }

        server.put(description, ("{\"tilejson\":\"3.0.0\",\"tiles\":[\"https://example.org/week2/{z}/{x}/{y}.pbf\"]," +
                "\"minzoom\":0,\"maxzoom\":10}").getBytes(UTF_8));
        server.put("https://example.org/week2/10/540/335.pbf", new TileBuilder().layer("land", 512).build());
        try (JavaTileRenderer second = createRenderer(1.0, sources)) {
            assertPixel(BLUE, second.renderTile(12, 2160, 1340, 256), 100, 100);
        }

        // without the server the description of last time and its tiles are used
        server.remove(description);
        try (JavaTileRenderer offline = createRenderer(1.0, sources)) {
            assertPixel(BLUE, offline.renderTile(12, 2160, 1340, 256), 100, 100);
        }
    }

    @Test
    public void testStyleWithoutVectorLayers() {
        String json = "{\"version\":8,\"sources\":{},\"layers\":[{\"id\":\"background\",\"type\":\"background\"}]}";

        assertThrows(IOException.class, () -> new JavaTileRenderer(new VectorMapStyle("test", "Test", 2, 19, "", json), 1.0,
                new TileStore(directory, 1024, url -> new byte[0])));
        assertThrows(IOException.class, () -> new JavaTileRenderer(new VectorMapStyle("test", "Test", 2, 19, "", "no json"), 1.0,
                new TileStore(directory, 1024, url -> new byte[0])));
    }

    private static final String SPRITE = "https://example.org/sprites/map";
    private static final String RELIEF = "https://example.org/relief/";

    /**
     * A server that does not answer, apart from what it has.
     */
    private TileStore silentServer() {
        return new TileStore(directory, 1024 * 1024, url -> {
            requests.add(url);
            byte[] bytes = server.get(url);
            if (bytes == null)
                throw new SocketTimeoutException("Read timed out");
            return bytes;
        });
    }

    private static VectorMapStyle style(String sources) {
        return new VectorMapStyle("test", "Test", 2, 19, "", "{\"version\":8,\"sprite\":\"" + SPRITE + "\"," + sources +
                ",\"layers\":[" + LAYERS + "]}");
    }

    private long countRequests(String prefix) {
        return requests.stream().filter(url -> url.startsWith(prefix)).count();
    }

    @Test
    public void testSilentServerIsNotAskedForTheDescriptionWithEveryTile() throws IOException {
        String sources = "\"sources\":{\"map\":{\"type\":\"vector\",\"url\":\"https://example.org/map.json\"}}";
        try (JavaTileRenderer renderer = new JavaTileRenderer(style(sources), 1.0, silentServer())) {
            for (int i = 0; i < 3; i++) {
                int tileX = 2 * i;
                assertThrows(IOException.class, () -> renderer.renderTile(12, tileX, 0, 256));
            }

            assertEquals(1, requests.size());
        }
    }

    @Test
    public void testSilentServerIsNotAskedForTheSpriteWithEveryTile() throws IOException {
        server.put(TILES + "14/0/0", tile());
        server.put(TILES + "14/1/0", tile());
        try (JavaTileRenderer renderer = new JavaTileRenderer(style(StyleTest.SOURCES), 1.0, silentServer())) {
            renderer.renderTile(15, 0, 0, 256);
            renderer.renderTile(15, 2, 0, 256);

            assertEquals(1, countRequests(SPRITE));
        }
    }

    @Test
    public void testMapWithoutTheReliefOfASilentServer() throws IOException {
        server.put(TILES + "7/0/0", tile());
        try (JavaTileRenderer renderer = new JavaTileRenderer(style(StyleTest.SOURCES), 1.0, silentServer())) {
            BufferedImage image = renderer.renderTile(8, 0, 0, 256);

            assertPixel(RED, image, 20, 20);
            assertPixel(BLUE, image, 5, 5);
            assertTrue(countRequests(RELIEF) > 0);
        }
    }

    @Test
    public void testDamagedTileIsDownloadedAgain() throws IOException {
        server.put(TILES + "11/1081/670", "<html>Maintenance</html>".getBytes(UTF_8));
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            assertThrows(IOException.class, () -> renderer.renderTile(12, 2162, 1340, 256));

            server.put(TILES + "11/1081/670", tile());
            assertPixel(RED, renderer.renderTile(12, 2162, 1340, 256), 20, 20);
        }
    }

    @Test
    public void testDamagedReliefIsDownloadedAgain() throws IOException {
        server.put(TILES + "7/0/0", tile());
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            renderer.renderTile(8, 0, 0, 256);
            String url = requests.stream().filter(request -> request.startsWith(RELIEF)).findFirst().orElseThrow();
            server.put(url, "<html>Maintenance</html>".getBytes(UTF_8));
            assertPixel(BLUE, renderer.renderTile(8, 0, 0, 256), 5, 5);

            server.put(url, png(GREEN, 256));
            assertPixel(GREEN, renderer.renderTile(8, 0, 0, 256), 5, 5);
        }
    }

    @Test
    public void testDamagedSpriteIsDownloadedAgain() throws IOException {
        server.put(TILES + "14/0/0", tile());
        server.put(SPRITE + ".json", "<html>Maintenance</html>".getBytes(UTF_8));
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            renderer.renderTile(15, 0, 0, 256);
        }

        server.put(SPRITE + ".json", "{\"green\":{\"x\":0,\"y\":0,\"width\":8,\"height\":8}}".getBytes(UTF_8));
        server.put(SPRITE + ".png", png(GREEN, 8));
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            assertPixel(GREEN, renderer.renderTile(15, 1, 1, 256), 100, 100);
        }
    }

    /**
     * The layer interrupts its threads when it is removed, and starts others when it is added again.
     */
    @Test
    public void testInterruptedThreadDoesNotTakeTheOthersWithIt() throws Exception {
        server.put(TILES + "11/1081/670", tile());
        requested = new CountDownLatch(1);
        release = new CountDownLatch(1);
        try (JavaTileRenderer renderer = createRenderer(1.0)) {
            // somebody else downloads the tile, the first thread waits for it and the second one for the first
            renderer.preload(12, 2162, 1340, 2163, 1341, 256);
            assertTrue(requested.await(10, SECONDS));
            Thread first = new Thread(() -> assertThrows(IOException.class, () -> renderer.renderTile(12, 2162, 1340, 256)));
            first.start();
            TileStoreTest.awaitWaiting(first);
            FutureTask<BufferedImage> result = new FutureTask<>(() -> renderer.renderTile(12, 2163, 1341, 256));
            Thread second = new Thread(result);
            second.start();
            TileStoreTest.awaitWaiting(second);

            first.interrupt();
            first.join(10000);
            release.countDown();

            assertPixel(BLUE, result.get(10, SECONDS), 100, 100);
        }
    }
}
