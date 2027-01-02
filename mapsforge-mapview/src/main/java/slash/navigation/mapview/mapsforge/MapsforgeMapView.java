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
package slash.navigation.mapview.mapsforge;

import org.mapsforge.core.graphics.Bitmap;
import org.mapsforge.core.graphics.Paint;
import org.mapsforge.core.model.Dimension;
import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.MapPosition;
import org.mapsforge.core.util.Parameters;
import org.mapsforge.map.awt.graphics.AwtBitmap;
import org.mapsforge.map.layer.*;
import org.mapsforge.map.layer.download.TileDownloadLayer;
import org.mapsforge.map.layer.hills.*;
import org.mapsforge.map.layer.overlay.Marker;
import org.mapsforge.map.layer.renderer.TileRendererLayer;
import org.mapsforge.map.model.DisplayModel;
import org.mapsforge.map.model.MapViewDimension;
import org.mapsforge.map.model.MapViewPosition;
import org.mapsforge.map.model.common.Observer;
import org.mapsforge.map.rendertheme.XmlRenderThemeMenuCallback;
import org.mapsforge.map.rendertheme.XmlRenderThemeStyleLayer;
import org.mapsforge.map.rendertheme.XmlRenderThemeStyleMenu;
import org.mapsforge.map.scalebar.DefaultMapScaleBar;
import org.mapsforge.map.scalebar.ImperialUnitAdapter;
import org.mapsforge.map.scalebar.MetricUnitAdapter;
import org.mapsforge.map.scalebar.NauticalUnitAdapter;
import org.mapsforge.map.util.MapViewProjection;
import org.mapsforge.map.view.MapView;
import slash.common.io.TokenReplacingReader;
import slash.common.io.TokenResolver;
import slash.common.io.Transfer;
import slash.navigation.base.BaseRoute;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.common.UnitSystem;
import slash.navigation.converter.gui.models.*;
import slash.navigation.elevation.ElevationService;
import slash.navigation.gui.Application;
import slash.navigation.gui.actions.ActionManager;
import slash.navigation.gui.actions.FrameAction;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.ThemeStyle;
import slash.navigation.mapview.BaseMapView;
import slash.navigation.mapview.MapViewCallback;
import slash.navigation.mapview.PoiMarker;
import slash.navigation.mapview.mapsforge.helpers.*;
import slash.navigation.mapview.mapsforge.lines.Polyline;
import slash.navigation.mapview.mapsforge.models.ThemeStyleImpl;
import slash.navigation.mapview.mapsforge.overlays.CoverageOverlay;
import slash.navigation.mapview.mapsforge.overlays.DraggableMarker;
import slash.navigation.mapview.mapsforge.overlays.OverlayManager;
import slash.navigation.mapview.mapsforge.renderer.NonSelectedPositionListsRenderer;
import slash.navigation.mapview.mapsforge.renderer.PoiOverlayRenderer;
import slash.navigation.mapview.mapsforge.renderer.RouteRenderer;
import slash.navigation.mapview.mapsforge.renderer.TrackRenderer;
import slash.navigation.mapview.mapsforge.tiles.DefaultTileLayerFactory;
import slash.navigation.mapview.mapsforge.tiles.TileLayerFactory;
import slash.navigation.mapview.mapsforge.tiles.VectorTileLayer;
import slash.navigation.mapview.mapsforge.updater.*;

import javax.swing.*;
import javax.swing.event.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

import static java.awt.event.InputEvent.CTRL_DOWN_MASK;
import static slash.common.system.Platform.isWindows;
import static slash.navigation.gui.helpers.UIHelper.getLookAndFeelScale;
import static java.awt.event.KeyEvent.*;
import static java.lang.Integer.MAX_VALUE;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW;
import static javax.swing.KeyStroke.getKeyStroke;
import static javax.swing.SwingUtilities.invokeLater;
import static javax.swing.event.TableModelEvent.*;
import static org.mapsforge.core.graphics.Color.BLUE;
import static org.mapsforge.core.util.LatLongUtils.zoomForBounds;
import static org.mapsforge.map.scalebar.DefaultMapScaleBar.ScaleBarMode.SINGLE;
import static slash.common.helpers.ThreadHelper.invokeInAwtEventQueue;
import static slash.common.type.HexadecimalNumber.encodeInt;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.common.BoundingBox.asBoundingBox;
import static slash.navigation.common.TransformUtil.delta;
import static slash.navigation.common.TransformUtil.isPositionInChina;
import static slash.navigation.converter.gui.models.FixMapMode.Yes;
import static slash.navigation.converter.gui.models.PositionColumns.*;
import static slash.navigation.gui.events.IgnoreEvent.isIgnoreEvent;
import static slash.navigation.gui.helpers.JMenuHelper.createItem;
import static slash.navigation.gui.helpers.JTableHelper.isFirstToLastRow;
import static slash.navigation.maps.mapsforge.MapType.Mapsforge;
import static slash.navigation.maps.mapsforge.helpers.MapUtil.toBoundingBox;
import static slash.navigation.mapview.mapsforge.AwtGraphicMapView.GRAPHIC_FACTORY;
import static slash.navigation.mapview.mapsforge.helpers.ColorHelper.asAlpha;
import static slash.navigation.mapview.mapsforge.helpers.GroupLayerHelper.addToGroupLayer;
import static slash.navigation.mapview.mapsforge.helpers.GroupLayerHelper.getLayers;
import static slash.navigation.mapview.mapsforge.helpers.GroupLayerHelper.removeFromGroupLayer;
import static slash.navigation.mapview.mapsforge.helpers.MapViewCalculations.collectBoundingPositions;
import static slash.navigation.mapview.mapsforge.helpers.MapViewCalculations.computeAddRow;
import static slash.navigation.mapview.mapsforge.helpers.MapViewCalculations.thresholdForPixel;
import static slash.navigation.mapview.mapsforge.helpers.SVGHelper.getResourceBitmap;
import static slash.navigation.mapview.mapsforge.helpers.SVGHelper.removeDocument;
import static slash.navigation.mapview.mapsforge.helpers.WithLayerHelper.*;
import static slash.navigation.mapview.mapsforge.models.LocalNames.MAP;

/**
 * Implementation for a component that displays the positions of a position list on a map
 * using the rewrite branch of the mapsforge project.
 *
 * @author Christian Pesch
 */

public class MapsforgeMapView extends BaseMapView {
    private static final Preferences preferences = Preferences.userNodeForPackage(MapsforgeMapView.class);
    private static final Logger log = Logger.getLogger(MapsforgeMapView.class.getName());

    private static final long VECTOR_TILE_CLOSE_TIMEOUT_MILLIS = 2_000;
    private static final String READ_BUFFER_SIZE_PREFERENCE = "readBufferSize";
    private static final String FIRST_LEVEL_TILE_CACHE_SIZE_PREFERENCE = "firstLevelTileCacheSize";
    private static final String SECOND_LEVEL_TILE_CACHE_SIZE_PREFERENCE = "secondLevelTileCacheSize";
    private static final String DEVICE_SCALE_FACTOR = "mapScaleFactor";
    private static final int SCROLL_DIFF_IN_PIXEL = 100;
    private static final int MINIMUM_VISIBLE_BORDER_IN_PIXEL = 20;
    private static final int SELECTION_CIRCLE_IN_PIXEL = 15;
    private static final byte MINIMUM_ZOOM_LEVEL = 2;
    private static final byte MAXIMUM_ZOOM_LEVEL = 22;
    // where no map is displayed, only the coast lines of the background map help to find one's bearings
    private static final byte MAXIMUM_UNCOVERED_BORDER_ZOOM_LEVEL = 7;
    // a route fit is redone once more if the map dimension changes within this window after it,
    // to catch a layout still settling (issue #274); a later resize, or any zoom the user did in
    // the meantime, must not trigger another fit
    private static final long REFIT_WINDOW_MILLIS = 2000;

    private PositionsModel positionsModel;
    private PositionListsModel positionListsModel;
    private MapPreferencesModel preferencesModel;
    private MapsforgeMapViewCallback mapViewCallback;
    private NonSelectedPositionListsRenderer nonSelectedPositionListsRenderer;
    private PoiOverlayRenderer poiOverlayRenderer;

    private final TableModelListener positionsModelListener = new PositionsModelListener();
    private final ListDataListener positionListsModelListener = new PositionListsModelListener();
    private final ListDataListener characteristicsModelListener = new CharacteristicsModelListener();
    private final ChangeListener routingPreferencesListener = e -> {
        if (positionsModel.getRoute().getCharacteristics().equals(Route))
            replaceRoute();
    };
    private final ChangeListener unitSystemListener = e -> handleUnitSystem();
    private final ChangeListener showCoordinatesListener = e ->
            this.mapViewCoordinateDisplayer.setShowCoordinates(preferencesModel.getShowCoordinatesModel().getBoolean());
    private final ChangeListener repaintPositionListListener = e -> {
        synchronized (MapsforgeMapView.this) {
            this.waypointIcon = null;
        }
        replaceRoute();
        // line widths apply to the gray set, too
        updateNonSelectedPositionLists();
    };
    private final ChangeListener displayedMapListener = e ->
            handleMapAndThemeUpdate(true, !isVisible(this.mapView.getModel().mapViewPosition.getCenter()));
    private final ChangeListener appliedThemeListener = e -> handleMapAndThemeUpdate(false, false);
    private final ChangeListener appliedThemeStyleListener = e -> handleMapAndThemeUpdate(false, false);
    private final TableModelListener appliedOverlayListener = e -> {
        switch (e.getType()) {
            case INSERT -> this.overlayManager.insert(e.getFirstRow(), e.getLastRow());
            case DELETE -> this.overlayManager.delete(e.getFirstRow(), e.getLastRow());
            default -> {
                // an updated overlay keeps its layer
            }
        }
    };
    private final TableModelListener availableMapsListener = e -> {
        // The online tile-server list loads asynchronously (scanTileServers) after
        // the first render, so at startup a persisted online map isn't resolvable
        // yet and the displayed-map model falls back to the OpenStreetMap default.
        // Once the list arrives, re-apply the persisted selection if it now
        // resolves to a map that isn't the one currently on screen. Mirrors the
        // offline re-scan re-apply in RouteConverter#scanLocalMapsAndThemes.
        if (this.mapsToLayers.isEmpty())
            return; // not rendered yet — the first render applies what resolves
        LocalMap displayed = getMapManager().getDisplayedMapModel().getItem();
        if (displayed != null && !this.mapsToLayers.containsKey(displayed))
            handleMapAndThemeUpdate(false, false);
    };
    private final ChangeListener shadedHillsListener = e -> {
        handleShadedHills();
        handleMapAndThemeUpdate(false, false);
    };
    private final ChangeListener showNonSelectedPositionListsListener = e -> updateNonSelectedPositionLists();

    private MapSelector mapSelector;
    private AwtGraphicMapView mapView;
    private MapViewMoverAndZoomer mapViewMoverAndZoomer;
    private final MapViewCoordinateDisplayer mapViewCoordinateDisplayer = new MapViewCoordinateDisplayer();
    private final BorderPainter borderPainter = new BorderPainter();
    private final MagnifierPainter magnifierPainter = new MagnifierPainter();
    private Layer currentCoverageOverlay;
    private RouteRenderer routeRenderer;
    private TrackRenderer trackRenderer;
    private TileLayerFactory tileLayerFactory;
    private OverlayManager overlayManager;
    private Layer backgroundLayer;
    private final GroupLayer trackLayer = new GroupLayer();
    private final DelegatingShadeTileSource shadeTileSource = new DelegatingShadeTileSource();
    private final HillsRenderConfig hillsRenderConfig = new HillsRenderConfig(shadeTileSource);
    private final GroupLayer selectionLayer = new GroupLayer();
    private SelectionUpdater selectionUpdater;
    private EventMapUpdater routeUpdater, trackUpdater, waypointUpdater;
    private UpdateDecoupler updateDecoupler;
    private final GroupLayer waypointLayer = new GroupLayer();

    // the most recent route fit that a still-settling layout (e.g. macOS) may need repeating; the
    // five fields are set together by fitAndCenter(), never cleared after a successful refit since
    // the layout may settle in more than one step, and pendingFitTimestamp is never touched by
    // refitAfterResize() -- so the re-fit window is always measured from the original fit, however
    // many resizes arrive while it is pending
    private org.mapsforge.core.model.BoundingBox pendingFitBoundingBox;
    private byte pendingFitZoomLevel;
    private byte pendingFitMaximumZoomLevel;
    private LatLong pendingFitCenter;
    private long pendingFitTimestamp;

    // a fit requested before the map got its first dimension, e.g. for a file that is loaded during
    // startup; refitAfterResize() carries it out unless the user moved the map in the meantime
    private DeferredFit deferredFit;

    private record DeferredFit(BoundingBox boundingBox, boolean alwaysRecenter, byte maximumZoomLevel) {
    }

    // initialization

    public void initialize(PositionsModel positionsModel,
                           PositionListsModel positionListsModel,
                           MapPreferencesModel preferencesModel,
                           MapViewCallback mapViewCallback) {
        this.positionsModel = positionsModel;
        this.positionListsModel = positionListsModel;
        this.preferencesModel = preferencesModel;
        this.mapViewCallback = (MapsforgeMapViewCallback) mapViewCallback;

        this.selectionUpdater = new SelectionUpdater(positionsModel, new SelectionOperation() {
            private Bitmap markerIcon;

            // created on demand and retried after a failure: an icon that failed to load once
            // used to leave the session with markers that cannot be drawn or tapped at all
            private synchronized Bitmap getMarkerIcon() {
                if (markerIcon == null) {
                    try {
                        markerIcon = createIcon("marker.svg", MARKER_ICON_HASH, 32, 54);
                    } catch (IOException e) {
                        log.severe("Cannot create marker icon: " + e);
                    }
                }
                return markerIcon;
            }

            private Marker createMarker(PositionWithLayer positionWithLayer, LatLong latLong) {
                return new DraggableMarker(MapsforgeMapView.this, positionWithLayer, latLong, getMarkerIcon(), 0, -25);
            }

            public void add(List<PositionWithLayer> positionWithLayers) {
                LatLong center = null;
                synchronized (selectionLayer) {
                    List<Layer> markers = new ArrayList<>(positionWithLayers.size());
                    for (final PositionWithLayer positionWithLayer : positionWithLayers) {
                        if (!positionWithLayer.hasCoordinates())
                            continue;
                        LatLong latLong = asLatLong(positionWithLayer.getPosition());
                        Marker marker = createMarker(positionWithLayer, latLong);
                        positionWithLayer.setLayer(marker);
                        markers.add(marker);
                        center = latLong;
                    }
                    addToGroupLayer(selectionLayer, getDisplayModel(), markers);
                }
                selectionLayer.requestRedraw();
                if (center != null)
                    setCenter(center, false);
            }

            public void remove(List<PositionWithLayer> positionWithLayers) {
                synchronized (selectionLayer) {
                    if (positionWithLayers.size() == selectionLayer.layers.size()) {
                        selectionLayer.layers.clear();
                    } else {
                        // ArrayList#removeAll(Collection) is O(n) only if the argument's
                        // contains() is O(1) -- a plain List here would degrade back to
                        // O(n*m), so collect into a Set first
                        Set<Layer> toRemove = new HashSet<>(positionWithLayers.size());
                        for (PositionWithLayer positionWithLayer : positionWithLayers) {
                            Layer layer = positionWithLayer.getLayer();
                            if (layer != null)
                                toRemove.add(layer);
                            else
                                log.warning("Could not find layer to remove for " + positionWithLayer);
                        }
                        selectionLayer.layers.removeAll(toRemove);
                    }
                    // Clear the layer references inside the synchronized block to ensure
                    // atomicity with the layer removal - prevents race conditions where
                    // mouse events could access PositionWithLayer objects with stale layer refs
                    for (PositionWithLayer positionWithLayer : positionWithLayers)
                        positionWithLayer.setLayer(null);
                }
                selectionLayer.requestRedraw();
            }
        });

        this.routeUpdater = new TrackUpdater(positionsModel, new TrackOperation() {
            public void add(List<PairWithLayer> pairWithLayers) {
                routeRenderer.renderRoute(getMapIdentifier(), pairWithLayers,
                        () -> mapViewCallback.getDistanceAndTimeAggregator().addDistancesAndTimes(toDistanceAndTimes(pairWithLayers)));
            }

            public void update(List<PairWithLayer> pairWithLayers) {
                removeFromGroupLayer(trackLayer, toLayers(pairWithLayers));
                routeRenderer.renderRoute(getMapIdentifier(), pairWithLayers,
                        () -> mapViewCallback.getDistanceAndTimeAggregator().updateDistancesAndTimes(toDistanceAndTimes(pairWithLayers)));
            }

            public void remove(List<PairWithLayer> pairWithLayers) {
                removeFromGroupLayer(trackLayer, toLayers(pairWithLayers));
                trackLayer.requestRedraw();
                mapViewCallback.getDistanceAndTimeAggregator().removeDistancesAndTimes(toDistanceAndTimes(pairWithLayers));
            }
        });

        this.trackUpdater = new TrackUpdater(positionsModel, new TrackOperation() {
            public void add(List<PairWithLayer> pairWithLayers) {
                trackRenderer.renderTrack(pairWithLayers, () -> mapViewCallback.getDistanceAndTimeAggregator().addDistancesAndTimes(toDistanceAndTimes(pairWithLayers)));
            }

            public void update(List<PairWithLayer> pairWithLayers) {
                removeFromGroupLayer(trackLayer, toLayers(pairWithLayers));
                trackRenderer.renderTrack(pairWithLayers, () -> mapViewCallback.getDistanceAndTimeAggregator().updateDistancesAndTimes(toDistanceAndTimes(pairWithLayers)));
            }

            public void remove(List<PairWithLayer> pairWithLayers) {
                removeFromGroupLayer(trackLayer, toLayers(pairWithLayers));
                trackLayer.requestRedraw();
                mapViewCallback.getDistanceAndTimeAggregator().removeDistancesAndTimes(toDistanceAndTimes(pairWithLayers));
            }
        });

        this.waypointUpdater = new WaypointUpdater(positionsModel, new WaypointOperation() {
            private Marker createMarker(PositionWithLayer positionWithLayer) {
               return new Marker(asLatLong(positionWithLayer.getPosition()), createWaypointIcon(), 0, 0);
            }

            public void add(List<PositionWithLayer> positionWithLayers) {
                List<PositionWithLayer> withLayers = new ArrayList<>();
                for (PositionWithLayer positionWithLayer : positionWithLayers) {
                    if (!positionWithLayer.hasCoordinates())
                        continue;

                    Marker marker = createMarker(positionWithLayer);
                    positionWithLayer.setLayer(marker);
                    withLayers.add(positionWithLayer);
                }
                addToGroupLayer(waypointLayer, getDisplayModel(), toLayers(withLayers));
                waypointLayer.requestRedraw();
            }

            public void update(List<PositionWithLayer> positionWithLayers) {
                List<Layer> remove = toLayers(positionWithLayers);
                synchronized (waypointLayer) {
                    if (remove.size() == waypointLayer.layers.size()) {
                        waypointLayer.layers.clear();
                    } else {
                        Set<Layer> toRemove = new HashSet<>(remove.size());
                        for (PositionWithLayer positionWithLayer : positionWithLayers) {
                            Layer layer = positionWithLayer.getLayer();
                            if (layer != null)
                                toRemove.add(layer);
                            else
                                log.warning("Could not find layer to remove for " + positionWithLayer);
                        }
                        waypointLayer.layers.removeAll(toRemove);
                    }
                }
                waypointLayer.requestRedraw();
                add(positionWithLayers);
            }

            public void remove(List<PositionWithLayer> positionWithLayers) {
                synchronized (waypointLayer) {
                    if (positionWithLayers.size() == waypointLayer.layers.size()) {
                        waypointLayer.layers.clear();
                    } else {
                        Set<Layer> toRemove = new HashSet<>(positionWithLayers.size());
                        for (PositionWithLayer positionWithLayer : positionWithLayers) {
                            Layer layer = positionWithLayer.getLayer();
                            if (layer != null)
                                toRemove.add(layer);
                            else
                                log.warning("Could not find layer to remove for " + positionWithLayer);
                        }
                        waypointLayer.layers.removeAll(toRemove);
                    }
                }
                waypointLayer.requestRedraw();
                // keep the existing bookkeeping
                for (PositionWithLayer positionWithLayer : positionWithLayers) {
                    positionWithLayer.setLayer(null);
                }
            }
        });

        this.updateDecoupler = new UpdateDecoupler(positionsModel, this::getEventMapUpdaterFor);

        positionsModel.addTableModelListener(positionsModelListener);
        positionListsModel.addListDataListener(positionListsModelListener);
        preferencesModel.getRoutingPreferencesModel().addChangeListener(routingPreferencesListener);
        preferencesModel.getCharacteristicsModel().addListDataListener(characteristicsModelListener);
        preferencesModel.getUnitSystemModel().addChangeListener(unitSystemListener);
        preferencesModel.getShowCoordinatesModel().addChangeListener(showCoordinatesListener);
        preferencesModel.getShowShadedHills().addChangeListener(shadedHillsListener);
        preferencesModel.getShowNonSelectedPositionListsModel().addChangeListener(showNonSelectedPositionListsListener);
        preferencesModel.getFixMapModeModel().addChangeListener(repaintPositionListListener);
        preferencesModel.getRouteColorModel().addChangeListener(repaintPositionListListener);
        preferencesModel.getRouteLineWidthModel().addChangeListener(repaintPositionListListener);
        preferencesModel.getTrackColorModel().addChangeListener(repaintPositionListListener);
        preferencesModel.getTrackLineWidthModel().addChangeListener(repaintPositionListListener);
        preferencesModel.getWaypointColorModel().addChangeListener(repaintPositionListListener);

        initializeActions();
        initializeMapView();
        routeRenderer = new RouteRenderer(this, this.mapViewCallback, preferencesModel.getRouteColorModel(),
                preferencesModel.getRouteLineWidthModel(), GRAPHIC_FACTORY);
        trackRenderer = new TrackRenderer(this, preferencesModel.getTrackColorModel(),
                preferencesModel.getTrackLineWidthModel(), GRAPHIC_FACTORY);
        nonSelectedPositionListsRenderer = new NonSelectedPositionListsRenderer(this, positionListsModel,
                preferencesModel.getRouteColorModel(), preferencesModel.getTrackColorModel(),
                preferencesModel.getRouteLineWidthModel(), preferencesModel.getTrackLineWidthModel(),
                preferencesModel.getShowNonSelectedPositionListsModel(), GRAPHIC_FACTORY);
        poiOverlayRenderer = new PoiOverlayRenderer(this);
    }

    private static boolean initializedActions = false;

    private void initializeActions() {
        // the flag is static, so guard it with the class monitor, not the instance one
        synchronized (MapsforgeMapView.class) {
            if (initializedActions)
                return;

            ActionManager actionManager = Application.getInstance().getContext().getActionManager();
            actionManager.register("select-position", new SelectPositionAction());
            actionManager.register("extend-selection", new ExtendSelectionAction());
            actionManager.register("new-position-map", new AddPositionAction());
            actionManager.register("add-poi", new AddPoiAction());
            actionManager.registerLocal("new-position", MAP, "new-position-map");
            actionManager.register("delete-position-map", new DeletePositionAction());
            actionManager.registerLocal("delete", MAP, "delete-position-map");
            actionManager.register("center-here", new CenterAction());
            actionManager.register("snap-to-road-map", new SnapToRoadAction());
            actionManager.registerLocal("snap-to-road", MAP, "snap-to-road-map");
            actionManager.register("zoom-in", new ZoomAction(+1));
            actionManager.register("zoom-out", new ZoomAction(-1));

            initializedActions = true;
        }
    }

    private MapsforgeMapManager getMapManager() {
        return mapViewCallback.getMapsforgeMapManager();
    }

    private LayerManager getLayerManager() {
        return mapView.getLayerManager();
    }

    // Replaces the displayed route: cancel a still-running route rendering first, otherwise the
    // new route's map update waits on the single update thread until every routing leg of the
    // discarded route has been calculated (minutes for long routes).
    private void replaceRoute() {
        if (routeRenderer != null)
            routeRenderer.cancelRendering();
        updateDecoupler.replaceRoute();
    }

    private void initializeMapView() {
        mapView = createMapView();
        handleUnitSystem();

        DefaultTileLayerFactory defaultTileLayerFactory = new DefaultTileLayerFactory(getMapManager(), mapView.getModel().mapViewPosition,
                hillsRenderConfig, menuCallback, GRAPHIC_FACTORY, mapView.getModel().displayModel.getTileSize(), getDisplayScale(),
                (mapName, e) -> invokeLater(() -> mapViewCallback.showMapException(mapName, e)));
        defaultTileLayerFactory.cleanPersistentTileCaches();
        tileLayerFactory = defaultTileLayerFactory;
        overlayManager = new OverlayManager(tileLayerFactory,
                mapViewCallback.getTileServerMapManager().getAppliedOverlaysModel(), new OverlayManager.Context() {
            public DisplayModel getDisplayModel() {
                return mapView.getModel().displayModel;
            }

            public void redrawLayers() {
                getLayerManager().redrawLayers();
            }

            public void forceOverlayDisplay() {
                mapView.getModel().mapViewPosition.moveCenter(0.0, 0.0);
                mapView.repaint();
            }
        });

        mapSelector = new MapSelector(getMapManager(), mapView, mapViewCallback.getTileServerMapManager().getAppliedOverlaysModel());
        mapViewMoverAndZoomer = new MapViewMoverAndZoomer(mapView, getLayerManager(), this::cancelDeferredFit);
        mapViewCoordinateDisplayer.initialize(mapView, mapViewCallback);
        // the listener only reacts to changes, so apply the stored setting once
        mapViewCoordinateDisplayer.setShowCoordinates(preferencesModel.getShowCoordinatesModel().getBoolean());
        mapViewCoordinateDisplayer.setPoiLabeler(point -> {
            PoiMarker poi = getPoiAt(point);
            return poi != null ? poi.label() : null;
        });
        new MapViewPopupMenu(mapView, createPopupMenu(), this::enableMapActions);

        final ActionManager actionManager = Application.getInstance().getContext().getActionManager();
        mapSelector.getMapViewPanel().registerKeyboardAction(new FrameAction() {
            public void run() {
                actionManager.run("zoom-in");
            }
        }, getKeyStroke(VK_PLUS, CTRL_DOWN_MASK), WHEN_IN_FOCUSED_WINDOW);
        mapSelector.getMapViewPanel().registerKeyboardAction(new FrameAction() {
            public void run() {
                actionManager.run("zoom-in");
            }
        }, getKeyStroke(VK_ADD, CTRL_DOWN_MASK), WHEN_IN_FOCUSED_WINDOW);
        mapSelector.getMapViewPanel().registerKeyboardAction(new FrameAction() {
            public void run() {
                actionManager.run("zoom-out");
            }
        }, getKeyStroke(VK_MINUS, CTRL_DOWN_MASK), WHEN_IN_FOCUSED_WINDOW);
        mapSelector.getMapViewPanel().registerKeyboardAction(new FrameAction() {
            public void run() {
                actionManager.run("zoom-out");
            }
        }, getKeyStroke(VK_SUBTRACT, CTRL_DOWN_MASK), WHEN_IN_FOCUSED_WINDOW);
        mapSelector.getMapViewPanel().registerKeyboardAction(new FrameAction() {
            public void run() {
                mapViewMoverAndZoomer.animateCenter(SCROLL_DIFF_IN_PIXEL, 0);
            }
        }, getKeyStroke(VK_LEFT, CTRL_DOWN_MASK), WHEN_IN_FOCUSED_WINDOW);
        mapSelector.getMapViewPanel().registerKeyboardAction(new FrameAction() {
            public void run() {
                mapViewMoverAndZoomer.animateCenter(-SCROLL_DIFF_IN_PIXEL, 0);
            }
        }, getKeyStroke(VK_RIGHT, CTRL_DOWN_MASK), WHEN_IN_FOCUSED_WINDOW);
        mapSelector.getMapViewPanel().registerKeyboardAction(new FrameAction() {
            public void run() {
                mapViewMoverAndZoomer.animateCenter(0, SCROLL_DIFF_IN_PIXEL);
            }
        }, getKeyStroke(VK_UP, CTRL_DOWN_MASK), WHEN_IN_FOCUSED_WINDOW);
        mapSelector.getMapViewPanel().registerKeyboardAction(new FrameAction() {
            public void run() {
                mapViewMoverAndZoomer.animateCenter(0, -SCROLL_DIFF_IN_PIXEL);
            }
        }, getKeyStroke(VK_DOWN, CTRL_DOWN_MASK), WHEN_IN_FOCUSED_WINDOW);

        final MapViewPosition mapViewPosition = mapView.getModel().mapViewPosition;
        mapViewPosition.setZoomLevelMin(MINIMUM_ZOOM_LEVEL);
        mapViewPosition.setZoomLevelMax(MAXIMUM_ZOOM_LEVEL);

        // Add the selection layer once on top; markers are added/removed from its child list
        getLayerManager().getLayers().add(selectionLayer);

        double longitude = preferences.getDouble(CENTER_LONGITUDE_PREFERENCE, -25.0);
        double latitude = preferences.getDouble(CENTER_LATITUDE_PREFERENCE, 35.0);
        byte zoom = (byte) preferences.getInt(CENTER_ZOOM_PREFERENCE, MINIMUM_ZOOM_LEVEL);
        mapViewPosition.setMapPosition(new MapPosition(new LatLong(latitude, longitude), zoom));

        mapView.getModel().mapViewDimension.addObserver(new Observer() {
            private boolean initialized;

            public void onChange() {
                if (!initialized) {
                    handleShadedHills();
                    handleMapAndThemeUpdate(true, true);
                    overlayManager.insert(0, mapViewCallback.getTileServerMapManager().getAppliedOverlaysModel().getRowCount() - 1);
                    initialized = true;
                }
            }
        });

        getMapManager().getDisplayedMapModel().addChangeListener(displayedMapListener);
        getMapManager().getAvailableMapsModel().addTableModelListener(availableMapsListener);
        getMapManager().getAppliedThemeModel().addChangeListener(appliedThemeListener);
        getMapManager().getAppliedThemeStyleModel().addChangeListener(appliedThemeStyleListener);
        mapViewCallback.getTileServerMapManager().getAppliedOverlaysModel().addTableModelListener(appliedOverlayListener);
    }

    public void setBackgroundMap(File backgroundMap) {
        long length = backgroundMap.length();
        Layer builtLayer;
        try {
            // createBackgroundLayer validates the mapsforge header via new MapFile, so a truncated
            // or wrong-content file (e.g. a stale world.map that never re-downloaded) throws here.
            // Without this guard the exception escaped silently on the EDT and the map just stayed
            // blank with nothing in the log.
            builtLayer = tileLayerFactory.createBackgroundLayer(backgroundMap);
        } catch (Exception e) {
            backgroundLayer = null;
            log.severe(format("Cannot load background map %s (%d bytes): %s", backgroundMap, length, e));
            return;
        }
        // a re-downloaded world.map replaces the previous layer: detach and destroy that one,
        // otherwise it stays in the layer list underneath the new one for the whole session
        if (backgroundLayer != null) {
            getLayerManager().getLayers().remove(backgroundLayer);
            destroyLayer(backgroundLayer);
        }
        // the layer is built now; a no-op inside handleBackground() (e.g. no map displayed
        // yet) must not discard it, since nothing would rebuild it afterwards
        backgroundLayer = builtLayer;
        // this attach can race a startup/theme rebuild's in-flight tile job the same way
        // handleMapAndThemeUpdate() does (issue #376), so force the same repair redraw
        handleBackground(true);
        log.info(format("Loaded background map %s (%d bytes)", backgroundMap, length));
    }

    public void updateMapAndThemesAfterDirectoryScanning() {
        if (mapView != null)
            handleMapAndThemeUpdate(false, false);
    }

    protected float getDeviceScaleFactor() {
        float factor = preferences.getInt(DEVICE_SCALE_FACTOR, Toolkit.getDefaultToolkit().getScreenResolution()) / 96.0f;
        return getDeviceScaleFactor(factor, isWindows(), getDefaultScreenScale(), getLookAndFeelScale());
    }

    /**
     * The map is drawn in device pixels: Windows reports the screen resolution including the
     * display scale, macOS and Linux report it without, so apply the scale there. Where Java2D
     * does not scale but the look-and-feel does (FlatLaf on a scaled Linux desktop without
     * GDK_SCALE), follow the look-and-feel so the map matches the size of the rest of the UI.
     */
    static float getDeviceScaleFactor(float resolutionFactor, boolean windows, double screenScale, float lookAndFeelScale) {
        return windows ? resolutionFactor : (float) (resolutionFactor * Math.max(screenScale, lookAndFeelScale));
    }

    /**
     * The device pixels per logical pixel of the user interface.
     */
    private static double getDisplayScale() {
        return Math.max(getDefaultScreenScale(), getLookAndFeelScale());
    }

    private static double getDefaultScreenScale() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                .getDefaultConfiguration().getDefaultTransform().getScaleX();
    }

    private AwtGraphicMapView createMapView() {
        // Multithreaded map rendering
        Parameters.NUMBER_OF_THREADS = Runtime.getRuntime().availableProcessors() + 1;
        // Maximum read buffer size
        Parameters.MAXIMUM_BUFFER_SIZE = preferences.getInt(READ_BUFFER_SIZE_PREFERENCE, 16000000);
        // No square frame buffer since the device orientation hardly changes
        Parameters.SQUARE_FRAME_BUFFER = false;

        float deviceScaleFactor = getDeviceScaleFactor();
        DisplayModel.setDeviceScaleFactor(deviceScaleFactor);
        log.info(format("Map is scaled with factor %f, screen resolution is %d dpi, screen scale is %f",
                deviceScaleFactor, Toolkit.getDefaultToolkit().getScreenResolution(), getDefaultScreenScale()));

        AwtGraphicMapView mapView = new AwtGraphicMapView();
        createResizer(mapView);
        mapView.getMapScaleBar().setVisible(true);
        ((DefaultMapScaleBar) mapView.getMapScaleBar()).setScaleBarMode(SINGLE);
        return mapView;
    }

    MapViewResizer createResizer(AwtGraphicMapView mapView) {
        return new MapViewResizer(mapView, mapView.getModel().mapViewDimension, this::refitAfterResize);
    }

    private static final int MAGNIFIER_ICON_HASH = 1234567891;
    private static final int MARKER_ICON_HASH = 1234567892;

    private static Bitmap createIcon(String resource, int hash, int width, int height) throws IOException {
        try (InputStream inputStream = MapsforgeMapView.class.getResourceAsStream(resource)) {
            return GRAPHIC_FACTORY.renderSvg(inputStream, 1.0f, width, height, 100, hash);
        } catch (IOException e) {
            // a failed load may leave a half loaded document behind that fails every later load, too
            removeDocument(Integer.toString(hash));
            throw e;
        }
    }

    private Bitmap waypointIcon;

    private synchronized Bitmap createWaypointIcon() {
        if(waypointIcon == null) {
            ColorModel waypointColorModel = preferencesModel.getWaypointColorModel();
            String color = encodeInt(waypointColorModel.getColor().getRed(), 2) +
                    encodeInt(waypointColorModel.getColor().getGreen(), 2) +
                    encodeInt(waypointColorModel.getColor().getBlue(), 2);
            String opacity = Transfer.formatDoubleAsString(Float.valueOf(asAlpha(waypointColorModel)).doubleValue(), 2);
            waypointIcon = createWaypointIcon(color, opacity);
        }
        return waypointIcon;
    }

    public Bitmap createWaypointIcon(String color, String opacity) {
        InputStream inputStream = MapsforgeMapView.class.getResourceAsStream("waypoint.svg");
        assert inputStream != null;
        Reader reader = new TokenReplacingReader(new InputStreamReader(inputStream), new TokenResolver() {
            public String resolveToken(String tokenName) {
                if (tokenName.equals("color"))
                    return color;
                if (tokenName.equals("opacity"))
                    return opacity;
                return tokenName;
            }
        });
        try {
            BufferedImage bufferedImage = getResourceBitmap(reader, "waypoint-" + color + "-" + opacity, getDeviceScaleFactor(), 100f, 16, 16, 100);
            return new AwtBitmap(bufferedImage);
        } catch (IOException e) {
            // returning null keeps the position lists renderable and lets the next repaint retry:
            // throwing here used to desync the WaypointUpdater for the rest of the session
            log.severe("Cannot create waypoint icon: " + e);
            return null;
        }
    }

    private void handleUnitSystem() {
        UnitSystem unitSystem = preferencesModel.getUnitSystemModel().getUnitSystem();
        switch (unitSystem) {
            case Metric -> mapView.getMapScaleBar().setDistanceUnitAdapter(MetricUnitAdapter.INSTANCE);
            case Statute -> mapView.getMapScaleBar().setDistanceUnitAdapter(ImperialUnitAdapter.INSTANCE);
            case Nautic -> mapView.getMapScaleBar().setDistanceUnitAdapter(NauticalUnitAdapter.INSTANCE);
        }
    }

    private JMenuItem addPoiItem;

    private JPopupMenu createPopupMenu() {
        JPopupMenu menu = new JPopupMenu();
        menu.add(createItem("select-position"));
        menu.add(createItem("new-position"));
        addPoiItem = createItem("add-poi");
        menu.add(addPoiItem);
        menu.add(createItem("delete"));
        menu.add(createItem("snap-to-road"));
        menu.addSeparator();
        menu.add(createItem("center-here"));
        menu.add(createItem("zoom-in"));
        menu.add(createItem("zoom-out"));
        return menu;
    }

    private static final String THEME_STYLE_ALL = "theme-style-all";
    private final MenuCallback menuCallback = new MenuCallback();

    private class MenuCallback implements XmlRenderThemeMenuCallback {
        public Set<String> getCategories(XmlRenderThemeStyleMenu renderThemeStyleMenu) {
            Map<String, XmlRenderThemeStyleLayer> layers = renderThemeStyleMenu.getLayers();
            String stylePreference = getMapManager().getAppliedThemeStyleModel().getItem() != null ? getMapManager().getAppliedThemeStyleModel().getItem().getUrl() : null;
            String style = stylePreference == null ? renderThemeStyleMenu.getDefaultValue() : stylePreference;
            List<ThemeStyle> themeStyles = layers.values().stream().
                    filter(XmlRenderThemeStyleLayer::isVisible).
                    map(layer -> (ThemeStyle) new ThemeStyleImpl(renderThemeStyleMenu, layer)).
                    toList();
            getMapManager().setThemeStyles(themeStyles, style);

            XmlRenderThemeStyleLayer renderThemeStyleLayer = renderThemeStyleMenu.getLayer(style);
            if (THEME_STYLE_ALL.equals(stylePreference)) {
                return null;

            } else if (renderThemeStyleLayer == null) {
                log.warning("Invalid style \"" + style + "\", showing all styles");
                return null;
            }

            Set<String> categories = renderThemeStyleLayer.getCategories();
            for (XmlRenderThemeStyleLayer overlay : renderThemeStyleLayer.getOverlays()) {
                if (overlay.isEnabled()) {
                    categories.addAll(overlay.getCategories());
                }
            }
            return !categories.isEmpty() ? categories : null;
        }
    }

    private final Map<LocalMap, Layer> mapsToLayers = new HashMap<>();

    private void handleMapAndThemeUpdate(boolean centerAndZoom, boolean alwaysRecenter) {
        Layers layers = getLayerManager().getLayers();

        // add new map with a theme
        LocalMap map = getMapManager().getDisplayedMapModel().getItem();
        Layer layer;
        try {
            layer = tileLayerFactory.createLayerForMap(map);
        } catch (Exception e) {
            mapViewCallback.showMapException(map != null ? map.description() : "<no map>", e);
            return;
        }

        // remove old map
        for (Map.Entry<LocalMap, Layer> entry : mapsToLayers.entrySet()) {
            Layer remove = entry.getValue();
            layers.remove(remove);
            destroyLayer(remove);
        }
        mapsToLayers.clear();

        // add map directly above the world-map background (or as the first layer if none is
        // attached) to be behind all additional layers. Inserting it at index 0 and moving the
        // background back below it would remove and re-add the background layer, and a re-added
        // TileRendererLayer never renders another tile (see ReattachableTileRendererLayer)
        int backgroundLayerIndex = backgroundLayer != null ? layers.indexOf(backgroundLayer) : -1;
        layers.add(BackgroundMapAttachment.displayedMapLayerIndex(backgroundLayerIndex), layer);
        mapsToLayers.put(map, layer);

        handleBackground(true);
        handleOverlays();
        handleTrackLayer();
        handleNonSelectedPositionLists();
        handlePoiOverlay();

        // then start download layer threads
        if (layer instanceof TileDownloadLayer tileDownloadLayer)
           tileDownloadLayer.start();

        // center and zoom: if map is initialized, doesn't contain route or there is no route
        BoundingBox mapBoundingBox = getMapBoundingBox();
        BoundingBox routeBoundingBox = getRouteBoundingBox();
        if (centerAndZoom &&
                ((mapBoundingBox != null && routeBoundingBox != null && !mapBoundingBox.contains(routeBoundingBox)) ||
                        routeBoundingBox == null)) {
            boolean alwaysZoom = mapBoundingBox == null || !mapBoundingBox.contains(getCenter());
            centerAndZoom(mapBoundingBox, routeBoundingBox, alwaysZoom, alwaysRecenter);
        }
        limitZoomLevel();
        log.info("Using map " + mapsToLayers.keySet() + " and theme " + getMapManager().getAppliedThemeModel().getItem() + " with zoom " + getZoom());
    }

    private void handleOverlays() {
        Layers layers = getLayerManager().getLayers();
        // never remove and re-add an attached group: Layers.add() sets the display model again, which
        // gives every TileDownloadLayer in it a new job queue and new download threads that nobody
        // starts, while the old threads are never finished. The displayed map is inserted below it.
        if (shouldAttachOverlayLayer(layers.indexOf(overlayManager.getLayer())))
            layers.add(overlayManager.getLayer());
    }

    // extracted so the idempotency guard above can be tested without a real mapsforge Layers/LayerManager
    static boolean shouldAttachOverlayLayer(int indexOfOverlayLayer) {
        return indexOfOverlayLayer < 0;
    }

    private void handleTrackLayer() {
        Layers layers = getLayerManager().getLayers();
        layers.remove(trackLayer);

        // insert directly above the overlays so that the selected route/track is always
        // drawn on top of overlays but below the gray set (non-selected position lists)
        int index = 0;
        for (Layer layer : mapsToLayers.values())
            index = max(index, layers.indexOf(layer) + 1);
        index = max(index, layers.indexOf(overlayManager.getLayer()) + 1);
        layers.add(index, trackLayer);
    }

    // stackRebuilt is true when called from handleMapAndThemeUpdate(), which tears down and
    // rebuilds the displayed map layer stack; an in-flight tile job of an already attached
    // background layer can be killed by that rebuild and never re-issued (issue #376), so
    // force one redraw afterwards to let TileLayer.draw() re-queue the dropped job
    private void handleBackground(boolean stackRebuilt) {
        Layers layers = getLayerManager().getLayers();
        boolean attached = backgroundLayer != null && layers.indexOf(backgroundLayer) >= 0;

        LocalMap map = getMapManager().getDisplayedMapModel().getItem();
        boolean backgroundAttached = BackgroundMapAttachment.shouldAttachBackground(backgroundLayer != null, map != null);
        // attach or detach only when the state changes: Layers.add() and Layers.remove() restart the
        // layer's worker pool, and removing and re-adding a plain TileRendererLayer leaves its worker
        // pool on a stale job queue so that it never renders again (see ReattachableTileRendererLayer).
        // handleMapAndThemeUpdate() inserts the displayed map above the background, so an attached
        // background is already at the bottom and never needs to move
        if (backgroundAttached && !attached)
            layers.add(0, backgroundLayer);
        else if (!backgroundAttached && attached)
            layers.remove(backgroundLayer);

        if (BackgroundMapAttachment.shouldRedrawAfterStackRebuild(backgroundAttached, stackRebuilt))
            getLayerManager().redrawLayers();
    }

    private static void destroyLayer(Layer layer) {
        layer.onDestroy();
        if (layer instanceof TileLayer<?> tileLayer)
            tileLayer.getTileCache().destroy();
    }

    private void handleNonSelectedPositionLists() {
        Layer nonSelectedLayer = nonSelectedPositionListsRenderer.getLayer();
        Layers layers = getLayerManager().getLayers();
        layers.remove(nonSelectedLayer);

        // insert directly above the map (and background) layers so that the selected
        // position list and the selection markers are always drawn on top of the gray set
        int index = 0;
        for (Layer layer : mapsToLayers.values())
            index = max(index, layers.indexOf(layer) + 1);
        layers.add(index, nonSelectedLayer);

        // catch position lists that were loaded before the map was initialized
        nonSelectedPositionListsRenderer.update();

        // add the waypoint layer if not already present
        if (!layers.contains(waypointLayer)) {
            layers.add(waypointLayer);
        }
    }

    private void handlePoiOverlay() {
        Layer poiLayer = poiOverlayRenderer.getLayer();
        Layers layers = getLayerManager().getLayers();
        layers.remove(poiLayer);

        // insert directly above the map (and background) layers so that every position list,
        // the gray set included, is drawn on top of the POIs
        int index = 0;
        for (Layer layer : mapsToLayers.values())
            index = max(index, layers.indexOf(layer) + 1);
        layers.add(index, poiLayer);
    }

    private void updateNonSelectedPositionLists() {
        // may fire from list/preference listeners registered before the renderer is built
        if (nonSelectedPositionListsRenderer != null)
            nonSelectedPositionListsRenderer.update();
    }

    private void handleShadedHills() {
        shadeTileSource.setDelegate(null);

        if (preferencesModel.getShowShadedHills().getBoolean()) {
            ElevationService elevationService = mapViewCallback.getElevationService();
            if (elevationService.isDownload()) {
                File directory = elevationService.getDirectory();
                if (directory != null && directory.exists()) {
                    MemoryCachingHgtReaderTileSource tileSource = new MemoryCachingHgtReaderTileSource(
                            new DemFolderFS(directory), new DiffuseLightShadingAlgorithm(), GRAPHIC_FACTORY, true);
                    shadeTileSource.setDelegate(tileSource);
                    hillsRenderConfig.indexOnThread();
                }
            }
        }
    }

    private EventMapUpdater getEventMapUpdaterFor(RouteCharacteristics characteristics) {
        return switch (characteristics) {
            case Route -> routeUpdater;
            case Track -> trackUpdater;
            case Waypoints -> waypointUpdater;
        };
    }

    public boolean isDownload() {
        return true;
    }

    public String getMapIdentifier() {
        return getMapManager().getDisplayedMapModel().getItem().description();
    }

    public Throwable getInitializationCause() {
        return null;
    }

    public void dispose() {
        getMapManager().getDisplayedMapModel().removeChangeListener(displayedMapListener);
        getMapManager().getAvailableMapsModel().removeTableModelListener(availableMapsListener);
        getMapManager().getAppliedThemeModel().removeChangeListener(appliedThemeListener);
        getMapManager().getAppliedThemeStyleModel().removeChangeListener(appliedThemeStyleListener);
        mapViewCallback.getTileServerMapManager().getAppliedOverlaysModel().removeTableModelListener(appliedOverlayListener);

        positionsModel.removeTableModelListener(positionsModelListener);
        positionListsModel.removeListDataListener(positionListsModelListener);
        preferencesModel.getRoutingPreferencesModel().removeChangeListener(routingPreferencesListener);
        preferencesModel.getCharacteristicsModel().removeListDataListener(characteristicsModelListener);
        preferencesModel.getUnitSystemModel().removeChangeListener(unitSystemListener);
        preferencesModel.getShowCoordinatesModel().removeChangeListener(showCoordinatesListener);
        preferencesModel.getShowShadedHills().removeChangeListener(shadedHillsListener);
        preferencesModel.getShowNonSelectedPositionListsModel().removeChangeListener(showNonSelectedPositionListsListener);
        preferencesModel.getFixMapModeModel().removeChangeListener(repaintPositionListListener);
        preferencesModel.getRouteColorModel().removeChangeListener(repaintPositionListListener);
        preferencesModel.getRouteLineWidthModel().removeChangeListener(repaintPositionListListener);
        preferencesModel.getTrackColorModel().removeChangeListener(repaintPositionListListener);
        preferencesModel.getTrackLineWidthModel().removeChangeListener(repaintPositionListListener);
        preferencesModel.getWaypointColorModel().removeChangeListener(repaintPositionListListener);

        long start = currentTimeMillis();
        if (routeRenderer != null)
            routeRenderer.dispose();

        updateDecoupler.dispose();

        long end = currentTimeMillis();
        log.info("RouteRenderer stopped after " + (end - start) + " ms");

        NavigationPosition center = getCenter();
        preferences.putDouble(CENTER_LONGITUDE_PREFERENCE, center.getLongitude());
        preferences.putDouble(CENTER_LATITUDE_PREFERENCE, center.getLatitude());
        int zoom = getZoom();
        preferences.putInt(CENTER_ZOOM_PREFERENCE, zoom);

        hillsRenderConfig.interruptAndDestroy();
        mapView.destroyAll();
        VectorTileLayer.awaitClose(VECTOR_TILE_CLOSE_TIMEOUT_MILLIS);
    }

    public Component getComponent() {
        return mapSelector.getComponent();
    }

    public void resize() {
        // intentionally left empty
    }

    // getRoute()'s position type is an independent wildcard capture; every
    // element is a BaseNavigationPosition (hence a NavigationPosition)
    // regardless -- cast bypasses the capture.
    @SuppressWarnings("unchecked")
    public void showAllPositions() {
        List<NavigationPosition> positions = (List<NavigationPosition>) (List) positionsModel.getRoute().getPositions();
        if (!positions.isEmpty()) {
            BoundingBox both = asBoundingBox(positions);
            fitAndCenter(both, true);
        }
    }

    public void showMapBorder(BoundingBox mapBoundingBox) {
        borderPainter.showMapBorder(mapBoundingBox);
    }

    public void showCoverageOverlay(BoundingBox mapBoundingBox, String category, Map<BoundingBox, Boolean> coverageTiles) {
        // Remove existing overlay if present
        if (currentCoverageOverlay != null) {
            removeLayer(currentCoverageOverlay);
            currentCoverageOverlay = null;
        }

        // If category is null or no bounding box, we're done
        if (category == null || mapBoundingBox == null || coverageTiles == null) {
            return;
        }

        // Create and add new overlay
        currentCoverageOverlay = new CoverageOverlay(coverageTiles, GRAPHIC_FACTORY, getTileSize());
        addLayers(singletonList(currentCoverageOverlay));
    }

    public void showPositionMagnifier(List<NavigationPosition> positions) {
        magnifierPainter.showPositionMagnifier(positions);
    }

    public void showPoiOverlay(List<PoiMarker> markers) {
        if (poiOverlayRenderer != null)
            poiOverlayRenderer.show(markers);
    }

    private static final int POI_SELECTION_RADIUS_IN_PIXEL = 10;

    private PoiMarker getPoiAt(Point devicePoint) {
        if (poiOverlayRenderer == null || devicePoint == null)
            return null;
        return poiOverlayRenderer.getMarkerAt(position -> mapView.getMapViewProjection().toPixels(asLatLong(position)),
                new org.mapsforge.core.model.Point(devicePoint.x, devicePoint.y),
                POI_SELECTION_RADIUS_IN_PIXEL * DisplayModel.getDeviceScaleFactor());
    }

    private PoiMarker getPoiUnderMouse() {
        return getPoiAt(mapViewMoverAndZoomer.getLastMousePoint());
    }

    public DisplayModel getDisplayModel() {
        return mapView.getModel().displayModel;
    }

    public void addLayer(Layer layer) {
        addLayers(singletonList(layer));
    }

    public void addLayers(final List<Layer> layers) {
        invokeInAwtEventQueue(new Runnable() {
            public void run() {
                List<Layer> nonNullLayers = withoutNullLayers(layers);
                if (nonNullLayers.size() != layers.size())
                    log.fine("Skipping null layer(s) to add in " + layers);
                // mapsforge's addAll() answers false for an empty list, which would log a bogus warning
                if (nonNullLayers.isEmpty())
                    return;

                getLayerManager().pause();
                if (!getLayerManager().getLayers().addAll(nonNullLayers, true))
                    log.warning("Cannot add layers " + nonNullLayers);
                getLayerManager().proceed();
            }
        });
    }

    // a renderer's layer may not be created yet or may already be destroyed; tolerate that
    // instead of failing the whole batch with mapsforge's "layer must not be null" (issue #297).
    // The 3.6 crash came from removeLayers(toLayers(pairWithLayers)) in the route/track updaters,
    // which 3.7 removed (efd7e4740, #363); this guard is hardening for any other caller
    static List<Layer> withoutNullLayers(List<Layer> layers) {
        List<Layer> nonNullLayers = new ArrayList<>(layers);
        nonNullLayers.removeIf(Objects::isNull);
        return nonNullLayers;
    }

    public void addObjectsWithLayer(final List<? extends ObjectWithLayer> withLayers) {
        invokeInAwtEventQueue(new Runnable() {
            public void run() {
                List<Layer> layers = new ArrayList<>();

                for (ObjectWithLayer withLayer : withLayers) {
                    Layer layer = withLayer.getLayer();
                    if (layer != null) {
                        layers.add(layer);
                    } else
                        log.warning("Could not find layer to add for " + withLayer);
                }

                addLayers(layers);
            }
        });
    }

    public void removeLayer(Layer layer) {
        removeLayers(singletonList(layer));
    }

    private void removeLayers(final List<Layer> layers) {
        invokeInAwtEventQueue(new Runnable() {
            public void run() {
                List<Layer> nonNullLayers = withoutNullLayers(layers);
                if (nonNullLayers.size() != layers.size())
                    log.fine("Skipping null layer(s) to remove in " + layers);
                // mapsforge's removeAll() answers false for an empty list, which would log a bogus warning
                if (nonNullLayers.isEmpty())
                    return;

                getLayerManager().pause();
                if (!getLayerManager().getLayers().removeAll(nonNullLayers, true))
                    log.warning("Cannot remove layers " + nonNullLayers);
                getLayerManager().proceed();
            }
        });
    }

    private void removeObjectWithLayers(final List<? extends ObjectWithLayer> withLayers) {
        invokeInAwtEventQueue(new Runnable() {
            public void run() {
                List<Layer> layers = new ArrayList<>();

                for (ObjectWithLayer withLayer : withLayers) {
                    Layer layer = withLayer.getLayer();
                    if (layer != null) {
                        layers.add(layer);
                    } else
                        log.warning("Could not find layer to remove for " + withLayer);
                    withLayer.setLayer(null);
                }

                removeLayers(layers);
            }
        });
    }

    private BoundingBox getMapBoundingBox() {
        Collection<Layer> values = mapsToLayers.values();
        if (!values.isEmpty()) {
            Layer layer = values.iterator().next();
            if (layer instanceof TileRendererLayer tileRendererLayer) {
                return toBoundingBox(tileRendererLayer.getMapDataStore().boundingBox());
            }
        }
        return null;
    }

    public int getTileSize() {
        return mapView.getModel().displayModel.getTileSize();
    }

    // getRoute()'s position type is an independent wildcard capture; every
    // element is a BaseNavigationPosition (hence a NavigationPosition)
    // regardless -- cast bypasses the capture, same as showAllPositions() above.
    @SuppressWarnings("unchecked")
    private BoundingBox getRouteBoundingBox() {
        BaseRoute<?, ?> route = positionsModel.getRoute();
        return route != null && !route.getPositions().isEmpty() ? asBoundingBox((List<NavigationPosition>) (List) route.getPositions()) : null;
    }

    private boolean isGoogleMap(LocalMap map) {
        return map.getCopyrightText().contains("Google");
    }

    private boolean isFixMap(Double longitude, Double latitude) {
        FixMapMode fixMapMode = preferencesModel.getFixMapModeModel().getFixMapMode();
        LocalMap map = getMapManager().getDisplayedMapModel().getItem();
        return fixMapMode.equals(Yes) && isGoogleMap(map) && isPositionInChina(longitude, latitude);
    }

    static double clampLatitude(double latitude) {
        if (Double.isNaN(latitude))
            return 0.0;
        return Math.min(Math.max(latitude, -90.0), 90.0);
    }

    static double clampLongitude(double longitude) {
        if (Double.isNaN(longitude))
            return 0.0;
        return Math.min(Math.max(longitude, -180.0), 180.0);
    }

    public LatLong asLatLong(NavigationPosition position) {
        if (position == null)
            return null;

        double longitude = position.getLongitude() != null ? position.getLongitude() : 0.0;
        double latitude = position.getLatitude() != null ? position.getLatitude() : 0.0;
        if (isFixMap(longitude, latitude)) {
            double[] delta = delta(latitude, longitude);
            longitude += delta[1];
            latitude += delta[0];
        }
        return new LatLong(clampLatitude(latitude), clampLongitude(longitude));
    }

    public List<LatLong> asLatLong(List<NavigationPosition> positions) {
        List<LatLong> result = new ArrayList<>();
        for (NavigationPosition position : positions) {
            LatLong latLong = asLatLong(position);
            if (latLong != null)
                result.add(latLong);
        }
        return result;
    }

    private List<LatLong> asLatLong(BoundingBox boundingBox) {
        return asLatLong(asList(
                boundingBox.northEast(),
                boundingBox.getSouthEast(),
                boundingBox.southWest(),
                boundingBox.getNorthWest(),
                boundingBox.northEast()
        ));
    }

    org.mapsforge.core.model.BoundingBox asMapsforgeBoundingBox(BoundingBox boundingBox) {
        double south = clampLatitude(boundingBox.southWest().getLatitude());
        double north = clampLatitude(boundingBox.northEast().getLatitude());
        double west = clampLongitude(boundingBox.southWest().getLongitude());
        double east = clampLongitude(boundingBox.northEast().getLongitude());
        // south/north (or west/east) can invert if only one corner was NaN and clamped to 0.0
        // while the other corner was a valid but out-of-range value clamped to a bound on the
        // opposite side of 0.0; re-sorting after clamping keeps min <= max in every case.
        return new org.mapsforge.core.model.BoundingBox(
                Math.min(south, north), Math.min(west, east),
                Math.max(south, north), Math.max(west, east)
        );
    }

    private NavigationPosition asNavigationPosition(LatLong latLong) {
        return new SimpleNavigationPosition(latLong.longitude, latLong.latitude);
    }

    private void centerAndZoom(BoundingBox mapBoundingBox, BoundingBox routeBoundingBox,
                               boolean alwaysZoom, boolean alwaysRecenter) {
        List<NavigationPosition> positions = collectBoundingPositions(mapBoundingBox, routeBoundingBox);

        if (!positions.isEmpty()) {
            BoundingBox both = asBoundingBox(positions);
            if (alwaysZoom) {
                fitAndCenter(both, alwaysRecenter);
            } else {
                setCenter(both.getCenter(), alwaysRecenter);
            }
        }
    }

    private void limitZoomLevel() {
        LocalMap map = mapsToLayers.keySet().iterator().next();
        MapViewPosition mapViewPosition = mapView.getModel().mapViewPosition;

        // first set maximum as the implementation checks that minimum > maximum
        Integer max = map.getZoomLevelMax();
        byte zoomLevelMax = max != null ? max.byteValue() : MAXIMUM_ZOOM_LEVEL;
        // limit maximum to prevent zooming in to grey areas
        mapViewPosition.setZoomLevelMax(zoomLevelMax);

        // don't zoom above maximum
        if(mapViewPosition.getZoomLevel() > zoomLevelMax)
            mapViewPosition.setZoomLevel(zoomLevelMax);

        Integer min = map.getZoomLevelMin();
        byte zoomLevelMin = min != null ? min.byteValue() : MINIMUM_ZOOM_LEVEL;
        // limit minimum zoom to prevent zooming out too much and losing the map
        MapViewDimension mapViewDimension = mapView.getModel().mapViewDimension;
        if (map.getType().equals(Mapsforge) && mapViewDimension.getDimension() != null)
            zoomLevelMin = (byte) max(0, zoomForBounds(mapViewDimension.getDimension(),
                    asMapsforgeBoundingBox(map.getBoundingBox()), getTileSize()) - 3);
        mapViewPosition.setZoomLevelMin(zoomLevelMin);

        // don't zoom below minimum
        if(mapViewPosition.getZoomLevel() < zoomLevelMin)
            mapViewPosition.setZoomLevel(zoomLevelMin);
    }

    private boolean isVisible(LatLong latLong) {
        MapViewProjection projection = mapView.getMapViewProjection();
        LatLong upperLeft = projection.fromPixels(MINIMUM_VISIBLE_BORDER_IN_PIXEL, MINIMUM_VISIBLE_BORDER_IN_PIXEL);
        Dimension dimension = mapView.getDimension();
        LatLong lowerRight = projection.fromPixels(dimension.width - MINIMUM_VISIBLE_BORDER_IN_PIXEL, dimension.height - MINIMUM_VISIBLE_BORDER_IN_PIXEL);
        return upperLeft != null && lowerRight != null && new org.mapsforge.core.model.BoundingBox(lowerRight.latitude, upperLeft.longitude, upperLeft.latitude, lowerRight.longitude).contains(latLong);
    }

    public NavigationPosition getCenter() {
        return asNavigationPosition(mapView.getModel().mapViewPosition.getCenter());
    }

    public void setCenter(NavigationPosition position) {
        if (position != null) {
            cancelDeferredFit();
            setCenter(position, true);
        }
    }

    // returns the center the map is actually heading for: the requested center if this call
    // moves the map, or the map's current (unchanged) center otherwise -- fitAndCenter() records
    // this return value as the pending fit's reference center, not the requested center, since
    // animateTo() has not reached it yet
    private LatLong setCenter(NavigationPosition center, boolean alwaysRecenter) {
        return setCenter(asLatLong(center), alwaysRecenter);
    }

    private LatLong setCenter(LatLong center, boolean alwaysRecenter) {
        if (alwaysRecenter || mapViewCallback.isRecenterAfterZooming() || !isVisible(center)) {
            mapView.getModel().mapViewPosition.animateTo(center);
            return center;
        }
        return mapView.getModel().mapViewPosition.getCenter();
    }

    public BoundingBox getBoundingBox() {
        if (mapView == null || mapView.getWidth() <= 0 || mapView.getHeight() <= 0)
            return null;

        org.mapsforge.core.model.BoundingBox boundingBox = mapView.getBoundingBox();
        return boundingBox != null ? toBoundingBox(boundingBox) : null;
    }

    private int getZoom() {
        return mapView.getModel().mapViewPosition.getZoomLevel();
    }

    private void setZoom(int zoom) {
        mapView.setZoomLevel((byte) zoom);
    }

    // sets the five pendingFit* fields together, so refitAfterResize() never sees a half-written
    // fit, and only once the fit actually ran -- a null dimension means the layout is not
    // realized yet, so the fit is deferred until the first dimension arrives
    private void fitAndCenter(BoundingBox both, boolean alwaysRecenter) {
        fitAndCenter(both, alwaysRecenter, MAXIMUM_ZOOM_LEVEL);
    }

    private void fitAndCenter(BoundingBox both, boolean alwaysRecenter, byte maximumZoomLevel) {
        org.mapsforge.core.model.BoundingBox mapsforgeBoundingBox = asMapsforgeBoundingBox(both);
        Dimension dimension = mapView.getModel().mapViewDimension.getDimension();
        if (dimension == null) {
            setCenter(both.getCenter(), alwaysRecenter);
            deferredFit = new DeferredFit(both, alwaysRecenter, maximumZoomLevel);
            return;
        }

        byte zoom = (byte) min(zoomForBounds(dimension, mapsforgeBoundingBox, getTileSize()), maximumZoomLevel);
        setZoom(zoom);
        LatLong targetCenter = setCenter(both.getCenter(), alwaysRecenter);

        pendingFitBoundingBox = mapsforgeBoundingBox;
        pendingFitZoomLevel = zoom;
        pendingFitMaximumZoomLevel = maximumZoomLevel;
        pendingFitTimestamp = currentTimeMillis();
        pendingFitCenter = targetCenter;
    }

    // the user moved or zoomed the map, or a position was explicitly centered, before the map got
    // its first dimension
    void cancelDeferredFit() {
        deferredFit = null;
    }

    // carries out a deferred fit, or redoes a pending fit against the corrected dimension; for the
    // latter shouldRefitAfterResize() decides, based on the window from the original fit and
    // whether the user has zoomed or panned since
    private void refitAfterResize(Dimension newDimension) {
        // runs after the observer of the first dimension has set up the map and maybe fitted it, too:
        // the deferred fit wins, as it does if the file is loaded after the map got its dimension
        DeferredFit deferred = deferredFit;
        if (deferred != null) {
            deferredFit = null;
            fitAndCenter(deferred.boundingBox(), deferred.alwaysRecenter(), deferred.maximumZoomLevel());
            return;
        }

        if (pendingFitBoundingBox == null)
            return;

        MapViewPosition mapViewPosition = mapView.getModel().mapViewPosition;
        long millisSinceFit = currentTimeMillis() - pendingFitTimestamp;
        boolean zoomChanged = getZoom() != pendingFitZoomLevel;
        boolean centerChanged = isPannedSinceFit(mapViewPosition.animationInProgress(),
                mapViewPosition.getCenter(), pendingFitCenter);
        if (!shouldRefitAfterResize(true, true, millisSinceFit, REFIT_WINDOW_MILLIS, zoomChanged || centerChanged)) {
            pendingFitBoundingBox = null;
            return;
        }

        byte zoom = (byte) min(zoomForBounds(newDimension, pendingFitBoundingBox, getTileSize()), pendingFitMaximumZoomLevel);
        if (zoom != pendingFitZoomLevel)
            setZoom(zoom);
        pendingFitZoomLevel = zoom;
        // the center is untouched by a refit -- pendingFitCenter stays the original fit's target
    }

    // pure decision extracted for unit testing without a real window
    static boolean shouldRefitAfterResize(boolean fitPending, boolean dimensionChanged, long millisSinceFit,
                                           long refitWindowMillis, boolean userInteractedSinceFit) {
        return fitPending && dimensionChanged && !userInteractedSinceFit
                && millisSinceFit >= 0 && millisSinceFit <= refitWindowMillis;
    }

    // an animation in progress is not a pan -- the live center legitimately differs from the
    // target while animateTo() is still mid-flight, without any user action
    static boolean isPannedSinceFit(boolean animationInProgress, LatLong currentCenter, LatLong targetCenter) {
        if (targetCenter == null)
            return false;
        return !animationInProgress && !currentCenter.equals(targetCenter);
    }

    public /*for DraggableMarker*/ MapView getMapView() {
        return mapView;
    }

    // reads the drawn layers, since the route updater is locked as long as a route is calculated
    public List<List<NavigationPosition>> getRoutedLegs() {
        List<List<NavigationPosition>> result = new ArrayList<>();
        for (Layer layer : getLayers(trackLayer)) {
            if (layer instanceof Polyline polyline)
                result.add(polyline.getLatLongs().stream().
                        <NavigationPosition>map(latLong -> new SimpleNavigationPosition(latLong.longitude, latLong.latitude)).toList());
        }
        return result;
    }

    public GroupLayer getTrackLayer() {
        return trackLayer;
    }

    public boolean isSupportsPrinting() {
        return false;
    }

    public void print(String title) {
        throw new UnsupportedOperationException("Printing not supported");
    }

    public String getMapsPath() {
        return getMapManager().getMapsPath();
    }

    public void setMapsPath(String path) throws IOException {
        getMapManager().setMapsPath(path);
        getMapManager().scanMaps();
    }

    public String getThemesPath() {
        return getMapManager().getThemePath();
    }

    public void setThemesPath(String path) throws IOException {
        getMapManager().setThemePath(path);
        getMapManager().scanThemes();
    }

    public void movePosition(PositionWithLayer positionWithLayer, Double longitude, Double latitude) {
        final int row = positionsModel.getIndex(positionWithLayer.getPosition());
        if(row == -1) {
            log.warning("Marker without position " + this);
            return;
        }

        log.info("Moving position to latitude=" + latitude + ", longitude=" + longitude + " in row " + row);

        NavigationPosition reference = positionsModel.getPosition(row);
        Double diffLongitude = reference != null ? longitude - reference.getLongitude() : 0.0;
        Double diffLatitude = reference != null ? latitude - reference.getLatitude() : 0.0;

        boolean moveCompleteSelection = preferences.getBoolean(MOVE_COMPLETE_SELECTION_PREFERENCE, true);
        boolean cleanElevation = preferences.getBoolean(CLEAN_ELEVATION_ON_MOVE_PREFERENCE, false);
        boolean complementElevation = preferences.getBoolean(COMPLEMENT_ELEVATION_ON_MOVE_PREFERENCE, true);
        boolean cleanTime = preferences.getBoolean(CLEAN_TIME_ON_MOVE_PREFERENCE, false);
        boolean complementTime = preferences.getBoolean(COMPLEMENT_TIME_ON_MOVE_PREFERENCE, true);

        int firstIndex = MAX_VALUE;
        int lastIndex = 0;
        for (int index : selectionUpdater.getIndices()) {
            if (index < firstIndex)
                firstIndex = index;
            if (index > lastIndex)
                lastIndex = index;

            NavigationPosition position = positionsModel.getPosition(index);
            if (position == null)
                continue;

            if (index != row) {
                if (!moveCompleteSelection)
                    continue;

                positionsModel.edit(index, new PositionColumnValues(asList(LONGITUDE_COLUMN_INDEX, LATITUDE_COLUMN_INDEX),
                        asList(position.getLongitude() + diffLongitude, position.getLatitude() + diffLatitude)), false, true);
            } else {

                if(preferencesModel.getCharacteristicsModel().getSelectedCharacteristics().equals(Route)) {
                    NavigationPosition roadPosition = mapViewCallback.getRoutingService().getSnapToRoadPosition(new SimpleNavigationPosition(longitude, latitude), mapViewCallback.getTravelMode());
                    if (roadPosition != null) {
                        longitude = roadPosition.getLongitude();
                        latitude = roadPosition.getLatitude();
                    }
                }

                positionsModel.edit(index, new PositionColumnValues(asList(LONGITUDE_COLUMN_INDEX, LATITUDE_COLUMN_INDEX),
                        asList(longitude, latitude)), false, true);
            }

            if (cleanTime)
                positionsModel.edit(index, new PositionColumnValues(DATE_TIME_COLUMN_INDEX, null), false, false);
            if (cleanElevation)
                positionsModel.edit(index, new PositionColumnValues(ELEVATION_COLUMN_INDEX, null), false, false);

            if (preferences.getBoolean(COMPLEMENT_DATA_PREFERENCE, false) && (complementTime || complementElevation))
                mapViewCallback.complementData(new int[]{index}, false, complementTime, complementElevation, true, false);
        }

        // one big large update event at the end
        positionsModel.fireTableRowsUpdated(firstIndex, lastIndex, ALL_COLUMNS);

        invokeLater(() -> setSelectedPositions(selectionUpdater.getIndices(), true));
    }

    public void setSelectedPositions(int[] selectedPositions, boolean replaceSelection) {
        if (selectionUpdater == null)
            return;
        selectionUpdater.setSelectedPositions(selectedPositions, replaceSelection);
    }

    public void setSelectedPositions(List<NavigationPosition> selectedPositions) {
        if (selectionUpdater == null)
            return;
        selectionUpdater.setSelectedPositions(selectedPositions);
    }

    private LatLong getMousePosition() {
        Point point = mapViewMoverAndZoomer.getLastMousePoint();
        return point != null ? mapView.getMapViewProjection().fromPixels(point.getX(), point.getY()) :
                mapView.getModel().mapViewPosition.getCenter();
    }

    private boolean isPositionUnderMouse() {
        LatLong latLong = getMousePosition();
        return latLong != null && positionsModel.getClosestPosition(latLong.longitude, latLong.latitude, getThresholdForPixel(latLong)) != -1;
    }

    private boolean isPositionSelected() {
        return selectionUpdater != null && !selectionUpdater.getPositionWithLayers().isEmpty();
    }

    /**
     * Delete removes the position under the mouse or, if there is none, the selected positions.
     */
    private void enableMapActions() {
        ActionManager actionManager = Application.getInstance().getContext().getActionManager();
        actionManager.enableLocal("delete", MAP, isPositionUnderMouse() || isPositionSelected());
        // only offered on a POI of the POI overlay, which is off most of the time
        if (addPoiItem != null)
            addPoiItem.setVisible(getPoiUnderMouse() != null);
    }

    private double getThresholdForPixel(LatLong latLong) {
        return thresholdForPixel(latLong.latitude, mapView.getModel().mapViewPosition.getZoomLevel(), getTileSize(), SELECTION_CIRCLE_IN_PIXEL);
    }

    private void selectPosition(LatLong latLong, Double threshold, boolean replaceSelection) {
        int row = positionsModel.getClosestPosition(latLong.longitude, latLong.latitude, threshold);
        if (row != -1 && !mapViewMoverAndZoomer.isMousePressedOnMarker()) {
            log.info("Selecting position at " + latLong + ", row is " + row);
            mapViewCallback.setSelectedPositions(new int[]{row}, replaceSelection);
        }
    }

    private class SelectPositionAction extends FrameAction {
        public void run() {
            LatLong latLong = getMousePosition();
            if (latLong != null) {
                Double threshold = getThresholdForPixel(latLong);
                selectPosition(latLong, threshold, true);
            }
        }
    }

    private class ExtendSelectionAction extends FrameAction {
        public void run() {
            LatLong latLong = getMousePosition();
            if (latLong != null) {
                Double threshold = getThresholdForPixel(latLong);
                selectPosition(latLong, threshold, false);
            }
        }
    }

    private int getAddRow() {
        List<PositionWithLayer> lastSelectedPositions = selectionUpdater.getPositionWithLayers();
        NavigationPosition lastSelected = !lastSelectedPositions.isEmpty() ? lastSelectedPositions.get(lastSelectedPositions.size() - 1).getPosition() : null;
        return computeAddRow(lastSelected, positionsModel);
    }

    private class AddPositionAction extends FrameAction {
        private void insertPosition(int row, Double longitude, Double latitude) {
            positionsModel.add(row, longitude, latitude, null, null, null, mapViewCallback.createDescription(positionsModel.getRowCount() + 1, null));
            int[] rows = new int[]{row};
            mapViewCallback.complementData(rows, true, true, true, true, false);
            mapViewCallback.setSelectedPositions(rows, true);
        }

        public void run() {
            LatLong latLong = getMousePosition();
            if (latLong != null) {
                if(preferencesModel.getCharacteristicsModel().getSelectedCharacteristics().equals(Route)) {
                    NavigationPosition roadPosition = mapViewCallback.getRoutingService().getSnapToRoadPosition(asNavigationPosition(latLong), mapViewCallback.getTravelMode());
                    if (roadPosition != null) {
                        latLong = asLatLong(roadPosition);
                    }
                }

                int row = getAddRow();
                log.info("Adding position at " + latLong + " to row " + row);
                insertPosition(row, latLong.longitude, latLong.latitude);
            }
        }
    }

    /**
     * Inserts the POI under the mouse with its name, like Find Place inserts a search result:
     * no snapping to a road, and the description is kept instead of being looked up.
     */
    private class AddPoiAction extends FrameAction {
        public void run() {
            PoiMarker poi = getPoiUnderMouse();
            if (poi == null)
                return;

            NavigationPosition position = poi.position();
            int row = getAddRow();
            log.info("Adding POI " + position + " to row " + row);
            positionsModel.add(row, position.getLongitude(), position.getLatitude(), null, null, null, position.getDescription());
            int[] rows = new int[]{row};
            mapViewCallback.complementData(rows, false, true, true, true, false);
            mapViewCallback.setSelectedPositions(rows, true);
        }
    }

    private class DeletePositionAction extends FrameAction {
        private void removePosition(LatLong latLong, Double threshold) {
            int row = positionsModel.getClosestPosition(latLong.longitude, latLong.latitude, threshold);
            log.info("Deleting position at " + latLong + " from row " + row);
            if (row != -1) {
                positionsModel.remove(new int[]{row});
            } else if (isPositionSelected()) {
                log.info("Deleting selected positions");
                Application.getInstance().getContext().getActionManager().run("delete-position");
            }
        }

        public void run() {
            LatLong latLong = getMousePosition();
            if (latLong != null) {
                Double threshold = getThresholdForPixel(latLong);
                removePosition(latLong, threshold);
            }
        }
    }

    private class CenterAction extends FrameAction {
        public void run() {
            mapViewMoverAndZoomer.centerToMousePosition();
        }
    }

    private class SnapToRoadAction extends FrameAction {
        private void updatePosition(NavigationPosition position, NavigationPosition roadPosition) {
            positionsModel.edit(positionsModel.getIndex(position),
                    new PositionColumnValues(asList(LONGITUDE_COLUMN_INDEX, LATITUDE_COLUMN_INDEX),
                            asList(roadPosition.getLongitude(), roadPosition.getLatitude())), true, true);
        }

        public void run() {
            List<NavigationPosition> selectedPositions = toPositions(selectionUpdater.getPositionWithLayers());
            for(NavigationPosition position : selectedPositions) {
                NavigationPosition roadPosition = mapViewCallback.getRoutingService().getSnapToRoadPosition(position, mapViewCallback.getTravelMode());
                if(roadPosition != null) {
                    updatePosition(position, roadPosition);
                }
            }
            setSelectedPositions(selectedPositions);
        }
    }

    private class ZoomAction extends FrameAction {
        private final byte zoomLevelDiff;

        private ZoomAction(int zoomLevelDiff) {
            this.zoomLevelDiff = (byte) zoomLevelDiff;
        }

        public void run() {
            if (mapViewCallback.isRecenterAfterZooming()) {
                List<NavigationPosition> selectedPositions = toPositions(selectionUpdater.getPositionWithLayers());
                NavigationPosition center = !selectedPositions.isEmpty() ? asBoundingBox(selectedPositions).getCenter() : getCenter();
                mapViewMoverAndZoomer.zoomToPosition(zoomLevelDiff, asLatLong(center));
            } else
                mapViewMoverAndZoomer.zoomToMousePosition(zoomLevelDiff);
        }
    }

    private LocalMap getDisplayedMap() {
        return mapsToLayers.isEmpty() ? null : mapsToLayers.keySet().iterator().next();
    }

    // the bounding box of a map set also spans areas between its maps, where nothing is displayed
    static boolean isCovered(BoundingBox boundingBox, LocalMap displayedMap) {
        if (displayedMap == null)
            return false;
        if (displayedMap instanceof MapsforgeMapSet mapSet && !boundingBox.equals(mapSet.getBoundingBox()))
            return mapSet.getMaps().stream().anyMatch(map -> map.getBoundingBox().contains(boundingBox));
        // online maps have no bounding box, they are displayed everywhere
        BoundingBox displayed = displayedMap.getBoundingBox();
        return displayed == null || displayed.contains(boundingBox);
    }

    private class BorderPainter {
        private Polyline mapBorder, routeBorder;

        private Polyline drawBorder(BoundingBox boundingBox) {
            Paint paint = GRAPHIC_FACTORY.createPaint();
            paint.setColor(BLUE);
            paint.setStrokeWidth(3);
            paint.setDashPathEffect(new float[]{3, 12});
            Polyline polyline = new Polyline(asLatLong(boundingBox), paint, getTileSize());
            addLayer(polyline);
            return polyline;
        }

        public void showMapBorder(BoundingBox mapBoundingBox) {
            if (mapBorder != null) {
                removeLayer(mapBorder);
                mapBorder = null;
            }
            if (routeBorder != null) {
                removeLayer(routeBorder);
                routeBorder = null;
            }

            if (mapBoundingBox != null) {
                mapBorder = drawBorder(mapBoundingBox);

                BoundingBox routeBoundingBox = getRouteBoundingBox();
                if (routeBoundingBox != null)
                    routeBorder = drawBorder(routeBoundingBox);

                boolean zoomToMap = routeBoundingBox == null || mapBoundingBox.contains(routeBoundingBox);
                List<NavigationPosition> positions = collectBoundingPositions(mapBoundingBox, zoomToMap ? mapBoundingBox : routeBoundingBox);
                fitAndCenter(asBoundingBox(positions), true,
                        isCovered(mapBoundingBox, getDisplayedMap()) ? MAXIMUM_ZOOM_LEVEL : MAXIMUM_UNCOVERED_BORDER_ZOOM_LEVEL);
            }
        }
    }

    private class MagnifierPainter {
        private Bitmap magnifierIcon;
        private final List<Layer> markers = new ArrayList<>();

        // created on demand and retried after a failure, see SelectionOperation#getMarkerIcon()
        private synchronized Bitmap getMagnifierIcon() {
            if (magnifierIcon == null) {
                try {
                    magnifierIcon = createIcon("magnifier.svg", MAGNIFIER_ICON_HASH, 57, 56);
                } catch (IOException e) {
                    log.severe("Cannot create magnifier icon: " + e);
                }
            }
            return magnifierIcon;
        }

        public void showPositionMagnifier(List<NavigationPosition> positions) {
            if(!markers.isEmpty()) {
                removeLayers(markers);
                markers.clear();
            }

            if(positions != null && !positions.isEmpty()) {
                List<Layer> icons = positions.stream()
                        .map(position -> new Marker(asLatLong(position), getMagnifierIcon(), -10, 13))
                        .collect(Collectors.toList());
                addLayers(icons);
                markers.addAll(icons);
            }
        }
    }

    // listeners

    private class PositionListsModelListener implements ListDataListener {
        public void intervalAdded(ListDataEvent e) {
            updateNonSelectedPositionLists();
        }

        public void intervalRemoved(ListDataEvent e) {
            updateNonSelectedPositionLists();
        }

        public void contentsChanged(ListDataEvent e) {
            // selection changes are fired as contentsChanged: the previously selected
            // list joins the gray set, the newly selected one leaves it
            updateNonSelectedPositionLists();
        }
    }

    private class PositionsModelListener implements TableModelListener {
        public void tableChanged(TableModelEvent e) {
            switch (e.getType()) {
                case INSERT, DELETE -> updateDecoupler.handleUpdate(e.getType(), e.getFirstRow(), e.getLastRow());
                case UPDATE -> {
                    if (positionsModel.isContinousRangeOperation())
                        return;
                    if (!(e.getColumn() == DESCRIPTION_COLUMN_INDEX ||
                            e.getColumn() == LONGITUDE_COLUMN_INDEX ||
                            e.getColumn() == LATITUDE_COLUMN_INDEX ||
                            e.getColumn() == ALL_COLUMNS))
                        return;
                    boolean allRowsChanged = isFirstToLastRow(e);
                    if (allRowsChanged)
                        replaceRoute();
                    else
                        updateDecoupler.handleUpdate(e.getType(), e.getFirstRow(), e.getLastRow());

                    // center and zoom if a file was just loaded
                    if (allRowsChanged && mapViewCallback.isShowAllPositionsAfterLoading())
                        centerAndZoom(getMapBoundingBox(), getRouteBoundingBox(), true, true);
                }
                default -> throw new IllegalArgumentException("Event type " + e.getType() + " is not supported");
            }
        }
    }

    private class CharacteristicsModelListener implements ListDataListener {
        public void intervalAdded(ListDataEvent e) {
        }

        public void intervalRemoved(ListDataEvent e) {
        }

        public void contentsChanged(ListDataEvent e) {
            // ignore events following setRoute()
            if (isIgnoreEvent(e))
                return;
            // move behind OverlayPositionsModel calling DistanceAndTimeAggregator#clearDistancesAndTimes
            // which would clear the already calculated track data
            invokeLater(() -> replaceRoute());
        }
    }

}
