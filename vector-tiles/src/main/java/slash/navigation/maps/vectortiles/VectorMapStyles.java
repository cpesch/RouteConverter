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

import org.mozilla.javascript.Context;
import org.mozilla.javascript.json.JsonParser;
import slash.common.io.Directories;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;

/**
 * Provides the {@link VectorMapStyle}s RouteConverter offers.
 *
 * <p>The bundled style for ViaMichelin is RouteConverter's own. Those for OpenFreeMap are copies of
 * <code>https://tiles.openfreemap.org/styles/liberty</code>, <code>bright</code> and <code>positron</code>
 * as the server sends them, under the licenses in <code>openfreemap-LICENSE.md</code>; to update one,
 * replace its file. A file of the same name in the directory <code>styles</code> of the application
 * directory replaces a bundled style, so that another style can be used without a new build.
 *
 * @author Christian Pesch
 */

public class VectorMapStyles {
    private static final Logger log = Logger.getLogger(VectorMapStyles.class.getName());

    static final String VIA_MICHELIN_ID = "viamichelin-vector";
    // Michelin changes the version within the path and removes old ones: the catalog of the tile servers
    // tells the current address, this one is used without the catalog, the preference wins over both
    static final String DEFAULT_BASE_URL = "https://prod.cdn.mappingfactory.webmichelin.com/vtg/map_26_09_2_0_0";
    static final String BASE_URL_PREFERENCE = "viaMichelinBaseUrl";

    private static final String FILE_NAME = "viamichelin.json";
    // what follows the address all files of ViaMichelin have in common
    private static final String TILES_PATH = "/tiles/";
    private static final List<String> OPEN_FREE_MAP_STYLES = List.of("Liberty", "Bright", "Positron");
    private static final String OPEN_FREE_MAP_ATTRIBUTION = "<a href=\"https://openfreemap.org\">OpenFreeMap</a> " +
            "<a href=\"https://www.openmaptiles.org/\">&copy; OpenMapTiles</a> " +
            "Data from <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a>";
    // the layers of the styles of OpenFreeMap with the names that must not be missing at the edge of a tile
    private static final List<String> OPEN_FREE_MAP_KEPT_LAYERS = List.of("label_city", "label_city_capital",
            "label_country_1", "label_country_2", "label_country_3");
    // the languages the tiles carry names for
    private static final Set<String> LANGUAGES = Set.of("ara", "deu", "ell", "eng", "fin", "fra", "gle", "hin", "ind",
            "ita", "nld", "nor", "pol", "por", "ron", "rus", "spa", "swe", "tha", "tur", "zho");

    private VectorMapStyles() {
    }

    /**
     * @return the available styles, without those that could not be loaded
     */
    public static List<VectorMapStyle> getStyles() {
        return getStyles(Directories.getApplicationDirectory(), Preferences.userNodeForPackage(VectorMapStyles.class),
                Locale.getDefault());
    }

    static List<VectorMapStyle> getStyles(File applicationDirectory, Preferences preferences, Locale locale) {
        File directory = new File(applicationDirectory, "styles");
        List<VectorMapStyle> result = new ArrayList<>();

        VectorMapStyle viaMichelin = getViaMichelin(directory, DEFAULT_BASE_URL, preferences, locale);
        if (viaMichelin != null)
            result.add(viaMichelin);

        for (String name : OPEN_FREE_MAP_STYLES) {
            String id = "openfreemap-" + name.toLowerCase(Locale.ROOT);
            String styleJson = loadStyle(directory, id + ".json");
            if (styleJson != null)
                result.add(new VectorMapStyle(id + "-vector", "OpenFreeMap " + name + " (vector)", 2, 19,
                        OPEN_FREE_MAP_ATTRIBUTION,
                        translateNames(keepInTile(styleJson, OPEN_FREE_MAP_KEPT_LAYERS), locale)));
        }
        return result;
    }

    /**
     * Marks layers of a style that is not ours, see {@link VectorMapStyle#KEEP_IN_TILE}.
     */
    static String keepInTile(String styleJson, List<String> layerIds) {
        for (String layerId : layerIds)
            styleJson = styleJson.replaceFirst("(\"id\"\\s*:\\s*\"" + Pattern.quote(layerId) + "\")",
                    "$1,\"metadata\":{\"" + VectorMapStyle.KEEP_IN_TILE + "\":true}");
        return styleJson;
    }

    private static String get(String attribute) {
        return "\\[\\s*\"get\"\\s*,\\s*\"" + Pattern.quote(attribute) + "\"\\s*]";
    }

    /**
     * The tiles of OpenFreeMap carry the names in all languages and its styles show the English ones.
     * This makes a style show the names in the language of the user. Places and waters have names in
     * about 80 languages, as far as OpenStreetMap knows them; roads only have their local, an English
     * and a German name. Without a name in the language, the local name is shown and not the English one.
     * <p>
     * The styles show a name that is not written in Latin letters twice, in Latin letters and as it is
     * written locally: here the name in the language of the user replaces the one in Latin letters,
     * unless the two would be the same, as for a Russian user in Russia.
     */
    static String translateNames(String styleJson, Locale locale) {
        String language = locale.getLanguage();
        // Norwegian Bokmal and Nynorsk share the names of Norwegian
        if (language.equals("nb") || language.equals("nn"))
            language = "no";
        // the styles are made for English
        if (!language.matches("[a-z]{2,3}") || language.equals("en"))
            return styleJson;

        String name = "[\"get\",\"name:" + language + "\"]";
        String local = "[\"get\",\"name:nonlatin\"]";
        // name_de is the German name or else the local one, also for roads
        String translated = language.equals("de") ? name + ",[\"get\",\"name_de\"]" : name;
        return styleJson
                .replaceAll(get("name_en"), Matcher.quoteReplacement(translated))
                .replaceAll(get("name:latin"), Matcher.quoteReplacement("[\"coalesce\"," + name + ",[\"get\",\"name:latin\"]]"))
                .replaceAll("\\[\\s*\"has\"\\s*,\\s*\"name:nonlatin\"\\s*]",
                        Matcher.quoteReplacement("[\"all\",[\"has\",\"name:nonlatin\"],[\"!=\"," + name + "," + local + "]]"));
    }

    /**
     * @param id      the id of a style
     * @param tileUrl the address of its tiles from the catalog of the tile servers, with any placeholders
     *                for the tile at its end
     * @return the style for this address or null, if there is none whose address can be changed
     */
    public static VectorMapStyle getStyle(String id, String tileUrl) {
        return getStyle(id, tileUrl, Directories.getApplicationDirectory(),
                Preferences.userNodeForPackage(VectorMapStyles.class), Locale.getDefault());
    }

    static VectorMapStyle getStyle(String id, String tileUrl, File applicationDirectory, Preferences preferences, Locale locale) {
        int index = tileUrl.indexOf(TILES_PATH);
        if (!VIA_MICHELIN_ID.equals(id) || !tileUrl.startsWith("https://") || index == -1)
            return null;
        return getViaMichelin(new File(applicationDirectory, "styles"), tileUrl.substring(0, index), preferences, locale);
    }

    private static VectorMapStyle getViaMichelin(File directory, String baseUrl, Preferences preferences, Locale locale) {
        String styleJson = loadStyle(directory, FILE_NAME);
        if (styleJson == null)
            return null;
        String preferred = preferences.get(BASE_URL_PREFERENCE, "").trim().replaceAll("/+$", "");
        if (!preferred.isEmpty())
            baseUrl = preferred;
        String attribution = "<a href=\"" + baseUrl + "/Terms_Of_Use_eng.html\">&copy; Michelin | &copy; 2006-2026 TomTom</a>, " +
                "relief &copy; Natural Earth";
        return new VectorMapStyle(VIA_MICHELIN_ID, "ViaMichelin (vector)", 2, 19, attribution,
                fillPlaceholders(styleJson, baseUrl, locale));
    }

    private static String fillPlaceholders(String styleJson, String baseUrl, Locale locale) {
        String language = getLanguage(locale);
        boolean supported = LANGUAGES.contains(language);
        // for other languages the local name, which the tiles only add if it differs from the English one
        return styleJson.replace("__BASE_URL__", baseUrl)
                .replace("__LANGUAGE__", supported ? language : "eng")
                .replace("__NAME_ATTRIBUTE__", supported ? "primary_name" : "main_name");
    }

    private static String getLanguage(Locale locale) {
        // Norwegian Bokmal and Nynorsk share the names of Norwegian
        if ("nb".equals(locale.getLanguage()) || "nn".equals(locale.getLanguage()))
            return "nor";
        try {
            return locale.getISO3Language();
        } catch (java.util.MissingResourceException e) {
            return "";
        }
    }

    private static String loadStyle(File directory, String fileName) {
        File override = new File(directory, fileName);
        if (override.isFile()) {
            try {
                String styleJson = Files.readString(override.toPath(), UTF_8);
                checkStyle(styleJson);
                log.info("Using map style " + override);
                return styleJson;
            } catch (IOException | RuntimeException e) {
                log.warning("Cannot use map style " + override + ", using the bundled one: " + e.getMessage());
            }
        }

        try (InputStream inputStream = requireNonNull(VectorMapStyles.class.getResourceAsStream(fileName))) {
            return new String(inputStream.readAllBytes(), UTF_8);
        } catch (IOException | RuntimeException e) {
            log.severe("Cannot load bundled map style " + fileName + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Rejects what is obviously no style, using the JSON parser of Rhino which is on the class path anyway.
     */
    static Map<?, ?> checkStyle(String styleJson) throws IOException {
        try (Context context = Context.enter()) {
            Object value = new JsonParser(context, context.initSafeStandardObjects()).parseValue(styleJson);
            if (value instanceof Map<?, ?> style && style.get("layers") instanceof List<?>)
                return style;
            throw new IOException("Not a MapLibre style: no layers");
        } catch (JsonParser.ParseException e) {
            throw new IOException("Not valid JSON: " + e.getMessage(), e);
        }
    }
}
