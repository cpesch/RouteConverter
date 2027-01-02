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

import org.mapsforge.map.rendertheme.ExternalRenderTheme;
import slash.navigation.datasources.DataSource;
import slash.navigation.datasources.DataSourceManager;
import slash.navigation.datasources.Downloadable;
import slash.navigation.download.Download;
import slash.navigation.gui.models.FilteringTableModel;
import slash.navigation.maps.item.Item;
import slash.navigation.maps.item.ItemModel;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.vectortiles.VectorMapStyle;
import slash.navigation.maps.vectortiles.VectorMapStyles;
import slash.navigation.maps.mapsforge.helpers.ActiveTileMapPredicate;
import slash.navigation.maps.mapsforge.helpers.ThemeFiles;
import slash.navigation.maps.mapsforge.helpers.ThemeForMapMediator;
import slash.navigation.maps.mapsforge.helpers.TileServerToTileMapMediator;
import slash.navigation.maps.mapsforge.helpers.VectorTileServerMediator;
import slash.navigation.maps.mapsforge.impl.*;
import slash.navigation.maps.item.JoinedItemTableModel;
import slash.navigation.maps.mapsforge.models.OpenStreetMap;
import slash.navigation.maps.mapsforge.models.TileMapTableModel;
import slash.navigation.maps.tileserver.TileServerMapManager;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static java.util.Arrays.sort;
import static org.mapsforge.map.rendertheme.internal.MapsforgeThemes.*;
import static slash.common.helpers.ThreadHelper.invokeInAwtEventQueue;
import static slash.common.io.Directories.ensureDirectory;
import static slash.common.io.Directories.getApplicationDirectory;
import static slash.common.io.Files.*;
import static slash.common.io.Transfer.isEmpty;
import static slash.navigation.datasources.DataSourceManager.*;
import static slash.navigation.maps.mapsforge.helpers.MapUtil.removePrefix;
import static slash.navigation.maps.mapsforge.impl.MapsforgeMapSet.isMapSetUrl;
import static slash.navigation.maps.mapsforge.models.OpenStreetMap.OPENSTREETMAP_URL;
import static slash.navigation.maps.tileserver.ApiKeyResolver.KeyState.MISSING;
import static slash.navigation.maps.tileserver.TileServerMapManager.retrieveCopyrightText;

/**
 * Manages {@link LocalMap}s and {@link LocalTheme}s
 *
 * @author Christian Pesch
 */

public class MapsforgeMapManager {
    private static final Logger log = Logger.getLogger(MapsforgeMapManager.class.getName());
    private static final Preferences preferences = Preferences.userNodeForPackage(MapsforgeMapManager.class);
    private static final String MAP_DIRECTORY_PREFERENCE = "mapDirectory";
    private static final String THEME_DIRECTORY_PREFERENCE = "themeDirectory";
    private static final String DISPLAYED_MAP_PREFERENCE = "displayedMap";
    private static final String DISPLAYED_MAP_SET_PREFERENCE = "displayedMapSet";
    private static final String APPLIED_THEME_PREFERENCE = "appliedTheme";
    private static final String APPLIED_STYLE_PREFERENCE = "appliedStyle";
    private static final String MAPSFORGE_MAGIC_BYTE = "mapsforge binary OSM";
    private static final String DEFAULT_URL = "http://wiki.openstreetmap.org/wiki/Default";
    private static final String OSMARENDER_URL = "http://wiki.openstreetmap.org/wiki/Osmarender";
    private static final String MAPSFORGE_THEMES_URL = "https://github.com/mapsforge/mapsforge/blob/master/mapsforge-themes/src/main/resources/assets/mapsforge/";
    private static final OpenStreetMap OPEN_STREET_MAP = new OpenStreetMap();

    private final DataSourceManager dataSourceManager;
    private final ItemTableModel<TileDownloadMap> availableOnlineMapsModel = new TileMapTableModel();
    private final ItemTableModel<LocalMap> availableOfflineMapsModel = new ItemTableModel<>(1,
            Comparator.comparing(Item::description, String.CASE_INSENSITIVE_ORDER));
    private final JoinedItemTableModel<LocalMap> availableMapsModel = new JoinedItemTableModel<>(availableOfflineMapsModel,
            new FilteringTableModel<>(availableOnlineMapsModel, new ActiveTileMapPredicate()));
    private final ItemTableModel<LocalTheme> availableThemesModel = new ItemTableModel<>(1);
    private final ItemTableModel<ThemeStyle> availableThemeStylesModel = new ItemTableModel<>(1);
    private final ItemTableModel<ThemeStyleCategory> availableThemeStyleCategoriesModel = new ItemTableModel<>(1);
    private final ItemTableModel<RemoteMap> downloadableMapsModel = new ItemTableModel<>(3);
    private final ItemTableModel<RemoteTheme> downloadableThemesModel = new ItemTableModel<>(3);

    // the map set displayed last, it stays selectable while another map is displayed
    private final ItemTableModel<LocalMap> mapSetsModel = new ItemTableModel<>(1);
    private final JoinedItemTableModel<LocalMap> selectableMapsModel = new JoinedItemTableModel<>(mapSetsModel, availableMapsModel);

    private final ItemModel<LocalMap> displayedMapModel = new ItemModel<>(DISPLAYED_MAP_PREFERENCE, OPENSTREETMAP_URL) {
        public void setItem(LocalMap map) {
            if (map instanceof MapsforgeMapSet mapSet) {
                String urls = toStoredUrls(mapSet);
                preferences.put(DISPLAYED_MAP_SET_PREFERENCE, urls);
                updateMapSets(urls);
            }
            super.setItem(map);
        }

        protected LocalMap stringToItem(String url) {
            return isMapSetUrl(url) ? findMapSet(getStoredMapSetUrls()) : getAvailableMapsModel().getItemByUrl(url);
        }

        protected String itemToString(LocalMap map) {
            return map.getUrl();
        }
    };

    private final ItemModel<LocalTheme> appliedThemeModel = new ItemModel<>(APPLIED_THEME_PREFERENCE, OSMARENDER_URL) {
        protected LocalTheme stringToItem(String url) {
            return getAvailableThemesModel().getItemByUrl(url);
        }

        protected String itemToString(LocalTheme theme) {
            return theme.getUrl();
        }
    };

    private final ItemModel<ThemeStyle> appliedThemeStyleModel = new ItemModel<>(APPLIED_STYLE_PREFERENCE, null) {
        protected ThemeStyle stringToItem(String url) {
            return getAvailableThemeStylesModel().getItemByUrl(url);
        }

        protected String itemToString(ThemeStyle style) {
            return style.getUrl();
        }
    };

    private final Object displayedMapSetLock = new Object();
    private MapsforgeMapSet displayedMapSet;
    private ThemeForMapMediator themeForMapMediator;
    private TileServerToTileMapMediator tileServerToTileMapMediator;
    private VectorTileServerMediator vectorTileServerMediator;

    public MapsforgeMapManager(DataSourceManager dataSourceManager, TileServerMapManager tileServerMapManager) {
        this(dataSourceManager, tileServerMapManager, VectorMapStyles.getStyles());
    }

    // visible for testing
    MapsforgeMapManager(DataSourceManager dataSourceManager, TileServerMapManager tileServerMapManager,
                        List<VectorMapStyle> vectorMapStyles) {
        this.dataSourceManager = dataSourceManager;

        themeForMapMediator = new ThemeForMapMediator(this);
        tileServerToTileMapMediator = new TileServerToTileMapMediator(tileServerMapManager.getAvailableMapsModel(), availableOnlineMapsModel);
        initializeOpenStreetMap();
        initializeVectorMaps(vectorMapStyles);
        vectorTileServerMediator = new VectorTileServerMediator(tileServerMapManager.getAvailableVectorMapsModel(),
                availableOnlineMapsModel, VectorMapStyles::getStyle);
        initializeBuiltinThemes();
        availableOfflineMapsModel.addTableModelListener(e -> updateMapSets(getStoredMapSetUrls()));
    }

    public void clearThemeStyles() {
        getAvailableThemeStylesModel().clear();
        getAvailableThemeStyleCategoriesModel().clear();
    }

    public synchronized void setThemeStyles(List<ThemeStyle> themeStyles, String preferredThemeStyleUrl) {
        clearThemeStyles();

        if (themeStyles == null || themeStyles.isEmpty())
            return;

        List<ThemeStyle> styles = new ArrayList<>(themeStyles);
        styles.sort(Comparator.comparing(ThemeStyle::description));
        for (ThemeStyle themeStyle : styles)
            getAvailableThemeStylesModel().addOrUpdateItem(themeStyle);

        LocalTheme currentTheme = appliedThemeModel.getItem();
        String defaultThemeStyleUrl = themeStyles.stream().
                map(ThemeStyle::getUrl).
                filter(Predicate.isEqual(preferredThemeStyleUrl)).
                findFirst().
                orElse(themeStyles.get(0).getUrl());
        appliedThemeStyleModel.initializePreferences(currentTheme.description() + APPLIED_STYLE_PREFERENCE, defaultThemeStyleUrl);

        ThemeStyle themeStyle = getAppliedThemeStyleModel().getItem();
        if (themeStyle != null) {
            List<ThemeStyleCategory> categories = new ArrayList<>(themeStyle.getCategories());
            categories.sort(Comparator.comparing(ThemeStyleCategory::description));
            for (ThemeStyleCategory category : categories) {
                getAvailableThemeStyleCategoriesModel().addOrUpdateItem(category);
            }
        }
        // could set the applied theme style categories here later
    }

    public void dispose() {
        for(LocalMap map : availableOfflineMapsModel.getItems()) {
            map.close();
        }
        themeForMapMediator.dispose();
        themeForMapMediator = null;
        tileServerToTileMapMediator.dispose();
        tileServerToTileMapMediator = null;
        vectorTileServerMediator.dispose();
        vectorTileServerMediator = null;
    }

    public JoinedItemTableModel<LocalMap> getAvailableMapsModel() {
        return availableMapsModel;
    }

    /**
     * @return the available maps after the map set displayed last, if there is one
     */
    public JoinedItemTableModel<LocalMap> getSelectableMapsModel() {
        return selectableMapsModel;
    }

    public ItemTableModel<TileDownloadMap> getAvailableOnlineMapsModel() {
        return availableOnlineMapsModel;
    }

    public ItemTableModel<LocalMap> getAvailableOfflineMapsModel() {
        return availableOfflineMapsModel;
    }

    public ItemTableModel<RemoteMap> getDownloadableMapsModel() {
        return downloadableMapsModel;
    }

    public ItemModel<LocalMap> getDisplayedMapModel() {
        return displayedMapModel;
    }

    public ItemTableModel<LocalTheme> getAvailableThemesModel() {
        return availableThemesModel;
    }

    public ItemTableModel<RemoteTheme> getDownloadableThemesModel() {
        return downloadableThemesModel;
    }

    public ItemTableModel<ThemeStyle> getAvailableThemeStylesModel() {
        return availableThemeStylesModel;
    }

    public ItemTableModel<ThemeStyleCategory> getAvailableThemeStyleCategoriesModel() {
        return availableThemeStyleCategoriesModel;
    }

    public ItemModel<LocalTheme> getAppliedThemeModel() {
        return appliedThemeModel;
    }

    public ItemModel<ThemeStyle> getAppliedThemeStyleModel() {
        return appliedThemeStyleModel;
    }

    public String getMapsPath() {
        return preferences.get(MAP_DIRECTORY_PREFERENCE, "");
    }

    public void setMapsPath(String path) {
        preferences.put(MAP_DIRECTORY_PREFERENCE, path);
    }

    public String getThemePath() {
        return preferences.get(THEME_DIRECTORY_PREFERENCE, "");
    }

    public void setThemePath(String path) {
        preferences.put(THEME_DIRECTORY_PREFERENCE, path);
    }

    private File getDirectory(String preferencesPath, String directoryName) {
        java.io.File f = new java.io.File(preferencesPath);
        if (!isEmpty(preferencesPath) && f.exists())
            return f;
        return ensureDirectory(getApplicationDirectory(directoryName).getAbsolutePath());
    }

    public File getMapsDirectory() {
        return getDirectory(getMapsPath(), "maps");
    }

    public File getThemesDirectory() {
        return getDirectory(getThemePath(), "themes");
    }

    private static String getStoredMapSetUrls() {
        return preferences.get(DISPLAYED_MAP_SET_PREFERENCE, "");
    }

    // visible for testing
    static String toStoredUrls(MapsforgeMapSet mapSet) {
        return mapSet.getMaps().stream().map(LocalMap::getUrl).collect(Collectors.joining("\n"));
    }

    // visible for testing
    void updateMapSets(String storedUrls) {
        List<LocalMap> mapSets = findMapSet(storedUrls) instanceof MapsforgeMapSet mapSet ? List.of(mapSet) : List.of();
        if (!mapSetsModel.getItems().equals(mapSets))
            mapSetsModel.setItems(mapSets);
    }

    /**
     * The displayed map set is not in the list of the available maps: its maps are stored, so that it can be
     * restored from those that are still available.
     *
     * @param storedUrls the URLs of the maps, separated by newlines
     * @return the map set, the only map left of it or {@code null} if none of its maps is available
     */
    // visible for testing
    LocalMap findMapSet(String storedUrls) {
        List<String> urls = List.of(storedUrls.split("\n"));
        List<MapsforgeFileMap> maps = new ArrayList<>();
        for (LocalMap map : new ArrayList<>(availableOfflineMapsModel.getItems())) {
            if (map instanceof MapsforgeFileMap fileMap && urls.contains(map.getUrl()))
                maps.add(fileMap);
        }
        if (maps.size() < 2)
            return maps.isEmpty() ? null : maps.get(0);

        // always return the same instance for the same maps: the map view renders a different one anew
        synchronized (displayedMapSetLock) {
            if (displayedMapSet == null || displayedMapSet.getMaps().size() != maps.size() || !displayedMapSet.getMaps().containsAll(maps))
                displayedMapSet = MapsforgeMapSet.of(maps);
            return displayedMapSet;
        }
    }

    private void initializeOpenStreetMap() {
        availableOnlineMapsModel.addOrUpdateItem(OPEN_STREET_MAP);
    }

    // added right away, not with the asynchronously loaded tile servers, so the displayed map can be restored
    private void initializeVectorMaps(List<VectorMapStyle> vectorMapStyles) {
        for (VectorMapStyle style : vectorMapStyles)
            availableOnlineMapsModel.addOrUpdateItem(new VectorTileMap(style));
    }

    static List<VectorTheme> createBuiltinThemes() {
        // HILLSHADING is no theme of its own, it only renders hill shading
        return List.of(
                new VectorTheme("OpenStreetMap Default", DEFAULT_URL, DEFAULT),
                new VectorTheme("OpenStreetMap Osmarender", OSMARENDER_URL, OSMARENDER),
                new VectorTheme("OpenStreetMap Biker", MAPSFORGE_THEMES_URL + "biker.xml", BIKER),
                new VectorTheme("OpenStreetMap Dark", MAPSFORGE_THEMES_URL + "dark.xml", DARK),
                new VectorTheme("OpenStreetMap Indigo", MAPSFORGE_THEMES_URL + "indigo.xml", INDIGO),
                new VectorTheme("OpenStreetMap Motorider", MAPSFORGE_THEMES_URL + "motorider.xml", MOTORIDER)
        );
    }

    private void initializeBuiltinThemes() {
        for (VectorTheme theme : createBuiltinThemes())
            availableThemesModel.addOrUpdateItem(theme);
    }

    private String extractMapProvider(File mapFile) {
        String prefix = removePrefix(getMapsDirectory(), mapFile);
        int index = prefix.indexOf("/");
        return index != -1 ? prefix.substring(0, index) : prefix;
    }

    static boolean isMapsforgeMapFile(File file) {
        byte[] magicBytes = MAPSFORGE_MAGIC_BYTE.getBytes(StandardCharsets.US_ASCII);
        byte[] buffer = new byte[magicBytes.length];
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            if (raf.length() < magicBytes.length)
                return false;
            raf.readFully(buffer);
        } catch (IOException e) {
            return false;
        }
        return Arrays.equals(magicBytes, buffer);
    }

    public synchronized void scanMaps() throws IOException {
        long start = currentTimeMillis();

        File mapsDirectory = getMapsDirectory();
        List<File> mapFiles = collectFiles(mapsDirectory, DOT_MAP, DOT_MBTILES);
        List<LocalFileMap> maps = new ArrayList<>();
        for (final File file : mapFiles) {
            // avoid directory with world.map
            if(file.getParent().endsWith("routeconverter"))
                continue;

            checkFile(file);

            boolean isMapFile = getExtension(file).equals(DOT_MAP);
            if (isMapFile && !isMapsforgeMapFile(file)) {
                log.warning(format("Skipping %s since it is not a mapsforge map file", file));
                continue;
            }

            maps.add(isMapFile ?
                    new MapsforgeFileMap(removePrefix(mapsDirectory, file), file.toURI().toString(), file, extractMapProvider(file), retrieveCopyrightText("OpenStreetMap")) :
                    new MBTilesFileMap(removePrefix(mapsDirectory, file), file.toURI().toString(), file, extractMapProvider(file), retrieveCopyrightText("OpenStreetMap")));
        }
        invokeInAwtEventQueue(() -> replaceOfflineMaps(maps, displayedMapModel.getItem()));

        long end = currentTimeMillis();
        log.info(format("Collected %d map files %s from %s in %d milliseconds",
                mapFiles.size(), asLogString(mapFiles), mapsDirectory, (end - start)));
    }

    /**
     * Replaces the offline maps in one step, since every single change could make the map view render again.
     * Maps whose file hasn't changed are kept, the others are closed. The displayed map is an exception:
     * the map view might still read from it.
     */
    // visible for testing
    void replaceOfflineMaps(List<? extends LocalFileMap> scanned, LocalMap displayed) {
        List<LocalMap> before = new ArrayList<>(availableOfflineMapsModel.getItems());
        List<LocalMap> after = new ArrayList<>();
        for (LocalFileMap map : scanned)
            after.add(before.stream().
                    filter(existing -> existing instanceof LocalFileMap fileMap && fileMap.isSameFile(map)).
                    findFirst().orElse(map));
        availableOfflineMapsModel.setItems(after);

        for (LocalMap map : before) {
            boolean isDisplayed = map == displayed || displayed instanceof MapsforgeMapSet mapSet && mapSet.getMaps().contains(map);
            if (!after.contains(map) && !isDisplayed)
                map.close();
        }
    }

    public synchronized void scanThemes() throws IOException {
        invokeInAwtEventQueue(() -> {
            availableThemesModel.clear();
            initializeBuiltinThemes();
        });

        long start = currentTimeMillis();

        File themesDirectory = getThemesDirectory();
        List<File> themeFiles = collectFiles(themesDirectory, DOT_XML);
        for (final File file : themeFiles) {
            checkFile(file);
            ExternalRenderTheme renderTheme = new ExternalRenderTheme(file);
            invokeInAwtEventQueue(() ->
                availableThemesModel.addOrUpdateItem(new VectorTheme(removePrefix(themesDirectory, file),
                        file.toURI().toString(), renderTheme))
            );
        }

        long end = currentTimeMillis();
        log.info(format("Collected %d theme files %s from %s in %d milliseconds",
                themeFiles.size(), asLogString(themeFiles), themesDirectory, (end - start)));
    }

    public void scanDataSources() {
        RemoteFilesAggregator remoteFilesAggregator = new RemoteFilesAggregator(dataSourceManager);
        remoteFilesAggregator.initialize();

        List<RemoteMap> maps = remoteFilesAggregator.getMaps();
        RemoteMap[] remoteMaps = maps.toArray(new RemoteMap[0]);
        sort(remoteMaps, (Comparator<RemoteResource>) (r1, r2) ->
                (r1.getDataSource() + r1.getUrl()).compareToIgnoreCase(r2.getDataSource() + r2.getUrl()));
        for (RemoteMap remoteMap : remoteMaps)
            downloadableMapsModel.addOrUpdateItem(remoteMap);
        retainScanned(downloadableMapsModel, maps);

        List<RemoteTheme> themes = remoteFilesAggregator.getThemes();
        RemoteTheme[] remoteThemes = themes.toArray(new RemoteTheme[0]);
        sort(remoteThemes, (Comparator<RemoteResource>) (r1, r2) ->
                (r1.getDataSource() + r1.getUrl()).compareToIgnoreCase(r2.getDataSource() + r2.getUrl()));
        for (RemoteTheme remoteTheme : remoteThemes)
            downloadableThemesModel.addOrUpdateItem(remoteTheme);
        retainScanned(downloadableThemesModel, themes);
    }

    // visible for testing: drops what left the catalog since the last scan; an empty scan
    // means the catalog could not be loaded, so the list is kept as-is then
    static <T extends Item> void retainScanned(ItemTableModel<T> model, List<T> scanned) {
        if (!scanned.isEmpty())
            model.retainItems(scanned);
    }

    public void queueForDownload(List<? extends RemoteResource> resources) {
        List<Download> downloads = new ArrayList<>();
        for (RemoteResource resource : resources) {
            Downloadable downloadable = resource.getDownloadable();
            DataSource dataSource = resource.getDataSource();

            downloads.add(dataSourceManager.queueForDownload(dataSource, downloadable));
        }
        dataSourceManager.getDownloadManager().waitForCompletion(downloads);
    }

    /**
     * Returns the theme the catalog recommends for the maps of the given provider, i.e. the
     * {@code defaultTheme} of the map datasource which downloads to {@code maps/<provider>}
     *
     * @param mapProvider the top-level folder of a map below the maps directory
     * @return the description of the recommended theme or {@code null}
     */
    public String getDefaultTheme(String mapProvider) {
        if (dataSourceManager == null || mapProvider == null)
            return null;

        for (DataSource dataSource : dataSourceManager.getDataSourceService().getDataSources()) {
            String defaultTheme = dataSource.getDefaultTheme();
            if (defaultTheme != null && !defaultTheme.isEmpty() &&
                    mapProvider.equals(extractMapProvider(dataSource.getDirectory())))
                return defaultTheme;
        }
        return null;
    }

    static String extractMapProvider(String dataSourceDirectory) {
        if (dataSourceDirectory == null)
            return null;
        String directory = dataSourceDirectory.replace('\\', '/');
        String prefix = "maps/";
        if (!directory.startsWith(prefix))
            return null;
        String provider = directory.substring(prefix.length());
        int index = provider.indexOf('/');
        return index != -1 ? provider.substring(0, index) : provider;
    }

    static boolean isMissingOnlineMap(String storedUrl, Collection<String> availableUrls, String defaultUrl) {
        return storedUrl != null && !storedUrl.equals(defaultUrl) && !storedUrl.startsWith("file:") && !isMapSetUrl(storedUrl) &&
                !availableUrls.contains(storedUrl);
    }

    public boolean isDisplayedOnlineMapMissing() {
        // the vector maps are built in and say nothing about whether the tile servers have been loaded
        List<TileDownloadMap> onlineMaps = availableOnlineMapsModel.getItems().stream().
                filter(map -> !(map instanceof VectorTileMap)).
                toList();
        if (onlineMaps.size() == 1 && OPENSTREETMAP_URL.equals(onlineMaps.get(0).getUrl()))
            return false;

        List<String> availableUrls = new ArrayList<>();
        for (int i = 0; i < availableMapsModel.getRowCount(); i++)
            availableUrls.add(availableMapsModel.getItem(i).getUrl());

        return isMissingOnlineMap(displayedMapModel.getStoredValue(), availableUrls, OPENSTREETMAP_URL);
    }

    /**
     * @return the displayed online map if it needs an API key and none is stored, else null
     */
    public TileDownloadMap getDisplayedMapWithoutKey() {
        return onlineMapWithoutKey(displayedMapModel.getItem());
    }

    static TileDownloadMap onlineMapWithoutKey(LocalMap map) {
        return map instanceof TileDownloadMap onlineMap && onlineMap.getKeyState() == MISSING ? onlineMap : null;
    }

    public void delete(List<? extends LocalMap> maps) throws IOException {
        LocalMap displayed = displayedMapModel.getItem();

        for (final LocalMap map : maps) {
            map.delete();

            invokeInAwtEventQueue(() -> availableOfflineMapsModel.removeItem(map));
        }

        // a map set that loses some of its maps shows the others
        if (maps.contains(displayed)) {
            invokeInAwtEventQueue(() -> displayedMapModel.setItem(OPEN_STREET_MAP));
        }
    }

    /**
     * Built-in themes are part of the program, only themes from the themes directory can be deleted.
     */
    public static boolean isDeletable(LocalTheme theme) {
        return theme.getUrl().startsWith("file:");
    }

    public void deleteThemes(List<? extends LocalTheme> themes) throws IOException {
        for (LocalTheme theme : themes) {
            if (!isDeletable(theme))
                throw new IllegalArgumentException("Cannot delete built-in theme " + theme);
        }

        // switch before the files disappear, since the map is still drawn with them
        LocalTheme applied = appliedThemeModel.getItem();
        if (applied != null && themes.stream().anyMatch(theme -> theme.getUrl().equals(applied.getUrl())))
            invokeInAwtEventQueue(() -> appliedThemeModel.setItem(availableThemesModel.getItemByUrl(OSMARENDER_URL)));

        for (LocalTheme theme : themes) {
            File themeFile = new File(URI.create(theme.getUrl()));
            List<File> files = ThemeFiles.collectFilesToDelete(getThemesDirectory(), themeFile);

            recursiveDelete(themeFile);
            invokeInAwtEventQueue(() -> removeTheme(theme.getUrl()));

            for (File file : files)
                recursiveDelete(file);
            log.info(format("Deleted theme %s with files %s", theme.description(), asLogString(files)));
        }
    }

    private void removeTheme(String url) {
        // a scan may have replaced the item in the meantime
        LocalTheme theme = availableThemesModel.getItemByUrl(url);
        if (theme != null)
            availableThemesModel.removeItem(theme);
    }
}
