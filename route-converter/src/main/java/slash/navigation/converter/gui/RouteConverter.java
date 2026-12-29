/*
    This file is part of BaseRouteConverter.

    BaseRouteConverter is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    BaseRouteConverter is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with BaseRouteConverter; if not, write to the Free Software
    Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA  02110-1301  USA

    Copyright (C) 2007 Christian Pesch. All Rights Reserved.
*/
package slash.navigation.converter.gui;

import slash.navigation.brouter.BRouter;
import slash.navigation.converter.gui.actions.EnterApiKeyAction;
import slash.navigation.converter.gui.actions.SelectCoverageAction;
import slash.navigation.converter.gui.actions.ShowMapsAction;
import slash.navigation.converter.gui.actions.ShowPoisAction;
import slash.navigation.converter.gui.actions.ShowThemeStyleAction;
import slash.navigation.converter.gui.actions.ShowThemesAction;
import slash.navigation.converter.gui.helpers.AutomaticElevationService;
import slash.navigation.converter.gui.helpers.AutomaticGeocodingService;
import slash.navigation.converter.gui.helpers.CoverageOverlayController;
import slash.navigation.converter.gui.helpers.MapViewImplementation;
import slash.navigation.converter.gui.helpers.OverlaysMenu;
import slash.navigation.converter.gui.helpers.PoiOverlayController;
import slash.navigation.datasources.DataSource;
import slash.navigation.geonames.GeoNamesService;
import slash.navigation.googlemaps.GoogleElevationService;
import slash.navigation.googlemaps.GoogleGeocodingService;
import slash.navigation.googlemaps.GooglePlacesService;
import slash.navigation.googlemaps.GoogleRoutingService;
import slash.navigation.graphhopper.GraphHopper;
import slash.navigation.gsi.GsiElevationService;
import slash.navigation.gui.Application;
import slash.navigation.gui.notifications.NotificationManager;
import slash.navigation.hgt.HgtFiles;
import slash.navigation.hgt.HgtFilesService;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.mapview.MapView;
import slash.navigation.mapview.mapsforge.MapsforgeMapViewCallback;
import slash.navigation.mapview.mapsforge.MapsforgeMapView;
import slash.navigation.nominatim.NominatimService;
import slash.navigation.photon.PhotonService;
import slash.navigation.pois.mapsforge.MapsforgeMapGeocodingService;
import slash.navigation.pois.mapsforge.MapsforgePoiGeocodingService;
import slash.navigation.pois.mapsforge.MapsforgePoiLookup;
import slash.navigation.pois.mapsforge.MapsforgePoiOverlayService;
import slash.navigation.routing.StraightLine;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.text.MessageFormat;
import java.util.List;

import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static javax.swing.SwingUtilities.invokeLater;
import static slash.common.io.Directories.getApplicationDirectory;
import static slash.navigation.gui.helpers.WindowHelper.showError;
import static slash.navigation.converter.gui.helpers.MapViewImplementation.Mapsforge;
import static slash.navigation.download.Action.Copy;
import static slash.navigation.gui.helpers.JMenuHelper.*;
import static slash.navigation.maps.mapsforge.models.OpenStreetMap.OPENSTREETMAP_URL;

/**
 * A small graphical user interface for the route conversion based on Opensource software and free services.
 *
 * @author Christian Pesch
 */

public class RouteConverter extends BaseRouteConverter {
    private HgtFilesService hgtFilesService;
    private MapsforgeMapManager mapsforgeMapManager;
    private MapsforgePoiLookup mapsforgePoiLookup;
    private CoverageOverlayController coverageOverlayController;
    private PoiOverlayController poiOverlayController;
    private LocalMap mapAfterStart;

    public static void main(String[] args) {
        // the macOS application menu ("About X", "Quit X") otherwise shows the main
        // class name; set it before AWT initializes so it reads "RouteConverter"
        System.setProperty("apple.awt.application.name", "RouteConverter");
        launch(RouteConverter.class, asList(BaseRouteConverter.class.getPackage().getName() + ".Untranslated", "slash.navigation.converter.gui.RouteConverter"), args);
    }

    public String getEdition() {
        return "RouteConverter";
    }

    public String getEditionId() {
        return "offline";
    }

    protected void checkForGoogleMapsAPIKey() {
    }

    public List<MapViewImplementation> getAvailableMapViews() {
        return singletonList(Mapsforge);
    }

    protected void initializeServices() {
        super.initializeServices();
        hgtFilesService = new HgtFilesService(getDataSourceManager());
        mapsforgeMapManager = new MapsforgeMapManager(getDataSourceManager(), getTileServerMapManager());
        mapsforgePoiLookup = new MapsforgePoiLookup(getDataSourceManager());
        coverageOverlayController = new CoverageOverlayController();
        poiOverlayController = new PoiOverlayController(new MapsforgePoiOverlayService(mapsforgePoiLookup, mapsforgeMapManager),
                this::getMapView);
        poiOverlayController.start();
        mapAfterStart = getMapsforgeMapManager().getDisplayedMapModel().getItem();
    }

    protected void initializeActions() {
        super.initializeActions();
        getContext().getActionManager().register("show-maps", new ShowMapsAction());
        getContext().getActionManager().register("show-theme-styles", new ShowThemeStyleAction());
        getContext().getActionManager().register("show-themes", new ShowThemesAction());
        getContext().getActionManager().register("show-pois", new ShowPoisAction());
        JMenu viewMenu = findMenu(getContext().getMenuBar(), "view");
        if (viewMenu != null) {
            viewMenu.add(createItem("show-maps"), 0);
            JMenu coverageMenu = createMenu("show-coverage");
            viewMenu.add(coverageMenu, 1);
            ButtonGroup coverageGroup = new ButtonGroup();
            addCoverageMenuItem(coverageMenu, coverageGroup, "show-coverage-none", CoverageOverlayController.Category.NONE, true);
            addCoverageMenuItem(coverageMenu, coverageGroup, "show-coverage-maps", CoverageOverlayController.Category.MAPS, false);
            addCoverageMenuItem(coverageMenu, coverageGroup, "show-coverage-routing", CoverageOverlayController.Category.ROUTING, false);
            addCoverageMenuItem(coverageMenu, coverageGroup, "show-coverage-elevation", CoverageOverlayController.Category.ELEVATION, false);
            addCoverageMenuItem(coverageMenu, coverageGroup, "show-coverage-poi", CoverageOverlayController.Category.POI, false);
            viewMenu.add(createItem("show-themes"), 2);
            viewMenu.add(createItem("show-theme-styles"), 3);
            JMenu overlaysMenu = createMenu("show-overlays");
            viewMenu.add(overlaysMenu, 4);
            new OverlaysMenu(overlaysMenu, getTileServerMapManager().getAvailableOverlaysModel(), getTileServerMapManager().getAppliedOverlaysModel());
            viewMenu.add(createCheckBoxItem("show-shaded-hills", getMapPreferencesModel().getShowShadedHills()), 5);
            viewMenu.add(createCheckBoxItem("show-non-selected-positionlists", getMapPreferencesModel().getShowNonSelectedPositionListsModel()), 6);
            viewMenu.add(createItem("show-pois"), 7);
            viewMenu.add(new JPopupMenu.Separator(), 8);
        }
    }

    private void addCoverageMenuItem(JMenu menu, ButtonGroup group, String name, CoverageOverlayController.Category category, boolean selected) {
        getContext().getActionManager().register(name, new SelectCoverageAction(coverageOverlayController, category));
        JRadioButtonMenuItem item = createRadioItem(name);
        item.setSelected(selected);
        group.add(item);
        menu.add(item);
    }

    private HgtFilesService getHgtFilesService() {
        return hgtFilesService;
    }

    public MapsforgeMapManager getMapsforgeMapManager() {
        return mapsforgeMapManager;
    }

    public MapsforgePoiLookup getMapsforgePoiLookup() {
        return mapsforgePoiLookup;
    }

    public CoverageOverlayController getCoverageOverlayController() {
        return coverageOverlayController;
    }

    public PoiOverlayController getPoiOverlayController() {
        return poiOverlayController;
    }

    protected MapsforgeMapViewCallback getMapViewCallback() {
        return new MapsforgeMapViewCallbackImpl();
    }

    protected void initializeElevationServices() {
        AutomaticElevationService service = new AutomaticElevationService(getElevationServiceFacade());
        getElevationServiceFacade().addElevationService(service);
        getElevationServiceFacade().setPreferredElevationService(service);

        getHgtFilesService().initialize();
        for (HgtFiles hgtFile : getHgtFilesService().getHgtFiles()) {
            getElevationServiceFacade().addElevationService(hgtFile);
        }
        getElevationServiceFacade().addElevationService(new GsiElevationService());
        getElevationServiceFacade().addElevationService(new GoogleElevationService());
    }

    protected void updateElevationServices() {
        getHgtFilesService().dispose();
        getHgtFilesService().initialize();
        for (HgtFiles hgtFile : getHgtFilesService().getHgtFiles()) {
            getElevationServiceFacade().addElevationService(hgtFile);
        }
    }

    protected void initializeGeocodingServices() {
        AutomaticGeocodingService service = new AutomaticGeocodingService(getGeocodingServiceFacade());
        getGeocodingServiceFacade().addGeocodingService(service);
        getGeocodingServiceFacade().setPreferredGeocodingService(service);

        getGeocodingServiceFacade().addGeocodingService(new MapsforgePoiGeocodingService(getMapsforgePoiLookup(),
                getMapsforgeMapManager(), this::getMapBoundingBox));
        getGeocodingServiceFacade().addGeocodingService(new MapsforgeMapGeocodingService(getMapsforgeMapManager(),
                this::getMapBoundingBox));
        getGeocodingServiceFacade().addGeocodingService(new GeoNamesService());
        getGeocodingServiceFacade().addGeocodingService(new NominatimService());
        getGeocodingServiceFacade().addGeocodingService(new PhotonService());
        getGeocodingServiceFacade().addGeocodingService(new GoogleGeocodingService());
        getGeocodingServiceFacade().setPlaceService(new GooglePlacesService(this::getMapBoundingBox));
    }

    protected void initializeRoutingServices() {
        StraightLine straightLine = new StraightLine();
        getRoutingServiceFacade().addRoutingService(straightLine);

        BRouter router = new BRouter(getDownloadManager());
        getRoutingServiceFacade().addRoutingService(router);
        getRoutingServiceFacade().setPreferredRoutingService(router);

        GraphHopper hopper = new GraphHopper(getDownloadManager());
        getRoutingServiceFacade().addRoutingService(hopper);

        // last resort, after BRouter and GraphHopper: never preferred, only reached
        // via explicit manual selection or when both are unavailable
        getRoutingServiceFacade().addRoutingService(new GoogleRoutingService());

        configureRoutingServices();

        getNotificationManager().showNotification(BaseRouteConverter.getBundle().getString("routing-updated"),
                Application.getInstance().getContext().getActionManager().get("show-downloads"));
    }

    protected void updateRoutingServices() {
        configureRoutingServices();
    }

    private void configureRoutingServices() {
        DataSource brouterProfiles = getDataSourceManager().getDataSourceService().getDataSourceById("brouter-profiles");
        DataSource brouterSegments = getDataSourceManager().getDataSourceService().getDataSourceById("brouter-segments");
        if (brouterProfiles != null || brouterSegments != null) {
            BRouter router = getRoutingServiceFacade().getRoutingService(BRouter.class);
            router.setProfilesAndSegments(brouterProfiles, brouterSegments);
        }

        DataSource kurviger = getDataSourceManager().getDataSourceService().getDataSourceById("kurviger-graphs");
        DataSource mapsforge = getDataSourceManager().getDataSourceService().getDataSourceById("mapsforge-graphs");
        DataSource graphhopper = getDataSourceManager().getDataSourceService().getDataSourceById("graphhopper");
        if (graphhopper != null || kurviger != null || mapsforge != null) {
            GraphHopper hopper = getRoutingServiceFacade().getRoutingService(GraphHopper.class);
            try {
                hopper.setDataSources(kurviger, mapsforge, graphhopper);
            } catch (Exception e) {
                invokeLater(() -> {
                    log.warning("Could not set GraphHopper data source: " + e);
                    showError(frame, MessageFormat.format(getBundle().getString("scan-error"), e), frame.getTitle());
                });
            }
        }
    }

    protected void downloadDependencies() {
        super.downloadDependencies();

        BRouter router = getRoutingServiceFacade().getRoutingService(BRouter.class);
        router.downloadProfiles();
    }

    private NotificationManager getNotificationManager() {
        return Application.getInstance().getContext().getNotificationManager();
    }

    protected void scanLocalMapsAndThemes() {
        new Thread(() -> {
            try {
                getMapsforgeMapManager().scanMaps();
                getMapsforgeMapManager().scanThemes();

                getNotificationManager().showNotification(BaseRouteConverter.getBundle().getString("map-updated"),
                        Application.getInstance().getContext().getActionManager().get("show-maps"));
            } catch (IOException e) {
                invokeLater(() -> {
                    log.warning("Could not scan local maps and themes: " + e);
                    showError(frame, MessageFormat.format(getBundle().getString("scan-error"), e), frame.getTitle());
                });
            }

            LocalMap mapAfterScan = getMapsforgeMapManager().getDisplayedMapModel().getItem();
            if (mapAfterStart != mapAfterScan) {
                MapView mapView = getMapView();
                if (mapView instanceof MapsforgeMapView)
                    ((MapsforgeMapView) mapView).updateMapAndThemesAfterDirectoryScanning();
            }
        }, "DirectoryScanner").start();
    }

    protected void handleTileServersScanned() {
        if (getMapsforgeMapManager().isDisplayedOnlineMapMissing()) {
            getNotificationManager().showImportantNotification(BaseRouteConverter.getBundle().getString("map-no-longer-available"),
                    Application.getInstance().getContext().getActionManager().get("show-maps"));
            LocalMap openStreetMap = getMapsforgeMapManager().getAvailableOnlineMapsModel().getItemByUrl(OPENSTREETMAP_URL);
            getMapsforgeMapManager().getDisplayedMapModel().setItem(openStreetMap);
        }

        TileDownloadMap mapWithoutKey = getMapsforgeMapManager().getDisplayedMapWithoutKey();
        if (mapWithoutKey != null)
            getNotificationManager().showImportantNotification(MessageFormat.format(
                    BaseRouteConverter.getBundle().getString("map-needs-key"), mapWithoutKey.description()),
                    new EnterApiKeyAction(mapWithoutKey.getProviderId()));
    }

    protected void installBackgroundMap() {
        final File file = new File(getApplicationDirectory("maps/routeconverter"), "world.map");
        getDownloadManager().executeDownload("RouteConverter Background Map", "https://static.routeconverter.com/maps/world.map", Copy, file,
                () -> applyBackgroundMapWhenReady(file, 50));
    }

    /**
     * The map view is created asynchronously on the EDT during startup, so this download
     * callback can run before {@link #getMapView()} exists. The previous one-shot check then
     * silently dropped the background map for the whole session (no setBackgroundMap, no log).
     * Retry on the EDT until the {@link MapsforgeMapView} is available (bounded) instead of
     * racing its creation. A non-Mapsforge map view (e.g. online) has no background map.
     */
    private void applyBackgroundMapWhenReady(File file, int attemptsLeft) {
        invokeLater(() -> {
            MapView mapView = getMapView();
            if (mapView instanceof MapsforgeMapView) {
                ((MapsforgeMapView) mapView).setBackgroundMap(file);
            } else if (mapView == null && attemptsLeft > 0) {
                Timer timer = new Timer(200, e -> applyBackgroundMapWhenReady(file, attemptsLeft - 1));
                timer.setRepeats(false);
                timer.start();
            } else if (mapView == null) {
                log.warning("Map view not available after waiting; background map " + file + " not installed");
            }
        });
    }

    protected void scanRemoteMapsAndThemes() {
        getMapsforgeMapManager().scanDataSources();
    }

    protected void shutdown() {
        super.shutdown();
        getHgtFilesService().dispose();
        getMapsforgeMapManager().dispose();
    }
}
