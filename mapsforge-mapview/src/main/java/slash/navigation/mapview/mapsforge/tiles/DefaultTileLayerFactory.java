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

import org.mapsforge.core.graphics.GraphicFactory;
import org.mapsforge.map.datastore.MapDataStore;
import org.mapsforge.map.layer.Layer;
import org.mapsforge.map.layer.cache.FileSystemTileCache;
import org.mapsforge.map.layer.cache.InMemoryTileCache;
import org.mapsforge.map.layer.cache.TileCache;
import org.mapsforge.map.layer.cache.TwoLevelTileCache;
import org.mapsforge.map.layer.download.TileDownloadLayer;
import org.mapsforge.map.layer.download.tilesource.OpenStreetMapMapnik;
import org.mapsforge.map.layer.download.tilesource.TileSource;
import org.mapsforge.map.layer.hills.HillsRenderConfig;
import org.mapsforge.map.layer.renderer.TileRendererLayer;
import org.mapsforge.map.model.MapViewPosition;
import org.mapsforge.map.reader.MapFile;
import org.mapsforge.map.rendertheme.XmlRenderTheme;
import org.mapsforge.map.rendertheme.XmlRenderThemeMenuCallback;
import slash.navigation.maps.vectortiles.VectorMapStyle;
import slash.navigation.maps.vectortiles.VectorTileRenderers;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.LocalTheme;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.impl.MBTilesFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.maps.mapsforge.impl.VectorTileMap;
import slash.navigation.maps.mapsforge.mbtiles.TileMBTilesLayer;
import slash.navigation.maps.mapsforge.models.TileServerMapSource;
import slash.navigation.maps.tileserver.TileServer;
import slash.navigation.maps.tileserver.TileServerPreferences;
import slash.navigation.maps.tileserver.helpers.TileUsage;
import slash.navigation.mapview.mapsforge.MapsforgeMapView;

import java.io.File;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.BiConsumer;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

import static java.io.File.separator;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.System.currentTimeMillis;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.DAYS;
import static org.mapsforge.map.rendertheme.internal.MapsforgeThemes.OSMARENDER;
import static slash.common.io.Directories.getApplicationDirectory;
import static slash.common.io.Directories.getTemporaryDirectory;
import static slash.common.io.Transfer.encodeUri;
import static slash.navigation.maps.tileserver.TileServerPreferences.useHiDpiPattern;

/**
 * Default {@link TileLayerFactory} building the real mapsforge tile layers and caches.
 *
 * @author Christian Pesch
 */

public class DefaultTileLayerFactory implements TileLayerFactory {
    private static final Logger log = Logger.getLogger(DefaultTileLayerFactory.class.getName());
    private static final Preferences preferences = Preferences.userNodeForPackage(MapsforgeMapView.class);
    private static final String FIRST_LEVEL_TILE_CACHE_SIZE_PREFERENCE = "firstLevelTileCacheSize";
    private static final String SECOND_LEVEL_TILE_CACHE_SIZE_PREFERENCE = "secondLevelTileCacheSize";
    private static final String PERSISTENT_TILE_CACHE_SIZE_PREFERENCE = "persistentTileCacheSize";
    private static final String PERSISTENT_TILE_CACHE_MEGABYTES_PREFERENCE = "persistentTileCacheMegabytes";
    /**
     * OpenStreetMap's tile usage policy: honour the HTTP caching headers or, if a client can't, keep
     * every tile for at least 7 days. mapsforge doesn't keep the headers with a cached tile.
     */
    static final long PERSISTENT_TILE_MAXIMUM_AGE = DAYS.toMillis(7);
    static final String HIDPI_CACHE_ID_SUFFIX = "@2x";

    private final MapsforgeMapManager mapManager;
    private final MapViewPosition mapViewPosition;
    private final HillsRenderConfig hillsRenderConfig;
    private final XmlRenderThemeMenuCallback menuCallback;
    private final GraphicFactory graphicFactory;
    // the DisplayModel's tile size: 256 pixels times the display scale, fixed for the session
    private final int tileSize;
    // the display's pixels per logical pixel, the tile size also includes the screen resolution
    private final double displayScale;

    // reports maps that fail after their layer has been created
    private final BiConsumer<String, Exception> mapExceptionHandler;

    public DefaultTileLayerFactory(MapsforgeMapManager mapManager, MapViewPosition mapViewPosition,
                                   HillsRenderConfig hillsRenderConfig, XmlRenderThemeMenuCallback menuCallback,
                                   GraphicFactory graphicFactory, int tileSize, double displayScale,
                                   BiConsumer<String, Exception> mapExceptionHandler) {
        this.mapManager = mapManager;
        this.mapViewPosition = mapViewPosition;
        this.hillsRenderConfig = hillsRenderConfig;
        this.menuCallback = menuCallback;
        this.graphicFactory = graphicFactory;
        this.tileSize = tileSize;
        this.displayScale = displayScale;
        this.mapExceptionHandler = mapExceptionHandler;
    }

    // visible for testing
    TileCache createFirstLevelTileCache() {
        int tileCount = preferences.getInt(FIRST_LEVEL_TILE_CACHE_SIZE_PREFERENCE, TileCacheSize.getTileCount(tileSize));
        return new InMemoryTileCache(tileCount);
    }

    private TileCache createTileCache(String cacheId) {
        TileCache firstLevelTileCache = createFirstLevelTileCache();
        File cacheDirectory = new File(getTemporaryDirectory(), encodeUri(cacheId));
        TileCache secondLevelTileCache = new FileSystemTileCache(preferences.getInt(SECOND_LEVEL_TILE_CACHE_SIZE_PREFERENCE, 2048), cacheDirectory, graphicFactory);
        return new TwoLevelTileCache(firstLevelTileCache, secondLevelTileCache);
    }

    /**
     * A tile cache that survives restarts, for tile servers whose usage policy asks clients not to download
     * tiles again they've already got: the tiles are kept on disk below the application directory and
     * downloaded again only once they are older than {@link #PERSISTENT_TILE_MAXIMUM_AGE}.
     */
    private TileCache createPersistentTileCache(String cacheId) {
        TileCache firstLevelTileCache = createFirstLevelTileCache();
        File cacheDirectory = getPersistentTileCacheDirectory(cacheId);
        TileCache secondLevelTileCache = new FileSystemTileCache(preferences.getInt(PERSISTENT_TILE_CACHE_SIZE_PREFERENCE, getPersistentTileCount(tileSize)), cacheDirectory, graphicFactory, true);
        return new RefreshingTileCache(new TwoLevelTileCache(firstLevelTileCache, secondLevelTileCache), PERSISTENT_TILE_MAXIMUM_AGE);
    }

    /**
     * The tiles are stored at the display's tile size, so on a HiDPI display they take several times the
     * space: keep fewer of them, down to a quarter, to need about as much disk space for each map.
     */
    static int getPersistentTileCount(int tileSize) {
        long tileCount = 4096L * 256 * 256 / ((long) tileSize * tileSize);
        return (int) max(1024, min(4096, tileCount));
    }

    /**
     * Limits the disk space of the persistent tiles of all maps in the background.
     */
    public void cleanPersistentTileCaches() {
        long maximumBytes = preferences.getInt(PERSISTENT_TILE_CACHE_MEGABYTES_PREFERENCE, 512) * 1024L * 1024L;
        PersistentTileCacheCleaner cleaner = new PersistentTileCacheCleaner(getPersistentTileCacheDirectory(), tileSize,
                maximumBytes, PERSISTENT_TILE_MAXIMUM_AGE);
        Thread thread = new Thread(() -> {
            try {
                cleaner.clean(currentTimeMillis());
            } catch (IOException | RuntimeException e) {
                log.warning("Cannot clean the cached tiles: " + e);
            }
        }, "PersistentTileCacheCleaner");
        thread.setDaemon(true);
        thread.start();
    }

    // visible for testing
    File getPersistentTileCacheDirectory() {
        return getApplicationDirectory("cache" + separator + "tiles");
    }

    /**
     * The cached tiles are scaled to the display's tile size: tiles cached at another display scale
     * would be drawn at the wrong size, so every tile size gets a directory of its own.
     */
    File getPersistentTileCacheDirectory(String cacheId) {
        return new File(new File(getPersistentTileCacheDirectory(), encodeUri(cacheId)), Integer.toString(tileSize));
    }

    // visible for testing
    String getHiDpiTiles() {
        return TileServerPreferences.getHiDpiTiles();
    }

    /**
     * Lets a tile server with a URL pattern for tiles at twice the pixel size use it on HiDPI displays.
     * Those tiles are cached apart from the others.
     *
     * @return the cache id for the tiles the tile source downloads
     */
    String selectTileUrlPattern(TileSource tileSource, String cacheId) {
        if (!(tileSource instanceof TileServerMapSource mapSource))
            return cacheId;
        boolean hiDpi = useHiDpiPattern(mapSource.getTileServer().hidpiUrlPattern(), tileSize, getHiDpiTiles());
        mapSource.setHiDpi(hiDpi);
        return hiDpi ? cacheId + HIDPI_CACHE_ID_SUFFIX : cacheId;
    }

    static boolean isPersistentlyCached(TileSource tileSource) {
        return tileSource instanceof OpenStreetMapMapnik ||
                tileSource instanceof TileServerMapSource mapSource && mapSource.isOpenStreetMapTileServer();
    }

    private TileRendererLayer createTileRendererLayer(MapDataStore mapDataStore, String cacheId) {
        // a plain TileRendererLayer stops rendering once it has been removed from and re-added to
        // the Layers, which happens to the background layer when the displayed map goes away and
        // comes back (see ReattachableTileRendererLayer)
        return new ReattachableTileRendererLayer(createTileCache(cacheId), mapDataStore,
                mapViewPosition, true, true, true,
                graphicFactory, hillsRenderConfig);
    }

    private TileRendererLayer createMapLayer(MapDataStore mapDataStore, String cacheId) {
        TileRendererLayer tileRendererLayer = createTileRendererLayer(mapDataStore, cacheId);

        LocalTheme theme = mapManager.getAppliedThemeModel().getItem();
        XmlRenderTheme xmlRenderTheme = theme.getXmlRenderTheme();
        xmlRenderTheme.setMenuCallback(menuCallback);
        tileRendererLayer.setXmlRenderTheme(xmlRenderTheme);
        return tileRendererLayer;
    }

    private static MapDataStore getMapDataStore(LocalMap map) {
        return map instanceof MapsforgeMapSet mapSet ? mapSet.createMapDataStore() : ((MapsforgeFileMap) map).getMapFile();
    }

    public Layer createLayerForMap(LocalMap map) {
        return switch (map.getType()) {
            case Mapsforge -> createMapLayer(getMapDataStore(map), map.getUrl());
            case MBTiles -> new TileMBTilesLayer(createTileCache(map.getUrl()), mapViewPosition, true, ((MBTilesFileMap) map).getMBTilesFile(), graphicFactory);
            case Download -> createDownloadLayer(((TileDownloadMap) map).getTileSource(), map.getUrl());
            case Vector -> createVectorTileLayer(((VectorTileMap) map).getStyle());
        };
    }

    static String getTileServerId(TileSource tileSource) {
        return tileSource instanceof TileServerMapSource mapSource ? mapSource.getTileServer().id() : "OpenStreetMap";
    }

    private VectorTileLayer createVectorTileLayer(VectorMapStyle style) {
        return new VectorTileLayer(createTileCache(getVectorCacheId(style)), mapViewPosition, graphicFactory, style,
                s -> VectorTileRenderers.createRenderer(s, displayScale), e -> mapExceptionHandler.accept(style.description(), e));
    }

    // a changed style or renderer must not show the tiles that have been rendered with the old one
    static String getVectorCacheId(VectorMapStyle style) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(style.styleJson().getBytes(UTF_8));
            return style.id() + "-" + VectorTileRenderers.getRendererVersion() + "-" + HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private TileDownloadLayer createDownloadLayer(TileSource tileSource, String mapCacheId) {
        String cacheId = selectTileUrlPattern(tileSource, mapCacheId);
        TileCache tileCache = isPersistentlyCached(tileSource) ? createPersistentTileCache(cacheId) : createTileCache(cacheId);
        TileUsage.Counter counter = TileUsage.getInstance().getCounter(getTileServerId(tileSource));
        return new TileDownloadLayer(tileCache, mapViewPosition, new CountingTileSource(tileSource, counter),
                new BufferingTileGraphicFactory(graphicFactory, counter));
    }

    public TileDownloadLayer createOverlayLayer(TileServer tileServer) {
        TileServerMapSource mapSource = new TileServerMapSource(tileServer);
        mapSource.setAlpha(true);
        return createDownloadLayer(mapSource, tileServer.id());
    }

    public Layer createBackgroundLayer(File backgroundMap) {
        TileRendererLayer backgroundLayer = createTileRendererLayer(new MapFile(backgroundMap), backgroundMap.getName());
        // Always render with a generic OSM theme, not whatever theme the user applied to their
        // displayed map: a themed style like a hiking/lightning theme has no rules for the plain
        // land/coastline/boundary tags in this low-detail world map and would draw nothing at all.
        backgroundLayer.setXmlRenderTheme(OSMARENDER);
        return backgroundLayer;
    }
}
