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

package slash.navigation.maps.mapsforge;

import org.junit.jupiter.api.Test;
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.maps.mapsforge.impl.VectorTheme;
import slash.navigation.maps.mapsforge.models.OpenStreetMap;
import slash.navigation.maps.mapsforge.models.TileServerMapSource;
import slash.navigation.maps.tileserver.ApiKeyProvider;
import slash.navigation.maps.tileserver.TileServer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mapsforge.map.rendertheme.internal.MapsforgeThemes.HILLSHADING;
import static slash.navigation.maps.mapsforge.MapsforgeMapManager.createBuiltinThemes;
import static slash.navigation.maps.mapsforge.MapsforgeMapManager.isDeletable;
import static slash.navigation.maps.mapsforge.MapsforgeMapManager.isMapsforgeMapFile;
import static slash.navigation.maps.mapsforge.MapsforgeMapManager.isMissingOnlineMap;
import static slash.navigation.maps.mapsforge.MapsforgeMapManager.onlineMapWithoutKey;

public class MapsforgeMapManagerTest {
    private static final String DEFAULT_URL = "https://openstreetmap.org/tiles";

    private File writeFile(String content) throws IOException {
        File file = File.createTempFile("MapsforgeMapManagerTest", ".map");
        file.deleteOnExit();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.US_ASCII));
        }
        return file;
    }

    @Test
    public void testMapsforgeHeaderIsRecognized() throws IOException {
        File file = writeFile("mapsforge binary OSM" + "some more padding bytes to simulate a real map file");
        assertTrue(isMapsforgeMapFile(file));
    }

    @Test
    public void testHtmlPageIsNotRecognized() throws IOException {
        File file = writeFile("<!doctype html><html><head></head><body>error</body></html>");
        assertFalse(isMapsforgeMapFile(file));
    }

    @Test
    public void testEmptyFileIsNotRecognized() throws IOException {
        File file = writeFile("");
        assertFalse(isMapsforgeMapFile(file));
    }

    @Test
    public void testNonExistentFileIsNotRecognized() {
        File file = new File("does/not/exist.map");
        assertFalse(isMapsforgeMapFile(file));
    }

    @Test
    public void testNullStoredIsNotMissing() {
        assertFalse(isMissingOnlineMap(null, Collections.emptyList(), DEFAULT_URL));
    }

    @Test
    public void testStoredEqualsDefaultIsNotMissing() {
        assertFalse(isMissingOnlineMap(DEFAULT_URL, Collections.emptyList(), DEFAULT_URL));
    }

    @Test
    public void testStoredFileUrlIsNotMissing() {
        assertFalse(isMissingOnlineMap("file:/x.map", Collections.emptyList(), DEFAULT_URL));
    }

    @Test
    public void testStoredAvailableIsNotMissing() {
        assertFalse(isMissingOnlineMap("https://a/tiles", asList("https://a/tiles"), DEFAULT_URL));
    }

    @Test
    public void testStoredNotAvailableIsMissing() {
        assertTrue(isMissingOnlineMap("https://gone/tiles", asList("https://a/tiles"), DEFAULT_URL));
    }

    private static TileDownloadMap onlineMap(ApiKeyProvider provider) {
        TileServer server = new TileServer("test", "Test", "https://#{host}/#{zoom}/#{tilex}/#{tiley}.png", null,
                List.of("tiles.example.org"), true, 0, 18, "copyright", "copyright", provider);
        return new TileDownloadMap("Test", "test", true, new TileServerMapSource(server), "copyright");
    }

    // the id has no stored key: tests must not depend on the keys of the user who runs them
    private static ApiKeyProvider provider(boolean keyOptional) {
        return new ApiKeyProvider("mapsforge-map-manager-test", "Test", "apikey", "query", null, null, null, null, keyOptional);
    }

    @Test
    public void testOnlineMapThatNeedsAKeyIsWithoutKey() {
        TileDownloadMap map = onlineMap(provider(false));
        assertSame(map, onlineMapWithoutKey(map));
    }

    @Test
    public void testOnlineMapWithWatermarkIsNotWithoutKey() {
        assertNull(onlineMapWithoutKey(onlineMap(provider(true))));
    }

    @Test
    public void testOtherMapsAreNotWithoutKey() {
        assertNull(onlineMapWithoutKey(onlineMap(null)));
        assertNull(onlineMapWithoutKey(new OpenStreetMap()));
        assertNull(onlineMapWithoutKey(null));
    }

    @Test
    public void testAllMapsforgeThemesAreBuiltin() {
        Set<MapsforgeThemes> expected = EnumSet.allOf(MapsforgeThemes.class);
        expected.remove(HILLSHADING);

        Set<Object> actual = new HashSet<>();
        for (VectorTheme theme : createBuiltinThemes())
            actual.add(theme.getXmlRenderTheme());
        assertEquals(expected, actual);
    }

    @Test
    public void testBuiltinThemesHaveUniqueDescriptionsAndUrls() {
        List<VectorTheme> themes = createBuiltinThemes();
        Set<String> descriptions = new HashSet<>();
        Set<String> urls = new HashSet<>();
        for (VectorTheme theme : themes) {
            descriptions.add(theme.description());
            urls.add(theme.getUrl());
        }
        assertEquals(themes.size(), descriptions.size());
        assertEquals(themes.size(), urls.size());
    }

    @Test
    public void testBuiltinThemesAreNotDeletable() {
        for (VectorTheme theme : createBuiltinThemes())
            assertFalse(isDeletable(theme), theme.description());
    }

    @Test
    public void testThemeFromFileIsDeletable() {
        File file = new File("themes/provider/Theme.xml");
        assertTrue(isDeletable(new VectorTheme("provider/Theme.xml", file.toURI().toString(), null)));
    }

    @Test
    public void testBuiltinThemesAreReadable() throws IOException {
        for (VectorTheme theme : createBuiltinThemes()) {
            try (InputStream stream = theme.getXmlRenderTheme().getRenderThemeAsStream()) {
                assertNotNull(stream, theme.description());
            }
        }
    }
}
