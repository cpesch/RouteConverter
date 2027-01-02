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
package org.mapsforge.map.layer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mapsforge.core.graphics.Bitmap;
import org.mapsforge.core.graphics.Canvas;
import org.mapsforge.core.graphics.GraphicFactory;
import org.mapsforge.core.graphics.TileBitmap;
import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.core.model.Dimension;
import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.MapPosition;
import org.mapsforge.core.model.Point;
import org.mapsforge.core.model.Rotation;
import org.mapsforge.core.model.Tile;
import org.mapsforge.map.awt.graphics.AwtGraphicFactory;
import org.mapsforge.map.layer.cache.FileSystemTileCache;
import org.mapsforge.map.layer.cache.InMemoryTileCache;
import org.mapsforge.map.layer.cache.TileCache;
import org.mapsforge.map.layer.queue.Job;
import org.mapsforge.map.model.DisplayModel;
import org.mapsforge.map.model.MapViewPosition;
import org.mapsforge.map.util.LayerUtil;
import org.mapsforge.map.util.MapPositionUtil;
import slash.navigation.maps.vectortiles.VectorMapStyle;
import slash.navigation.maps.vectortiles.VectorTileRenderer;
import slash.navigation.mapview.mapsforge.tiles.VectorTileLayer;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

public class VectorTileLayerTest {
    private static final int WIDTH = 1024;
    private static final int HEIGHT = 768;
    private static final GraphicFactory GRAPHIC_FACTORY = AwtGraphicFactory.INSTANCE;
    private static final VectorMapStyle STYLE = new VectorMapStyle("test", "Test", 2, 19, "cc", "{}");

    @TempDir
    public File temporaryFolder;

    private final FakeRenderer renderer = new FakeRenderer();
    private final AtomicInteger creations = new AtomicInteger();
    private final List<Exception> reported = new CopyOnWriteArrayList<>();

    private MapViewPosition mapViewPosition;
    private TileCache cache;
    private Layers layers;
    private VectorTileLayer layer;
    private Canvas canvas;
    private BoundingBox boundingBox;
    private byte zoomLevel;
    private Point topLeftPoint;
    private List<TilePosition> tilePositions;

    /** paints the coordinates of a tile into its pixels */
    private static class FakeRenderer implements VectorTileRenderer {
        final Map<String, Integer> attempts = new ConcurrentHashMap<>();
        final AtomicInteger closes = new AtomicInteger();
        final List<String> preloads = new CopyOnWriteArrayList<>();
        volatile boolean failFirstAttempt;
        volatile boolean errorAtFirstAttempt;
        volatile long closeDelayMillis;

        public BufferedImage renderTile(int zoom, int tileX, int tileY, int tileSize) throws IOException {
            int attempt = attempts.merge(zoom + "/" + tileX + "/" + tileY, 1, Integer::sum);
            if (failFirstAttempt && attempt == 1)
                throw new IOException("Cannot load tile");
            if (errorAtFirstAttempt && attempt == 1)
                throw new OutOfMemoryError("Java heap space");

            BufferedImage image = new BufferedImage(tileSize, tileSize, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            graphics.setColor(color(zoom, tileX, tileY));
            graphics.fillRect(0, 0, tileSize, tileSize);
            graphics.dispose();
            return image;
        }

        public void preload(int zoom, int firstX, int firstY, int lastX, int lastY, int tileSize) {
            preloads.add(zoom + ": " + firstX + "/" + firstY + " to " + lastX + "/" + lastY + ", " + tileSize);
        }

        static Color color(int zoom, int tileX, int tileY) {
            return new Color(zoom, tileX % 256, tileY % 256);
        }

        public void close() {
            try {
                Thread.sleep(closeDelayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            closes.incrementAndGet();
        }
    }

    @BeforeEach
    public void setUp() {
        DisplayModel displayModel = new DisplayModel();
        mapViewPosition = new MapViewPosition(displayModel);
        mapViewPosition.setMapPosition(new MapPosition(new LatLong(54.0, 10.0), (byte) 7), false);
        layers = new Layers(() -> {
        }, displayModel);

        Dimension dimension = new Dimension(WIDTH, HEIGHT);
        MapPosition mapPosition = mapViewPosition.getMapPosition();
        boundingBox = MapPositionUtil.getBoundingBox(mapPosition, Rotation.NULL_ROTATION,
                displayModel.getTileSize(), dimension, 0.5f, 0.5f);
        zoomLevel = mapPosition.zoomLevel;
        topLeftPoint = MapPositionUtil.getTopLeftPoint(mapPosition, dimension, displayModel.getTileSize());
        tilePositions = LayerUtil.getTilePositions(boundingBox, zoomLevel, topLeftPoint, displayModel.getTileSize());

        Bitmap bitmap = GRAPHIC_FACTORY.createBitmap(WIDTH, HEIGHT);
        canvas = GRAPHIC_FACTORY.createCanvas();
        canvas.setBitmap(bitmap);
        cache = new InMemoryTileCache(64);
    }

    @AfterEach
    public void tearDown() {
        if (layer != null) {
            if (layers.contains(layer))
                layers.remove(layer);
            layer.onDestroy();
        }
        cache.destroy();
        await(() -> countWorkers() == 0, "no worker thread must be left");
    }

    private VectorTileLayer createLayer(VectorTileLayer.RendererFactory factory, long retryDelay) {
        layer = new VectorTileLayer(cache, mapViewPosition, GRAPHIC_FACTORY, STYLE, style -> {
            creations.incrementAndGet();
            return factory.createRenderer(style);
        }, reported::add, retryDelay);
        return layer;
    }

    private VectorTileLayer createLayer() {
        return createLayer(style -> renderer, 10000);
    }

    private void draw() {
        layer.draw(boundingBox, zoomLevel, canvas, topLeftPoint, Rotation.NULL_ROTATION);
    }

    private static long countWorkers() {
        return Thread.getAllStackTraces().keySet().stream().
                filter(thread -> thread.getName().startsWith("VectorTileWorker-")).
                count();
    }

    private static void await(BooleanSupplier condition, String message) {
        long end = System.nanoTime() + SECONDS.toNanos(20);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end)
                fail(message);
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                fail(e);
            }
        }
    }

    private static Job job(Tile tile) {
        return new Job(tile, true);
    }

    private void awaitAllTilesCached() {
        await(() -> tilePositions.stream().allMatch(position -> cache.containsKey(job(position.tile))),
                "all visible tiles must be rendered into the cache");
    }

    private void awaitIdle() {
        await(() -> layer.jobQueue.size() == 0, "all jobs must have been taken");
        // the last jobs are taken from the queue but might still be processed
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            fail(e);
        }
    }

    @Test
    public void rendersTheVisibleTilesIntoTheCache() {
        layers.add(createLayer());

        draw();

        awaitAllTilesCached();
        Tile tile = tilePositions.get(0).tile;
        TileBitmap bitmap = cache.get(job(tile));
        assertEquals(tile.tileSize, bitmap.getWidth());
        assertEquals(1, creations.get());
    }

    @Test
    public void loadsTheVisibleTilesAheadOnce() {
        layers.add(createLayer());

        draw();
        draw();
        awaitAllTilesCached();
        draw();

        Tile first = tilePositions.get(0).tile, last = tilePositions.get(tilePositions.size() - 1).tile;
        await(() -> !renderer.preloads.isEmpty(), "the tiles must be loaded ahead");
        assertEquals(List.of(zoomLevel + ": " + Math.min(first.tileX, last.tileX) + "/" + Math.min(first.tileY, last.tileY) +
                " to " + Math.max(first.tileX, last.tileX) + "/" + Math.max(first.tileY, last.tileY) + ", " + first.tileSize), renderer.preloads);
    }

    @Test
    public void doesNotLoadAheadWhatIsInTheCache() {
        layers.add(createLayer());
        draw();
        awaitAllTilesCached();
        renderer.preloads.clear();
        // another view and back again
        layer.draw(boundingBox, (byte) (zoomLevel - 1), canvas, topLeftPoint, Rotation.NULL_ROTATION);
        awaitIdle();
        renderer.preloads.clear();

        draw();

        assertTrue(renderer.preloads.isEmpty());
    }

    @Test
    public void renderedTilesSurviveTheFileSystemCache() {
        cache.destroy();
        cache = new FileSystemTileCache(64, temporaryFolder, GRAPHIC_FACTORY);
        layers.add(createLayer());

        draw();

        awaitAllTilesCached();
        Tile tile = tilePositions.get(0).tile;
        TileBitmap bitmap = cache.get(job(tile));
        assertNotNull(bitmap, "the bitmap must be readable after it has been compressed");
        assertEquals(tile.tileSize, bitmap.getWidth());
    }

    @Test
    public void keepsRenderingAfterRemoveAndReAdd() {
        layers.add(createLayer());
        layers.remove(layer);
        await(() -> countWorkers() == 0, "a removed layer has no workers");
        layers.add(layer);

        draw();

        awaitAllTilesCached();
        assertEquals(0, renderer.closes.get());
    }

    @Test
    public void dropsJobsOfTilesThatAreNotVisible() {
        layers.add(createLayer());
        draw();
        awaitAllTilesCached();

        Tile invisible = new Tile(0, 0, zoomLevel, layer.getDisplayModel().getTileSize());
        layer.jobQueue.add(job(invisible));
        layer.jobQueue.notifyWorkers();

        awaitIdle();
        assertFalse(cache.containsKey(job(invisible)));
    }

    @Test
    public void reportsAFailedCreationOnlyOnce() {
        layers.add(createLayer(style -> {
            throw new IOException("No graphics device");
        }, 0));

        draw();
        await(() -> !reported.isEmpty(), "the failure must be reported");
        awaitIdle();
        draw();
        awaitIdle();

        assertEquals(1, creations.get());
        assertEquals(1, reported.size());
        assertEquals("No graphics device", reported.get(0).getMessage());
    }

    @Test
    public void triesAFailedTileAgainOnALaterRedraw() {
        renderer.failFirstAttempt = true;
        layers.add(createLayer(style -> renderer, 0));

        draw();
        await(() -> renderer.attempts.size() == tilePositions.size(), "all tiles must be tried");
        awaitIdle();
        assertEquals(tilePositions.size(), renderer.attempts.values().stream().mapToInt(Integer::intValue).sum(),
                "a failed tile must not be tried again without a redraw");

        draw();

        awaitAllTilesCached();
    }

    @Test
    public void keepsRenderingAfterErrors() {
        renderer.errorAtFirstAttempt = true;
        layers.add(createLayer(style -> renderer, 0));

        draw();
        // more errors than there are workers
        await(() -> renderer.attempts.size() == tilePositions.size(), "every tile must be tried");
        awaitIdle();
        draw();

        awaitAllTilesCached();
    }

    @Test
    public void doesNotTryAFailedTileAgainRightAway() {
        renderer.failFirstAttempt = true;
        layers.add(createLayer());

        draw();
        await(() -> renderer.attempts.size() == tilePositions.size(), "all tiles must be tried");
        awaitIdle();
        draw();
        awaitIdle();

        assertTrue(renderer.attempts.values().stream().allMatch(attempts -> attempts == 1));
    }

    @Test
    public void closesTheRendererOnceWhenDestroyed() {
        layers.add(createLayer());
        draw();
        awaitAllTilesCached();

        layers.remove(layer);
        layer.onDestroy();
        layer.onDestroy();

        await(() -> renderer.closes.get() == 1, "the renderer must be closed");
        assertEquals(1, renderer.closes.get());
    }

    @Test
    public void waitsUntilTheRendererIsClosed() {
        layers.add(createLayer());
        draw();
        awaitAllTilesCached();
        renderer.closeDelayMillis = 200;

        layers.remove(layer);
        layer.onDestroy();
        VectorTileLayer.awaitClose(SECONDS.toMillis(10));

        assertEquals(1, renderer.closes.get());
    }

    @Test
    public void closesARendererThatIsStillBeingCreated() throws InterruptedException {
        CountDownLatch creating = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        layers.add(createLayer(style -> {
            creating.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            return renderer;
        }, 0));
        draw();
        assertTrue(creating.await(20, SECONDS));

        // returns although the creation is still running
        layers.remove(layer);
        layer.onDestroy();
        assertEquals(0, renderer.closes.get());
        release.countDown();

        await(() -> renderer.closes.get() == 1, "the renderer must be closed");
        assertTrue(renderer.attempts.isEmpty());
        assertTrue(reported.isEmpty());
    }

    @Test
    public void doesNotCreateARendererThatIsNotNeeded() {
        layers.add(createLayer());
        layers.remove(layer);
        layer.onDestroy();

        assertEquals(0, creations.get());
    }
}
