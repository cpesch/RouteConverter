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
package slash.navigation.maps.vectortiles;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static java.util.Locale.GERMANY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link VectorMapStyles}.
 *
 * @author Christian Pesch
 */

public class VectorMapStylesTest {
    @TempDir
    File applicationDirectory;

    private VectorMapStyle getStyle(Locale locale) {
        List<VectorMapStyle> styles = VectorMapStyles.getStyles(applicationDirectory, locale);
        assertEquals(3, styles.size());
        return styles.get(0);
    }

    private void writeOverride(String json) throws IOException {
        File directory = new File(applicationDirectory, "styles");
        assertTrue(directory.mkdirs());
        Files.writeString(new File(directory, "openfreemap-liberty.json").toPath(), json);
    }

    @Test
    public void testStylesOfOpenFreeMap() throws IOException {
        List<VectorMapStyle> styles = VectorMapStyles.getStyles(applicationDirectory, GERMANY);

        assertEquals(List.of("openfreemap-liberty-vector", "openfreemap-bright-vector", "openfreemap-positron-vector"),
                styles.stream().map(VectorMapStyle::id).toList());
        assertEquals(List.of("OpenFreeMap Liberty (vector)", "OpenFreeMap Bright (vector)", "OpenFreeMap Positron (vector)"),
                styles.stream().map(VectorMapStyle::description).toList());
        for (VectorMapStyle style : styles) {
            assertTrue(style.attribution().contains("OpenFreeMap") && style.attribution().contains("OpenMapTiles") &&
                    style.attribution().contains("OpenStreetMap"), style.attribution());
            Map<?, ?> document = VectorMapStyles.checkStyle(style.styleJson());
            // the names of countries and cities are kept at the edges of tiles
            List<?> kept = ((List<?>) document.get("layers")).stream().map(layer -> (Map<?, ?>) layer)
                    .filter(layer -> layer.get("metadata") instanceof Map<?, ?> metadata && Boolean.TRUE.equals(metadata.get(VectorMapStyle.KEEP_IN_TILE)))
                    .map(layer -> layer.get("id")).toList();
            assertEquals(List.of("label_city", "label_city_capital", "label_country_3", "label_country_2", "label_country_1"), kept, style.id());
        }
    }

    private static final String TEXT_FIELD = "[\"case\",[\"has\",\"name:nonlatin\"],[\"concat\",[\"get\",\"name:latin\"],\"\\n\"," +
            "[\"get\",\"name:nonlatin\"]],[\"coalesce\",[\"get\",\"name_en\"],[\"get\",\"name\"]]]";

    @Test
    public void testTranslateNames() {
        assertEquals("[\"case\",[\"all\",[\"has\",\"name:nonlatin\"],[\"!=\",[\"get\",\"name:fr\"],[\"get\",\"name:nonlatin\"]]]," +
                        "[\"concat\",[\"coalesce\",[\"get\",\"name:fr\"],[\"get\",\"name:latin\"]],\"\\n\",[\"get\",\"name:nonlatin\"]]," +
                        "[\"coalesce\",[\"get\",\"name:fr\"],[\"get\",\"name\"]]]",
                VectorMapStyles.translateNames(TEXT_FIELD, Locale.FRANCE));
        // German names also for roads, which have no name:de
        assertTrue(VectorMapStyles.translateNames(TEXT_FIELD, GERMANY)
                .endsWith("[\"coalesce\",[\"get\",\"name:de\"],[\"get\",\"name_de\"],[\"get\",\"name\"]]]"));
        assertTrue(VectorMapStyles.translateNames(TEXT_FIELD, Locale.forLanguageTag("nb-NO")).contains("\"name:no\""));
        // however the file is formatted
        assertEquals("[\"get\",\"name:it\"]", VectorMapStyles.translateNames("[ \"get\",\n  \"name_en\" ]", Locale.ITALY));
        // the styles are English
        assertEquals(TEXT_FIELD, VectorMapStyles.translateNames(TEXT_FIELD, Locale.UK));
        assertEquals(TEXT_FIELD, VectorMapStyles.translateNames(TEXT_FIELD, Locale.ROOT));
    }

    @Test
    public void testStylesOfOpenFreeMapInTheLanguageOfTheUser() throws IOException {
        for (VectorMapStyle style : VectorMapStyles.getStyles(applicationDirectory, GERMANY)) {
            VectorMapStyles.checkStyle(style.styleJson());
            assertTrue(style.styleJson().contains("\"name:de\""), style.id());
            assertFalse(style.styleJson().contains("\"name_en\""), style.id());
        }
        for (VectorMapStyle style : VectorMapStyles.getStyles(applicationDirectory, Locale.US))
            assertTrue(style.styleJson().contains("\"name_en\"") && !style.styleJson().contains("\"name:en\""), style.id());
    }

    @Test
    public void testKeepInTile() {
        assertEquals("[{\"id\":\"a\",\"metadata\":{\"routeconverter:keep-in-tile\":true},\"type\":\"symbol\"},{\"id\": \"ab\"}]",
                VectorMapStyles.keepInTile("[{\"id\":\"a\",\"type\":\"symbol\"},{\"id\": \"ab\"}]", List.of("a", "missing")));
    }

    @Test
    public void testEveryLayerHasAnExistingSourceAndAUniqueId() throws IOException {
        for (VectorMapStyle mapStyle : VectorMapStyles.getStyles(applicationDirectory, GERMANY)) {
            Map<?, ?> style = VectorMapStyles.checkStyle(mapStyle.styleJson());
            Map<?, ?> sources = (Map<?, ?>) style.get("sources");
            List<?> layers = (List<?>) style.get("layers");

            for (Object item : layers) {
                Map<?, ?> layer = (Map<?, ?>) item;
                if (!"background".equals(layer.get("type")))
                    assertTrue(sources.containsKey(layer.get("source")), "no source for " + layer.get("id") + " of " + mapStyle.id());
            }
            assertEquals(layers.size(), layers.stream().map(layer -> ((Map<?, ?>) layer).get("id")).distinct().count(), mapStyle.id());
        }
    }

    @Test
    public void testFileInApplicationDirectoryWins() throws IOException {
        String json = "{\"version\":8,\"sources\":{},\"layers\":[]}";
        writeOverride(json);

        assertEquals(json, getStyle(GERMANY).styleJson());
    }

    @Test
    public void testBrokenFileFallsBackToBundledStyle() throws IOException {
        writeOverride("{\"version\":8,\"layers\":[");

        assertTrue(getStyle(GERMANY).styleJson().contains("\"openmaptiles\""));
    }

    @Test
    public void testFileWithoutLayersFallsBackToBundledStyle() throws IOException {
        writeOverride("{\"message\":\"Not Found\"}");

        assertTrue(getStyle(GERMANY).styleJson().contains("\"openmaptiles\""));
    }
}
