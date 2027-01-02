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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mapsforge.core.graphics.TileBitmap;
import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.core.model.Tile;
import org.mapsforge.map.datastore.MapDataStore;
import org.mapsforge.map.datastore.MultiMapDataStore;
import org.mapsforge.map.layer.Layer;
import org.mapsforge.map.layer.cache.TileCache;
import org.mapsforge.map.layer.download.DownloadJob;
import org.mapsforge.map.layer.download.TileDownloadLayer;
import org.mapsforge.map.layer.download.tilesource.OpenStreetMapMapnik;
import org.mapsforge.map.layer.hills.HillsRenderConfig;
import org.mapsforge.map.model.DisplayModel;
import org.mapsforge.map.model.MapViewPosition;
import org.mapsforge.map.reader.MapFile;
import org.mapsforge.map.rendertheme.XmlRenderThemeMenuCallback;
import slash.navigation.maps.item.ItemModel;
import slash.navigation.maps.vectortiles.VectorMapStyle;
import slash.navigation.maps.mapsforge.LocalTheme;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.maps.mapsforge.impl.VectorTileMap;
import slash.navigation.maps.mapsforge.models.TileServerMapSource;
import slash.navigation.maps.tileserver.TileServer;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mapsforge.map.awt.graphics.AwtGraphicFactory.INSTANCE;
import static org.mapsforge.map.rendertheme.internal.MapsforgeThemes.OSMARENDER;
import static slash.navigation.maps.mapsforge.MapType.Download;
import static slash.navigation.maps.mapsforge.MapType.Mapsforge;

public class DefaultTileLayerFactoryTest {
    @TempDir
    public File temporaryFolder;
    private File persistentTileCacheDirectory;
    private DefaultTileLayerFactory factory;

    private final MapsforgeMapManager mapManager = mock(MapsforgeMapManager.class);

    @BeforeEach
    public void setUp() throws IOException {
        persistentTileCacheDirectory = newFolder(temporaryFolder, "tiles");
        factory = createFactory();
    }

    private DefaultTileLayerFactory createFactory() {
        return createFactory(256, "auto");
    }

    private DefaultTileLayerFactory createFactory(int tileSize, String hiDpiTiles) {
        MapViewPosition mapViewPosition = new MapViewPosition(new DisplayModel());
        return new DefaultTileLayerFactory(mapManager, mapViewPosition,
                mock(HillsRenderConfig.class), mock(XmlRenderThemeMenuCallback.class), INSTANCE, tileSize, 1.0,
                (mapName, e) -> {
                }) {
            File getPersistentTileCacheDirectory() {
                return persistentTileCacheDirectory;
            }

            String getHiDpiTiles() {
                return hiDpiTiles;
            }
        };
    }

    private static TileServer hiDpiTileServer(String copyright) {
        return new TileServer("hidpi", "Test", "https://#{host}/#{zoom}/#{tilex}/#{tiley}.png",
                "https://#{host}/#{zoom}/#{tilex}/#{tiley}@2x.png", List.of("tiles.example.org"), true, 0, 18,
                copyright, "Copyright");
    }

    @Test
    public void memoryCacheIsSizedByTileSize() {
        assertEquals(TileCacheSize.getTileCount(256), createFactory(256, "auto").createFirstLevelTileCache().getCapacity());
        assertEquals(TileCacheSize.getTileCount(4096), createFactory(4096, "auto").createFirstLevelTileCache().getCapacity());
    }

    @Test
    public void persistentCacheDirectoryIsPerTileSize() {
        assertEquals(new File(new File(persistentTileCacheDirectory, "osm"), "256"),
                createFactory(256, "auto").getPersistentTileCacheDirectory("osm"));
        assertEquals(new File(new File(persistentTileCacheDirectory, "osm"), "512"),
                createFactory(512, "auto").getPersistentTileCacheDirectory("osm"));
    }

    @Test
    public void hiDpiDisplaysUseTheHiDpiPatternAndCache() {
        TileServerMapSource mapSource = new TileServerMapSource(hiDpiTileServer("cc"));

        assertEquals("hidpi@2x", createFactory(512, "auto").selectTileUrlPattern(mapSource, "hidpi"));
        assertTrue(mapSource.isHiDpi());

        assertEquals("hidpi", createFactory(256, "auto").selectTileUrlPattern(mapSource, "hidpi"));
        assertFalse(mapSource.isHiDpi());
    }

    @Test
    public void hiDpiPreferenceOverridesTheDisplay() {
        TileServerMapSource mapSource = new TileServerMapSource(hiDpiTileServer("cc"));

        assertEquals("hidpi", createFactory(512, "never").selectTileUrlPattern(mapSource, "hidpi"));
        assertFalse(mapSource.isHiDpi());
        assertEquals("hidpi@2x", createFactory(256, "always").selectTileUrlPattern(mapSource, "hidpi"));
        assertTrue(mapSource.isHiDpi());
    }

    @Test
    public void tileServersWithoutHiDpiPatternKeepTheirCache() {
        TileServerMapSource mapSource = new TileServerMapSource(tileServer());

        assertEquals("test", createFactory(512, "always").selectTileUrlPattern(mapSource, "test"));
        assertFalse(mapSource.isHiDpi());
        assertEquals("mapnik", createFactory(512, "always").selectTileUrlPattern(OpenStreetMapMapnik.INSTANCE, "mapnik"));
    }

    @Test
    public void hiDpiOverlaysAreCachedPersistentlyApart() {
        createFactory(512, "auto").createOverlayLayer(hiDpiTileServer("OpenStreetMap")).getTileCache().destroy();

        assertTrue(new File(persistentTileCacheDirectory, "hidpi@2x").isDirectory() ||
                new File(persistentTileCacheDirectory, "hidpi%402x").isDirectory());
        assertFalse(new File(persistentTileCacheDirectory, "hidpi").exists());
    }

    private static TileServer tileServer() {
        return tileServer("test", "cc");
    }

    private static TileServer tileServer(String id, String copyright) {
        return new TileServer(id, "Test", "https://{$serverpart}/{$z}/{$x}/{$y}.png", null,
                List.of("tiles.example.org"), true, 0, 18, copyright, "Copyright");
    }

    @Test
    public void openStreetMapTileServersAreCachedPersistently() {
        assertTrue(DefaultTileLayerFactory.isPersistentlyCached(OpenStreetMapMapnik.INSTANCE));
        assertTrue(DefaultTileLayerFactory.isPersistentlyCached(new TileServerMapSource(tileServer("osm", "OpenStreetMap"))));
        assertFalse(DefaultTileLayerFactory.isPersistentlyCached(new TileServerMapSource(tileServer("google", "Google"))));
        assertFalse(DefaultTileLayerFactory.isPersistentlyCached(new TileServerMapSource(tileServer())));
    }

    @Test
    public void otherTileServersKeepTheSessionCache() {
        TileDownloadLayer layer = factory.createOverlayLayer(tileServer("google", "Google"));

        assertFalse(layer.getTileCache() instanceof RefreshingTileCache);
        assertFalse(new File(persistentTileCacheDirectory, "google").exists());
    }

    @Test
    public void openStreetMapTilesSurviveARestart() throws InterruptedException {
        TileServer tileServer = tileServer("OpenStreetMap", "OpenStreetMap");
        TileServerMapSource tileSource = new TileServerMapSource(tileServer);
        DownloadJob job = new DownloadJob(new Tile(1, 2, (byte) 3, 256), tileSource);

        TileDownloadLayer before = factory.createOverlayLayer(tileServer);
        assertTrue(before.getTileCache() instanceof RefreshingTileCache);
        before.getTileCache().put(job, INSTANCE.createTileBitmap(256, true));
        before.getTileCache().destroy();
        assertTrue(new File(new File(persistentTileCacheDirectory, "OpenStreetMap"), "256").isDirectory());

        TileCache after = createFactory().createOverlayLayer(tileServer).getTileCache();
        // the persistent FileSystemTileCache reads its directory in a background thread
        for (int i = 0; i < 100 && !after.containsKey(job); i++)
            Thread.sleep(50);

        assertTrue(after.containsKey(job), "tile downloaded before the restart must be served from disk");
        assertNotNull(after.get(job));
    }

    @Test
    public void createOverlayLayerBuildsADownloadLayer() {
        TileDownloadLayer layer = factory.createOverlayLayer(tileServer());

        assertNotNull(layer);
    }

    @Test
    public void createLayerForMapDispatchesDownloadToDownloadLayer() {
        TileDownloadMap map = mock(TileDownloadMap.class);
        when(map.getType()).thenReturn(Download);
        when(map.getUrl()).thenReturn("download-cache");
        when(map.getTileSource()).thenReturn(new TileServerMapSource(tileServer()));

        Layer layer = factory.createLayerForMap(map);

        assertTrue(layer instanceof TileDownloadLayer, "Download map must produce a TileDownloadLayer");
    }

    /**
     * OutdoorActive switched the "OAC Summer"/"OSM Summer" tiles from PNG to WebP while keeping the
     * URLs ending in "t.png". ImageIO picks its decoder by magic bytes, not by file extension, so the
     * only thing needed is a WebP ImageReaderSpi on the classpath (imageio-webp, runtime scope).
     * Without it this fails with IOException("ImageIO failed to read inputStream") and the map stays blank.
     */
    @Test
    public void createTileBitmapDecodesWebpDespitePngNamedUrl() throws IOException {
        // lossy VP8 ("VP8 " fourcc) — what w0.oastatic.com actually serves
        assertDecodesAs2x2(new byte[]{
                (byte) 0x52, (byte) 0x49, (byte) 0x46, (byte) 0x46, (byte) 0x38, (byte) 0x00, (byte) 0x00, (byte) 0x00,
                (byte) 0x57, (byte) 0x45, (byte) 0x42, (byte) 0x50, (byte) 0x56, (byte) 0x50, (byte) 0x38, (byte) 0x20,
                (byte) 0x2C, (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x90, (byte) 0x01, (byte) 0x00, (byte) 0x9D,
                (byte) 0x01, (byte) 0x2A, (byte) 0x02, (byte) 0x00, (byte) 0x02, (byte) 0x00, (byte) 0x02, (byte) 0x00,
                (byte) 0x34, (byte) 0x25, (byte) 0xA0, (byte) 0x02, (byte) 0x74, (byte) 0xBA, (byte) 0x00, (byte) 0x03,
                (byte) 0x98, (byte) 0x00, (byte) 0xFE, (byte) 0xEF, (byte) 0x76, (byte) 0xD7, (byte) 0xE3, (byte) 0x79,
                (byte) 0xBC, (byte) 0xD6, (byte) 0xCE, (byte) 0x3F, (byte) 0xFE, (byte) 0xC1, (byte) 0xDF, (byte) 0xFE,
                (byte) 0x83, (byte) 0xBF, (byte) 0xFD, (byte) 0x07, (byte) 0x7F, (byte) 0xB2, (byte) 0x40, (byte) 0x00
        });
    }

    @Test
    public void createTileBitmapDecodesLosslessWebp() throws IOException {
        // lossless VP8L ("VP8L" fourcc) — a tile server may switch to it without notice
        assertDecodesAs2x2(new byte[]{
                (byte) 0x52, (byte) 0x49, (byte) 0x46, (byte) 0x46, (byte) 0x2C, (byte) 0x00, (byte) 0x00, (byte) 0x00,
                (byte) 0x57, (byte) 0x45, (byte) 0x42, (byte) 0x50, (byte) 0x56, (byte) 0x50, (byte) 0x38, (byte) 0x4C,
                (byte) 0x1F, (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x2F, (byte) 0x01, (byte) 0x40, (byte) 0x00,
                (byte) 0x00, (byte) 0x1F, (byte) 0x20, (byte) 0x10, (byte) 0x48, (byte) 0xDA, (byte) 0x1F, (byte) 0x7A,
                (byte) 0x8D, (byte) 0xF9, (byte) 0x17, (byte) 0x10, (byte) 0x14, (byte) 0xF9, (byte) 0x3F, (byte) 0xDA,
                (byte) 0xFC, (byte) 0x07, (byte) 0x5F, (byte) 0x24, (byte) 0xE0, (byte) 0x07, (byte) 0x08, (byte) 0x11,
                (byte) 0xFD, (byte) 0x0F, (byte) 0x01, (byte) 0x00
        });
    }

    private static void assertDecodesAs2x2(byte[] tileBytes) throws IOException {
        TileBitmap bitmap = INSTANCE.createTileBitmap(new ByteArrayInputStream(tileBytes), 2, false);

        assertNotNull(bitmap, "WebP-decoded tile bitmap must not be null once imageio-webp is on the classpath");
        assertEquals(2, bitmap.getWidth());
        assertEquals(2, bitmap.getHeight());
    }

    private static File newFolder(File root, String... subDirs) throws IOException {
        String subFolder = String.join("/", subDirs);
        File result = new File(root, subFolder);
        if (!result.mkdirs()) {
            throw new IOException("Couldn't create folders " + root);
        }
        return result;
    }

    @Test
    public void testPersistentTileCountShrinksWithTheTileSize() {
        assertEquals(4096, DefaultTileLayerFactory.getPersistentTileCount(256));
        assertEquals(1820, DefaultTileLayerFactory.getPersistentTileCount(384));
        assertEquals(1024, DefaultTileLayerFactory.getPersistentTileCount(512));
        assertEquals(1024, DefaultTileLayerFactory.getPersistentTileCount(768));
        assertEquals(4096, DefaultTileLayerFactory.getPersistentTileCount(128));
    }

    private static MapsforgeFileMap mapsforgeMap(String name, BoundingBox boundingBox) {
        MapFile mapFile = mock(MapFile.class);
        when(mapFile.boundingBox()).thenReturn(boundingBox);
        when(mapFile.startZoomLevel()).thenReturn((byte) 8);
        MapsforgeFileMap map = mock(MapsforgeFileMap.class);
        when(map.getType()).thenReturn(Mapsforge);
        when(map.description()).thenReturn(name);
        when(map.getUrl()).thenReturn("file:/maps/" + name);
        when(map.getMapFile()).thenReturn(mapFile);
        return map;
    }

    @SuppressWarnings("unchecked")
    @Test
    public void createLayerForMapRendersAMapSetInOneLayer() {
        LocalTheme theme = mock(LocalTheme.class);
        when(theme.getXmlRenderTheme()).thenReturn(OSMARENDER);
        ItemModel<LocalTheme> appliedThemeModel = mock(ItemModel.class);
        when(appliedThemeModel.getItem()).thenReturn(theme);
        when(mapManager.getAppliedThemeModel()).thenReturn(appliedThemeModel);
        MapsforgeFileMap germany = mapsforgeMap("germany.map", new BoundingBox(47, 5, 55, 15));
        MapsforgeFileMap austria = mapsforgeMap("austria.map", new BoundingBox(46, 9, 49, 17));

        Layer layer = factory.createLayerForMap(MapsforgeMapSet.of(List.of(germany, austria)));

        try {
            MapDataStore mapDataStore = assertInstanceOf(ReattachableTileRendererLayer.class, layer).getMapDataStore();
            assertInstanceOf(MultiMapDataStore.class, mapDataStore);
            assertEquals(new BoundingBox(46, 5, 55, 17), mapDataStore.boundingBox());
        } finally {
            layer.onDestroy();
        }
        verify(germany, never()).close();
        verify(austria, never()).close();
    }
    @Test
    public void createLayerForMapDispatchesVectorToVectorTileLayer() {
        VectorTileMap map = new VectorTileMap(vectorStyle("{}"));

        Layer layer = factory.createLayerForMap(map);

        assertInstanceOf(VectorTileLayer.class, layer);
        layer.onDestroy();
        ((VectorTileLayer) layer).getTileCache().destroy();
    }

    @Test
    public void vectorTilesAreCachedPerStyleAndRenderer() {
        String cacheId = DefaultTileLayerFactory.getVectorCacheId(vectorStyle("{\"version\":8}"));

        assertTrue(cacheId.matches("test-java\\d+-[0-9a-f]{16}"), cacheId);
        assertEquals(cacheId, DefaultTileLayerFactory.getVectorCacheId(vectorStyle("{\"version\":8}")));
        assertNotEquals(cacheId, DefaultTileLayerFactory.getVectorCacheId(vectorStyle("{\"version\": 8}")));
    }

    private static VectorMapStyle vectorStyle(String styleJson) {
        return new VectorMapStyle("test", "Test", 2, 19, "cc", styleJson);
    }
}
