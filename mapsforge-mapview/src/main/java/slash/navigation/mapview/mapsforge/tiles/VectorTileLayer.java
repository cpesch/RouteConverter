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
package slash.navigation.mapview.mapsforge.tiles;

import org.mapsforge.core.graphics.Canvas;
import org.mapsforge.core.graphics.GraphicFactory;
import org.mapsforge.core.graphics.TileBitmap;
import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.core.model.Point;
import org.mapsforge.core.model.Rotation;
import org.mapsforge.core.model.Tile;
import org.mapsforge.map.awt.graphics.AwtTileBitmap;
import org.mapsforge.map.layer.TileLayer;
import org.mapsforge.map.layer.cache.TileCache;
import org.mapsforge.map.layer.queue.Job;
import org.mapsforge.map.layer.queue.JobQueue;
import org.mapsforge.map.model.MapViewPosition;
import org.mapsforge.map.util.LayerUtil;
import slash.navigation.maps.vectortiles.VectorMapStyle;
import slash.navigation.maps.vectortiles.VectorTileRenderer;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.System.currentTimeMillis;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.stream.Collectors.toSet;

/**
 * A {@link TileLayer} that draws the tiles of a {@link VectorMapStyle} with a {@link VectorTileRenderer}.
 * <p>
 * The renderer has to read its style first, so it is created on demand in the background and closed in the
 * background once the layer is destroyed. The worker threads run while the layer is part of a map view and
 * work on the job queue of that attachment, so a removed and re-added layer keeps rendering (compare
 * {@link ReattachableTileRendererLayer}).
 *
 * @author Christian Pesch
 */

public class VectorTileLayer extends TileLayer<Job> {
    private static final Logger log = Logger.getLogger(VectorTileLayer.class.getName());
    // usually four tiles are drawn together, so some of the workers wait for another one
    static final int WORKER_COUNT = max(2, min(4, Runtime.getRuntime().availableProcessors()));
    private static final long RETRY_DELAY_MILLIS = SECONDS.toMillis(10);
    // the renderers that are being closed
    private static final Set<CompletableFuture<?>> CLOSING = ConcurrentHashMap.newKeySet();
    private static final Executor BACKGROUND = runnable -> startDaemon(runnable, "VectorTileRendererLifecycle");

    /**
     * Creates the renderer of a style.
     */
    public interface RendererFactory {
        VectorTileRenderer createRenderer(VectorMapStyle style) throws IOException;
    }

    private final VectorMapStyle style;
    private final RendererFactory rendererFactory;
    private final Consumer<Exception> creationFailureHandler;
    private final long retryDelayMillis;
    // when a tile has failed, to not try it again with every redraw
    private final Map<Tile, Long> failedTiles = new ConcurrentHashMap<>();
    // the tiles of the last draw: queued jobs for other tiles are dropped, the job queue only deprioritizes them
    private volatile Set<Tile> visibleTiles;

    // guards the fields below, apart from the monitor of the layer that mapsforge uses
    private final Object lock = new Object();
    private final List<Thread> workers = new ArrayList<>();
    private CompletableFuture<VectorTileRenderer> renderer;
    private volatile boolean destroyed;

    public VectorTileLayer(TileCache tileCache, MapViewPosition mapViewPosition, GraphicFactory graphicFactory,
                           VectorMapStyle style, RendererFactory rendererFactory,
                           Consumer<Exception> creationFailureHandler) {
        this(tileCache, mapViewPosition, graphicFactory, style, rendererFactory, creationFailureHandler,
                RETRY_DELAY_MILLIS);
    }

    // public for tests, which live in the package of mapsforge's Layers
    public VectorTileLayer(TileCache tileCache, MapViewPosition mapViewPosition, GraphicFactory graphicFactory,
                    VectorMapStyle style, RendererFactory rendererFactory,
                    Consumer<Exception> creationFailureHandler, long retryDelayMillis) {
        super(tileCache, mapViewPosition, graphicFactory.createMatrix(), true);
        this.style = style;
        this.rendererFactory = rendererFactory;
        this.creationFailureHandler = creationFailureHandler;
        this.retryDelayMillis = retryDelayMillis;
    }

    public void draw(BoundingBox boundingBox, byte zoomLevel, Canvas canvas, Point topLeftPoint, Rotation rotation) {
        Set<Tile> visible = LayerUtil.getTilePositions(boundingBox, zoomLevel, topLeftPoint, displayModel.getTileSize()).
                stream().
                map(position -> position.tile).
                collect(toSet());
        boolean moved = !visible.equals(visibleTiles);
        visibleTiles = visible;
        if (moved)
            preload(visible);
        super.draw(boundingBox, zoomLevel, canvas, topLeftPoint, rotation);
    }

    private void preload(Set<Tile> tiles) {
        List<Tile> missing = tiles.stream().
                filter(tile -> !tileCache.containsKey(createJob(tile)) && !isCoolingDown(tile)).
                toList();
        CompletableFuture<VectorTileRenderer> future = missing.isEmpty() ? null : getRenderer();
        if (future == null)
            return;

        IntSummaryStatistics columns = missing.stream().mapToInt(tile -> tile.tileX).summaryStatistics();
        IntSummaryStatistics rows = missing.stream().mapToInt(tile -> tile.tileY).summaryStatistics();
        Tile first = missing.get(0);
        future.thenAccept(vectorTileRenderer -> vectorTileRenderer.preload(first.zoomLevel,
                columns.getMin(), rows.getMin(), columns.getMax(), rows.getMax(), first.tileSize));
    }

    protected Job createJob(Tile tile) {
        return new Job(tile, isTransparent);
    }

    protected boolean isTileStale(Tile tile, TileBitmap bitmap) {
        return false;
    }

    protected void onAdd() {
        startWorkers();
        super.onAdd();
    }

    protected void onRemove() {
        stopWorkers();
        super.onRemove();
    }

    public void onDestroy() {
        CompletableFuture<VectorTileRenderer> closing;
        synchronized (lock) {
            closing = destroyed ? null : renderer;
            destroyed = true;
        }
        stopWorkers();
        // also covers a renderer that is still being created; a failed creation leaves nothing to close
        if (closing != null) {
            CompletableFuture<?> close = closing.thenAcceptAsync(this::close, BACKGROUND);
            CLOSING.add(close);
            close.whenComplete((value, failure) -> CLOSING.remove(close));
        }
        super.onDestroy();
    }

    /**
     * Waits until the renderers of the destroyed layers are closed. To be called before the application ends.
     */
    public static void awaitClose(long timeoutMillis) {
        try {
            CompletableFuture.allOf(CLOSING.toArray(new CompletableFuture<?>[0])).get(timeoutMillis, MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            log.warning("Cannot wait for the vector tile renderers: " + e);
        }
    }

    private void close(VectorTileRenderer vectorTileRenderer) {
        try {
            vectorTileRenderer.close();
        } catch (RuntimeException e) {
            log.warning("Cannot close the renderer of " + style.id() + ": " + e);
        }
    }

    private void startWorkers() {
        synchronized (lock) {
            if (destroyed || !workers.isEmpty())
                return;

            JobQueue<Job> queue = jobQueue;
            for (int i = 0; i < WORKER_COUNT; i++)
                workers.add(startDaemon(() -> work(queue), "VectorTileWorker-" + i));
        }
    }

    // does not wait for the workers since this is called from the event dispatch thread
    private void stopWorkers() {
        synchronized (lock) {
            workers.forEach(Thread::interrupt);
            workers.clear();
        }
    }

    private static Thread startDaemon(Runnable runnable, String name) {
        Thread thread = new Thread(runnable, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private boolean isStopped() {
        synchronized (lock) {
            return !workers.contains(Thread.currentThread());
        }
    }

    private void work(JobQueue<Job> queue) {
        while (!isStopped()) {
            Job job;
            try {
                job = queue.get(WORKER_COUNT);
            } catch (InterruptedException e) {
                return;
            }
            if (job == null)
                continue;

            try {
                render(job);
            } finally {
                queue.remove(job);
            }
        }
    }

    private void render(Job job) {
        Tile tile = job.tile;
        Set<Tile> visible = visibleTiles;
        if ((visible != null && !visible.contains(tile)) || tileCache.containsKey(job) || isCoolingDown(tile))
            return;

        CompletableFuture<VectorTileRenderer> future = getRenderer();
        if (future == null)
            return;

        try {
            VectorTileRenderer vectorTileRenderer = future.get();
            // get() returns the renderer despite an interrupt if it is there when the thread wakes up
            if (isStopped())
                return;
            BufferedImage image = vectorTileRenderer.renderTile(tile.zoomLevel, tile.tileX, tile.tileY, tile.tileSize);
            TileBitmap bitmap = new AwtTileBitmap(image);
            synchronized (lock) {
                // the tile cache is destroyed together with the layer
                if (destroyed)
                    return;
                tileCache.put(job, bitmap);
            }
            bitmap.decrementRefCount();
            failedTiles.remove(tile);
            requestRedraw();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            // the renderer could not be created, which has been reported once
        } catch (IOException | RuntimeException | Error e) {
            // also errors, like too little memory for a tile: they would end this thread for good
            if (isStopped())
                return;
            // no redraw here: that would queue the tile again right away
            failedTiles.put(tile, currentTimeMillis());
            log.warning("Cannot render tile " + tile + " of " + style.id() + ": " + e);
        }
    }

    private boolean isCoolingDown(Tile tile) {
        Long failed = failedTiles.get(tile);
        return failed != null && currentTimeMillis() - failed < retryDelayMillis;
    }

    private CompletableFuture<VectorTileRenderer> getRenderer() {
        synchronized (lock) {
            if (destroyed)
                return null;
            if (renderer == null) {
                renderer = CompletableFuture.supplyAsync(this::createRenderer, BACKGROUND);
                renderer.whenComplete((created, failure) -> {
                    if (failure != null)
                        reportCreationFailure(failure);
                });
            }
            return renderer;
        }
    }

    private VectorTileRenderer createRenderer() {
        try {
            return rendererFactory.createRenderer(style);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void reportCreationFailure(Throwable failure) {
        Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
        if (cause instanceof UncheckedIOException)
            cause = cause.getCause();
        log.warning("Cannot create the renderer of " + style.id() + ": " + cause);
        // nobody is interested anymore once another map is displayed
        if (!destroyed)
            creationFailureHandler.accept(cause instanceof Exception exception ? exception : new IOException(cause));
    }
}
