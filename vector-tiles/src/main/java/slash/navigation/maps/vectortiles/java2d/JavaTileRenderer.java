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

import org.mozilla.javascript.Context;
import org.mozilla.javascript.json.JsonParser;
import slash.navigation.maps.vectortiles.VectorMapStyle;
import slash.navigation.maps.vectortiles.VectorTileRenderer;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

import static java.lang.Math.hypot;
import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static java.lang.System.nanoTime;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.newSetFromMap;
import static java.util.Collections.synchronizedSet;
import static java.util.Comparator.comparingDouble;
import static java.util.concurrent.TimeUnit.SECONDS;
import static slash.common.io.Directories.getApplicationDirectory;

/**
 * Renders the tiles of a {@link VectorMapStyle} with Java2D, without a native library.
 * <p>
 * Loads the vector tiles itself, keeps them on disk and draws the map tiles that one vector tile covers
 * together, see {@link TileBlock}. The other tiles of a block wait in memory until they are asked for.
 *
 * @author Christian Pesch
 */

public class JavaTileRenderer implements VectorTileRenderer {
    private static final Logger log = Logger.getLogger(JavaTileRenderer.class.getName());
    private static final Preferences preferences = Preferences.userNodeForPackage(VectorMapStyle.class);
    private static final String CACHE_MEGABYTES_PREFERENCE = "vectorTileCacheMegabytes";

    private static final int MAXIMUM_ZOOM = 24;
    private static final int MAXIMUM_BLOCK_COUNT = 8;
    private static final long RETRY_MILLIS = 60_000;
    private static final int STATISTICS_INTERVAL = 25;
    private static final int MAXIMUM_PRELOADED_URLS = 4096;

    /**
     * One store for all renderers, as they share the directory and its size limit.
     */
    private static class DefaultStore {
        private static final TileStore STORE = new TileStore(
                new File(getApplicationDirectory("cache" + File.separator + "vector-tiles"), "raw"),
                preferences.getInt(CACHE_MEGABYTES_PREFERENCE, 256) * 1024L * 1024L, new TileDownloader());
    }

    private final VectorMapStyle mapStyle;
    private final double displayScale;
    private final TileStore store;
    private final Map<?, ?> document;
    // the blocks that are being drawn or still have tiles nobody asked for, the last used ones at the end
    private final Map<BlockKey, CompletableFuture<BufferedImage[]>> blocks = new LinkedHashMap<>(16, 0.75f, true);
    private volatile boolean closed;

    private final ThreadPoolExecutor preloader = createPreloader();
    // counts the calls of preload: what belongs to an earlier one is not loaded anymore
    private final AtomicInteger preloads = new AtomicInteger();
    // every file is loaded ahead only once, so that those that fail are not asked for with every move of the map
    private final Set<String> preloadedUrls = synchronizedSet(newSetFromMap(new LinkedHashMap<>() {
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAXIMUM_PRELOADED_URLS;
        }
    }));

    // guarded by drawingLock
    private final Object drawingLock = new Object();
    private Drawing drawing;
    private IOException drawingFailure;
    private long drawingFailed;

    // guarded by spriteLock
    private final Object spriteLock = new Object();
    private Sprite sprite;
    private long spriteFailed;

    // guarded by statistics
    private final long[] statistics = new long[5];

    private record BlockKey(int zoom, int blockX, int blockY, int tileSize) {
    }

    /**
     * The style, ready to draw with.
     */
    private record Drawing(Style style, Style.Source vectorSource, TilePainter painter) {
    }

    public JavaTileRenderer(VectorMapStyle mapStyle, double displayScale) throws IOException {
        this(mapStyle, displayScale, DefaultStore.STORE);
    }

    JavaTileRenderer(VectorMapStyle mapStyle, double displayScale, TileStore store) throws IOException {
        this.mapStyle = mapStyle;
        this.displayScale = displayScale;
        this.store = store;
        this.document = parseJson(mapStyle.styleJson());
        // a style that names its tiles is checked right away, the others when the first tile is drawn:
        // their description has to be downloaded
        if (!hasDescribedSource(document))
            this.drawing = createDrawing(document);
    }

    private static Drawing createDrawing(Map<?, ?> document) throws IOException {
        Style style = Style.parse(document);
        return new Drawing(style, findVectorSource(style), new TilePainter(style));
    }

    private static boolean isDescribed(Object source) {
        return source instanceof Map<?, ?> map && map.get("tiles") == null && map.get("url") instanceof String;
    }

    private static boolean hasDescribedSource(Map<?, ?> document) {
        if (document.get("sources") instanceof Map<?, ?> sources) {
            for (Object source : sources.values()) {
                if (isDescribed(source))
                    return true;
            }
        }
        return false;
    }

    /**
     * A source may point to a description of its tiles, a TileJSON document, instead of naming them. Where
     * the tiles are can change from week to week, so the description is asked for again in every session.
     *
     * @return the style with the descriptions filled into its sources
     */
    private Map<?, ?> describeSources() throws IOException {
        Map<Object, Object> sources = new LinkedHashMap<>((Map<?, ?>) document.get("sources"));
        for (Map.Entry<Object, Object> entry : sources.entrySet()) {
            if (!isDescribed(entry.getValue()))
                continue;
            Map<?, ?> source = (Map<?, ?>) entry.getValue();
            String url = (String) source.get("url");
            Map<Object, Object> described = new LinkedHashMap<>(parseJson(new String(store.getLatest(url), UTF_8)));
            // what the style says itself counts
            described.putAll(source);
            entry.setValue(described);
        }
        Map<Object, Object> result = new LinkedHashMap<>(document);
        result.put("sources", sources);
        return result;
    }

    private Drawing getDrawing() throws IOException {
        synchronized (drawingLock) {
            if (drawing != null)
                return drawing;
            // not one download for every tile while the server cannot be reached
            if (drawingFailure != null && currentTimeMillis() - drawingFailed < RETRY_MILLIS)
                throw new IOException(drawingFailure.getMessage(), drawingFailure);
            try {
                drawing = createDrawing(describeSources());
                return drawing;
            } catch (InterruptedIOException e) {
                throw e;
            } catch (IOException e) {
                drawingFailure = e;
                drawingFailed = currentTimeMillis();
                throw e;
            }
        }
    }

    private static Style.Source findVectorSource(Style style) throws IOException {
        Style.Source result = null;
        for (Style.Layer layer : style.getLayers()) {
            Style.Source source = layer.getSource();
            if (source == null || !source.vector() || source == result)
                continue;
            if (result == null)
                result = source;
            else
                log.warning("Not drawing layer " + layer.getId() + ": only the vector source " + result.name() + " is drawn");
        }
        if (result == null)
            throw new IOException("The style has no layer with a vector source");
        return result;
    }

    /**
     * Uses the JSON parser of Rhino, which is on the class path anyway.
     */
    static Map<?, ?> parseJson(String json) throws IOException {
        try (Context context = Context.enter()) {
            Object value = new JsonParser(context, context.initSafeStandardObjects()).parseValue(json);
            if (value instanceof Map<?, ?> map)
                return map;
            throw new IOException("Not a JSON object");
        } catch (JsonParser.ParseException e) {
            throw new IOException("Not valid JSON: " + e.getMessage(), e);
        }
    }

    private static ThreadPoolExecutor createPreloader() {
        ThreadPoolExecutor result = new ThreadPoolExecutor(TileDownloader.CONNECTIONS_PER_SERVER, TileDownloader.CONNECTIONS_PER_SERVER,
                10, SECONDS, new LinkedBlockingQueue<>(), runnable -> {
            Thread thread = new Thread(runnable, "VectorTilePreloader");
            thread.setDaemon(true);
            return thread;
        });
        result.allowCoreThreadTimeOut(true);
        return result;
    }

    private interface Preload {
        void run() throws IOException;
    }

    private void preload(int number, Preload preload) {
        try {
            preloader.execute(() -> {
                if (closed || number != preloads.get())
                    return;
                try {
                    preload.run();
                } catch (IOException | RuntimeException e) {
                    // whoever needs the file tries again and reports it
                    log.fine("Cannot load ahead: " + e);
                }
            });
        } catch (RejectedExecutionException e) {
            // closed in the meantime
        }
    }

    public void preload(int zoom, int firstX, int firstY, int lastX, int lastY, int tileSize) {
        int number = preloads.incrementAndGet();
        // the style may have to be downloaded first
        preload(number, () -> {
            Drawing drawing = getDrawing();
            Style.Source vectorSource = drawing.vectorSource();
            Map<BlockKey, TileBlock> visible = new LinkedHashMap<>();
            for (int tileY = firstY; tileY <= lastY; tileY++) {
                for (int tileX = firstX; tileX <= lastX; tileX++) {
                    TileBlock block = TileBlock.of(zoom, tileX, tileY, tileSize, displayScale,
                            vectorSource.minimumZoom(), vectorSource.maximumZoom());
                    visible.putIfAbsent(new BlockKey(zoom, block.blockX(), block.blockY(), tileSize), block);
                }
            }

            // from the middle to the edges, as the map asks for its tiles
            List<TileBlock> sorted = new ArrayList<>(visible.values());
            sorted.sort(comparingDouble(block -> hypot((block.blockX() + 0.5) * block.count() - (firstX + lastX + 1) / 2.0,
                    (block.blockY() + 0.5) * block.count() - (firstY + lastY + 1) / 2.0)));
            for (TileBlock block : sorted)
                preloadUrl(number, vectorSource.getUrl(block.vectorZoom(), block.vectorX(), block.vectorY()));
            for (TileBlock block : sorted) {
                for (Style.Source source : getRasterSources(drawing.style(), block)) {
                    for (TileBlock.Part part : getParts(block, source))
                        preloadUrl(number, source.getUrl(part.zoom(), part.x(), part.y()));
                }
            }
        });
    }

    private void preloadUrl(int number, String url) {
        preload(number, () -> {
            if (preloadedUrls.add(url))
                store.preload(url);
        });
    }

    private static Set<Style.Source> getRasterSources(Style style, TileBlock block) {
        Set<Style.Source> result = new LinkedHashSet<>();
        for (Style.Layer layer : style.getLayers()) {
            if (layer.getType() == Style.LayerType.RASTER && layer.isVisible(block.styleZoom()))
                result.add(layer.getSource());
        }
        return result;
    }

    private static List<TileBlock.Part> getParts(TileBlock block, Style.Source source) {
        return block.getParts(source.minimumZoom(), source.maximumZoom(), source.tileSize());
    }

    public BufferedImage renderTile(int zoom, int tileX, int tileY, int tileSize) throws IOException {
        if (zoom < 0 || zoom > MAXIMUM_ZOOM || tileSize <= 0)
            throw new IOException(format("Invalid zoom %d or tile size %d", zoom, tileSize));
        long tiles = 1L << zoom;
        if (tileX < 0 || tileX >= tiles || tileY < 0 || tileY >= tiles)
            throw new IOException(format("Invalid tile %d/%d/%d", zoom, tileX, tileY));

        if (closed)
            throw new IOException("Renderer is closed");
        Drawing drawing = getDrawing();
        Style.Source vectorSource = drawing.vectorSource();
        TileBlock block = TileBlock.of(zoom, tileX, tileY, tileSize, displayScale,
                vectorSource.minimumZoom(), vectorSource.maximumZoom());
        BlockKey key = new BlockKey(zoom, block.blockX(), block.blockY(), tileSize);
        int index = block.indexOf(tileX, tileY);
        while (true) {
            if (closed)
                throw new IOException("Renderer is closed");

            CompletableFuture<BufferedImage[]> future;
            boolean mine = false;
            synchronized (blocks) {
                future = blocks.get(key);
                if (future == null) {
                    future = new CompletableFuture<>();
                    blocks.put(key, future);
                    mine = true;
                    // forgets the tiles of the block that was not used for the longest time
                    Iterator<BlockKey> iterator = blocks.keySet().iterator();
                    while (blocks.size() > MAXIMUM_BLOCK_COUNT && iterator.hasNext()) {
                        iterator.next();
                        iterator.remove();
                    }
                }
            }

            if (mine) {
                try {
                    future.complete(render(block, drawing));
                } catch (Throwable t) {
                    // also errors: the threads that wait for this block must not wait forever
                    remove(key, future);
                    future.completeExceptionally(t);
                    if (t instanceof RuntimeException)
                        throw new IOException(format("Cannot render tile %d/%d/%d: %s", zoom, tileX, tileY, t), t);
                    throw t;
                }
            }

            BufferedImage[] images = await(future, block);
            if (images == null)
                // the thread that drew the block has been interrupted, this one has not
                continue;
            BufferedImage image;
            synchronized (images) {
                image = images[index];
                // the layer keeps the tile from here on
                images[index] = null;
                boolean empty = true;
                for (BufferedImage other : images)
                    empty &= other == null;
                if (empty || image == null)
                    remove(key, future);
            }
            if (image != null)
                return image;
            // this tile has been taken before: draw the block again
        }
    }

    private void remove(BlockKey key, CompletableFuture<BufferedImage[]> future) {
        synchronized (blocks) {
            blocks.remove(key, future);
        }
    }

    /**
     * @return the result of another thread, null if that one has been interrupted
     */
    private static BufferedImage[] await(CompletableFuture<BufferedImage[]> future, TileBlock block) throws IOException {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while waiting for the tiles of " + describe(block));
        } catch (ExecutionException e) {
            if (e.getCause() instanceof InterruptedIOException)
                return null;
            throw new IOException("Cannot render " + describe(block) + ": " + e.getCause().getMessage(), e.getCause());
        }
    }

    private static String describe(TileBlock block) {
        return format("vector tile %d/%d/%d", block.vectorZoom(), block.vectorX(), block.vectorY());
    }

    private interface Decoder<T> {
        T decode(byte[] bytes) throws IOException;
    }

    /**
     * Decodes a file of the store. If that fails, like for the page a server shows during its maintenance,
     * the file is removed: otherwise it would be used until the cache is full.
     */
    private <T> T decode(String url, byte[] bytes, Decoder<T> decoder) throws IOException {
        try {
            return decoder.decode(bytes);
        } catch (IOException | RuntimeException e) {
            store.remove(url);
            throw new IOException("Cannot decode " + url + ": " + e.getMessage(), e);
        }
    }

    private BufferedImage loadImage(String url) throws IOException {
        return decode(url, store.get(url), bytes -> {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null)
                throw new IOException("no image");
            return image;
        });
    }

    /**
     * @return the images of the map tiles of the block, row by row
     */
    private BufferedImage[] render(TileBlock block, Drawing drawing) throws IOException {
        long start = nanoTime();
        Style.Source vectorSource = drawing.vectorSource();
        String url = vectorSource.getUrl(block.vectorZoom(), block.vectorX(), block.vectorY());
        byte[] bytes = store.get(url);
        Resources resources = new Resources(block, drawing.style());
        resources.load();
        long loaded = nanoTime();
        VectorTile tile = decode(url, bytes, VectorTile::decode);
        long decoded = nanoTime();

        BufferedImage image = new BufferedImage(block.size(), block.size(), BufferedImage.TYPE_INT_RGB);
        drawing.painter().paint(image, block, vectorSource, tile, resources);

        int count = block.count(), tileSize = block.tileSize();
        BufferedImage[] result = new BufferedImage[count * count];
        if (count == 1)
            result[0] = image;
        else {
            // copies, as parts of the large image would keep all of it in memory
            for (int i = 0; i < result.length; i++) {
                result[i] = new BufferedImage(tileSize, tileSize, BufferedImage.TYPE_INT_RGB);
                Graphics2D part = result[i].createGraphics();
                part.drawImage(image, -(i % count) * tileSize, -(i / count) * tileSize, null);
                part.dispose();
            }
        }
        long painted = nanoTime();
        count(block, bytes.length, tile.getFeatureCount(), loaded - start, decoded - loaded, painted - decoded);
        return result;
    }

    private void count(TileBlock block, int bytes, int features, long loadNanos, long decodeNanos, long paintNanos) {
        log.fine(() -> format("Rendered %s with %d bytes and %d features as %d tiles of %d pixels: load %d ms, decode %d ms, paint %d ms",
                describe(block), bytes, features, block.count() * block.count(), block.tileSize(),
                loadNanos / 1_000_000, decodeNanos / 1_000_000, paintNanos / 1_000_000));
        synchronized (statistics) {
            statistics[0]++;
            statistics[1] += block.count() * block.count();
            statistics[2] += loadNanos;
            statistics[3] += decodeNanos + paintNanos;
            statistics[4] = Math.max(statistics[4], decodeNanos + paintNanos);
            if (statistics[0] % STATISTICS_INTERVAL == 0)
                logStatistics();
        }
    }

    private void logStatistics() {
        synchronized (statistics) {
            if (statistics[0] == 0)
                return;
            log.info(format("Java renderer of %s: %d vector tiles as %d map tiles, per vector tile %.0f ms to load and %.0f ms to draw, " +
                            "at most %.0f ms to draw, per map tile %.0f ms to draw",
                    mapStyle.id(), statistics[0], statistics[1], statistics[2] / 1e6 / statistics[0],
                    statistics[3] / 1e6 / statistics[0], statistics[4] / 1e6, statistics[3] / 1e6 / statistics[1]));
        }
    }

    private Sprite getSprite(Style style, double pixelRatio) {
        synchronized (spriteLock) {
            if (sprite != null || style.getSprite() == null || currentTimeMillis() - spriteFailed < RETRY_MILLIS)
                return sprite;
            // MapLibre asks for the images with twice the resolution like this
            String url = style.getSprite() + (pixelRatio > 1 ? "@2x" : "");
            try {
                Map<?, ?> index = decode(url + ".json", store.get(url + ".json"), bytes -> parseJson(new String(bytes, UTF_8)));
                sprite = new Sprite(index, loadImage(url + ".png"));
            } catch (InterruptedIOException e) {
                // the next tile tries again
            } catch (IOException | RuntimeException e) {
                spriteFailed = currentTimeMillis();
                log.warning("Cannot load the images for patterns and icons from " + url + ": " + e);
            }
            return sprite;
        }
    }

    /**
     * Loads the images a block needs before it is drawn, so that the time for drawing does not include downloads.
     */
    private class Resources implements TilePainter.Resources {
        private final TileBlock block;
        private final Style style;
        private final Map<Style.Source, List<TilePainter.Raster>> rasters = new LinkedHashMap<>();
        private Sprite loadedSprite;

        private Resources(TileBlock block, Style style) {
            this.block = block;
            this.style = style;
        }

        private void load() throws IOException {
            for (Style.Source source : getRasterSources(style, block))
                rasters.put(source, loadRasters(source));
            for (Style.Layer layer : style.getLayers()) {
                if (!layer.isVisible(block.styleZoom()))
                    continue;
                if ((layer.has("fill-pattern") || layer.has("icon-image")) && loadedSprite == null)
                    loadedSprite = getSprite(style, block.pixelRatio());
            }
        }

        private List<TilePainter.Raster> loadRasters(Style.Source source) throws IOException {
            List<TilePainter.Raster> result = new ArrayList<>();
            for (TileBlock.Part part : getParts(block, source)) {
                String url = source.getUrl(part.zoom(), part.x(), part.y());
                try {
                    result.add(new TilePainter.Raster(loadImage(url), part.left(), part.top(), part.size()));
                } catch (InterruptedIOException e) {
                    throw e;
                } catch (IOException e) {
                    // the map is useful without its relief
                    log.fine("Cannot load " + url + ": " + e);
                }
            }
            return result;
        }

        public Sprite.Image getImage(String name) {
            return loadedSprite != null ? loadedSprite.getImage(name) : null;
        }

        public List<TilePainter.Raster> getRasters(Style.Source source) {
            return rasters.getOrDefault(source, List.of());
        }
    }

    public void close() {
        if (closed)
            return;
        closed = true;
        // downloads that run already come to their end, others may wait for them
        preloader.shutdown();
        synchronized (blocks) {
            blocks.clear();
        }
        logStatistics();
    }
}
