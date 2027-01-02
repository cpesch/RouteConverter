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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapsforge.core.graphics.GraphicFactory;
import org.mapsforge.core.model.Dimension;
import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.MapPosition;
import org.mapsforge.map.reader.MapFile;
import org.mapsforge.map.rendertheme.XmlRenderThemeMenuCallback;
import org.mapsforge.map.rendertheme.XmlRenderThemeStyleLayer;
import org.mapsforge.map.rendertheme.XmlRenderThemeStyleMenu;
import slash.navigation.base.BaseRoute;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.converter.gui.models.ColorModel;
import slash.navigation.converter.gui.models.FixMapMode;
import slash.navigation.converter.gui.models.FixMapModeModel;
import slash.navigation.converter.gui.models.MapPreferencesModel;
import slash.navigation.converter.gui.models.PositionListsModel;
import slash.navigation.converter.gui.models.PositionsModel;
import slash.navigation.gui.models.BooleanModel;
import slash.navigation.gui.models.IntegerModel;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.maps.tileserver.TileServerMapManager;
import slash.navigation.mapview.mapsforge.helpers.MapViewMoverAndZoomer;
import slash.navigation.mapview.mapsforge.lines.Line;
import slash.navigation.mapview.mapsforge.lines.Polyline;
import slash.navigation.mapview.mapsforge.renderer.NonSelectedPositionListsRenderer;
import slash.navigation.mapview.mapsforge.updater.UpdateDecoupler;

import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.ListDataListener;
import java.awt.event.ComponentEvent;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static java.awt.EventQueue.invokeAndWait;
import static java.awt.event.ComponentEvent.COMPONENT_RESIZED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mapsforge.core.util.LatLongUtils.zoomForBounds;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static slash.navigation.maps.mapsforge.helpers.MapUtil.toBoundingBox;

public class MapsforgeMapViewTest {
    private final MapsforgeMapView mapView = new MapsforgeMapView();
    private MapsforgeMapManager mapManager;

    @BeforeEach
    public void setUp() throws Exception {
        TileServerMapManager tileServerMapManager = mock(TileServerMapManager.class);
        when(tileServerMapManager.getAvailableMapsModel()).thenReturn(new ItemTableModel<>(1));
        when(tileServerMapManager.getAvailableVectorMapsModel()).thenReturn(new ItemTableModel<>(1));

        mapManager = new MapsforgeMapManager(mock(), tileServerMapManager);

        MapsforgeMapViewCallback callback = mock(MapsforgeMapViewCallback.class);
        when(callback.getMapsforgeMapManager()).thenReturn(mapManager);

        Field mapViewCallback = MapsforgeMapView.class.getDeclaredField("mapViewCallback");
        mapViewCallback.setAccessible(true);
        mapViewCallback.set(mapView, callback);

        MapPreferencesModel preferencesModel = mock(MapPreferencesModel.class);
        FixMapModeModel fixMapModeModel = mock(FixMapModeModel.class);
        when(fixMapModeModel.getFixMapMode()).thenReturn(FixMapMode.No);
        when(preferencesModel.getFixMapModeModel()).thenReturn(fixMapModeModel);

        Field preferencesModelField = MapsforgeMapView.class.getDeclaredField("preferencesModel");
        preferencesModelField.setAccessible(true);
        preferencesModelField.set(mapView, preferencesModel);
    }

    @Test
    public void testBoundingBox() {
        BoundingBox from = new BoundingBox(new SimpleNavigationPosition(10.18587, 53.49249), new SimpleNavigationPosition(10.06767, 53.40451));
        org.mapsforge.core.model.BoundingBox to = mapView.asMapsforgeBoundingBox(from);
        assertNotNull(to);
        BoundingBox roundtrip = toBoundingBox(to);
        assertEquals(roundtrip, from);
    }

    @Test
    public void testClampLatitude() {
        assertEquals(90.0, MapsforgeMapView.clampLatitude(95.3), 0.0);
        assertEquals(-90.0, MapsforgeMapView.clampLatitude(-120.0), 0.0);
        assertEquals(45.5, MapsforgeMapView.clampLatitude(45.5), 0.0);
        assertEquals(0.0, MapsforgeMapView.clampLatitude(Double.NaN), 0.0);
    }

    @Test
    public void testClampLongitude() {
        assertEquals(180.0, MapsforgeMapView.clampLongitude(200.0), 0.0);
        assertEquals(-180.0, MapsforgeMapView.clampLongitude(-181.0), 0.0);
        assertEquals(0.0, MapsforgeMapView.clampLongitude(Double.NaN), 0.0);
    }

    @Test
    public void testAsLatLongClampsOutOfRangeLatitude() {
        LatLong latLong = mapView.asLatLong(new SimpleNavigationPosition(10.0, 95.3));
        assertNotNull(latLong);
        assertEquals(90.0, latLong.latitude, 0.0);
        assertEquals(10.0, latLong.longitude, 0.0);
    }

    @Test
    public void testAsLatLongLeavesInRangePositionUnchanged() {
        LatLong latLong = mapView.asLatLong(new SimpleNavigationPosition(10.18587, 53.49249));
        assertNotNull(latLong);
        assertEquals(53.49249, latLong.latitude, 0.0);
        assertEquals(10.18587, latLong.longitude, 0.0);
    }

    @Test
    public void testAsMapsforgeBoundingBoxClampsOutOfRangeLatitude() {
        BoundingBox from = new BoundingBox(new SimpleNavigationPosition(10.0, 95.0), new SimpleNavigationPosition(5.0, 50.0));
        org.mapsforge.core.model.BoundingBox to = mapView.asMapsforgeBoundingBox(from);
        assertNotNull(to);
        assertEquals(90.0, to.maxLatitude, 0.0);
        assertEquals(50.0, to.minLatitude, 0.0);
    }

    @Test
    public void testAsMapsforgeBoundingBoxReordersAfterClampingNaNCorner() {
        // southWest latitude is NaN (clamps to 0.0), northEast latitude is a valid but
        // out-of-range value (clamps to -90.0): clamping each corner independently would
        // invert minLatitude/maxLatitude and crash the mapsforge BoundingBox constructor.
        BoundingBox from = new BoundingBox(new SimpleNavigationPosition(10.0, -95.0), new SimpleNavigationPosition(5.0, Double.NaN));
        org.mapsforge.core.model.BoundingBox to = mapView.asMapsforgeBoundingBox(from);
        assertNotNull(to);
        assertEquals(-90.0, to.minLatitude, 0.0);
        assertEquals(0.0, to.maxLatitude, 0.0);
    }

    @Test
    public void testThemeStylesAreDuplicatedWhenMenuContainsEquivalentLayers() throws Exception {
        XmlRenderThemeStyleMenu renderThemeStyleMenu = mock(XmlRenderThemeStyleMenu.class);
        XmlRenderThemeStyleLayer hiking = createStyleLayer("hiking", "Hiking", "paths");
        XmlRenderThemeStyleLayer hikingDuplicate = createStyleLayer("hiking", "Hiking", "paths");
        XmlRenderThemeStyleLayer cycling = createStyleLayer("cycling", "Cycling", "cycleways");

        Map<String, XmlRenderThemeStyleLayer> layers = new LinkedHashMap<>();
        layers.put("hiking", hiking);
        layers.put("hiking-alias", hikingDuplicate);
        layers.put("cycling", cycling);

        when(renderThemeStyleMenu.getLayers()).thenReturn(layers);
        when(renderThemeStyleMenu.getDefaultValue()).thenReturn("hiking");
        when(renderThemeStyleMenu.getDefaultLanguage()).thenReturn("en");
        when(renderThemeStyleMenu.getLayer("hiking")).thenReturn(hiking);

        createMenuCallback().getCategories(renderThemeStyleMenu);

        assertEquals(2, mapManager.getAvailableThemeStylesModel().getRowCount(),
                "Equivalent styles should only appear once after a map/theme switch");
    }

    @Test
    public void testInvisibleThemeStylesAreNotSelectable() throws Exception {
        XmlRenderThemeStyleMenu renderThemeStyleMenu = mock(XmlRenderThemeStyleMenu.class);
        XmlRenderThemeStyleLayer hiddenParent = createStyleLayer("totm-base", "Base", false, "roads");
        XmlRenderThemeStyleLayer hiking = createStyleLayer("totm-hiking", "Hiking", true, "paths");
        XmlRenderThemeStyleLayer cycling = createStyleLayer("totm-cycling", "Cycling", true, "cycleways");

        Map<String, XmlRenderThemeStyleLayer> layers = new LinkedHashMap<>();
        layers.put("totm-base", hiddenParent);
        layers.put("totm-hiking", hiking);
        layers.put("totm-cycling", cycling);

        when(renderThemeStyleMenu.getLayers()).thenReturn(layers);
        when(renderThemeStyleMenu.getDefaultValue()).thenReturn("totm-hiking");
        when(renderThemeStyleMenu.getDefaultLanguage()).thenReturn("en");
        when(renderThemeStyleMenu.getLayer("totm-hiking")).thenReturn(hiking);

        createMenuCallback().getCategories(renderThemeStyleMenu);

        assertEquals(2, mapManager.getAvailableThemeStylesModel().getRowCount(),
                "Only visible styles should be exposed in the theme style selector");
        assertNull(mapManager.getAvailableThemeStylesModel().getItemByUrl("totm-base"),
                "Hidden layers must stay internal and not become selectable styles");
    }

    @Test
    public void testVisibleDefaultThemeStyleRemainsSelectedAfterFiltering() throws Exception {
        XmlRenderThemeStyleMenu renderThemeStyleMenu = mock(XmlRenderThemeStyleMenu.class);
        XmlRenderThemeStyleLayer hiddenParent = createStyleLayer("totm-base", "Base", false, "roads");
        XmlRenderThemeStyleLayer hiking = createStyleLayer("totm-hiking", "Hiking", true, "paths");
        XmlRenderThemeStyleLayer cycling = createStyleLayer("totm-cycling", "Cycling", true, "cycleways");

        Map<String, XmlRenderThemeStyleLayer> layers = new LinkedHashMap<>();
        layers.put("totm-base", hiddenParent);
        layers.put("totm-cycling", cycling);
        layers.put("totm-hiking", hiking);

        when(renderThemeStyleMenu.getLayers()).thenReturn(layers);
        when(renderThemeStyleMenu.getDefaultValue()).thenReturn("totm-hiking");
        when(renderThemeStyleMenu.getDefaultLanguage()).thenReturn("en");
        when(renderThemeStyleMenu.getLayer("totm-hiking")).thenReturn(hiking);

        createMenuCallback().getCategories(renderThemeStyleMenu);

        assertEquals("totm-hiking", mapManager.getAppliedThemeStyleModel().getItem().getUrl(),
                "The visible default style from the theme menu should stay selected");
    }

    private XmlRenderThemeMenuCallback createMenuCallback() throws Exception {
        Class<?> menuCallbackClass = Class.forName(MapsforgeMapView.class.getName() + "$MenuCallback");
        Constructor<?> constructor = menuCallbackClass.getDeclaredConstructor(MapsforgeMapView.class);
        constructor.setAccessible(true);
        return (XmlRenderThemeMenuCallback) constructor.newInstance(mapView);
    }

    private XmlRenderThemeStyleLayer createStyleLayer(String id, String title, String... categories) {
        return createStyleLayer(id, title, true, categories);
    }

    private XmlRenderThemeStyleLayer createStyleLayer(String id, String title, boolean visible, String... categories) {
        XmlRenderThemeStyleLayer layer = mock(XmlRenderThemeStyleLayer.class);
        when(layer.getId()).thenReturn(id);
        when(layer.getTitle(anyString())).thenReturn(title);
        when(layer.isVisible()).thenReturn(visible);
        when(layer.getCategories()).thenReturn(new LinkedHashSet<>(Set.of(categories)));
        when(layer.getOverlays()).thenReturn(Collections.emptyList());
        return layer;
    }

    // --- background map failure modes ----------------------------------------
    // setBackgroundMap builds new MapFile(file) first; a corrupt or missing file makes the
    // mapsforge header check throw before any Swing-heavy code, and the catch must log + null
    // the layer instead of letting the exception escape on the EDT (which left a blank map with
    // nothing logged -- error report 1311).

    @Test
    public void testMapFileRejectsTruncatedGarbage() throws IOException {
        File corrupt = File.createTempFile("not-a-map", ".map");
        corrupt.deleteOnExit();
        Files.write(corrupt.toPath(), "this is not a mapsforge binary map file".getBytes());
        assertThrows(RuntimeException.class, () -> new MapFile(corrupt));
    }

    @Test
    public void testMapFileRejectsMissingFile() {
        File missing = new File(System.getProperty("java.io.tmpdir"), "missing-" + System.nanoTime() + ".map");
        assertThrows(RuntimeException.class, () -> new MapFile(missing));
    }

    @Test
    public void testSetBackgroundMapWithCorruptFileDoesNotThrowAndClearsLayer() throws Exception {
        File corrupt = File.createTempFile("not-a-map", ".map");
        corrupt.deleteOnExit();
        Files.write(corrupt.toPath(), "this is not a mapsforge binary map file".getBytes());

        mapView.setBackgroundMap(corrupt); // must not throw
        assertNull(backgroundLayerOf(mapView));
    }

    @Test
    public void testSetBackgroundMapWithMissingFileDoesNotThrowAndClearsLayer() throws Exception {
        File missing = new File(System.getProperty("java.io.tmpdir"), "missing-" + System.nanoTime() + ".map");

        mapView.setBackgroundMap(missing); // must not throw
        assertNull(backgroundLayerOf(mapView));
    }

    private static Object backgroundLayerOf(MapsforgeMapView mapView) throws Exception {
        Field field = MapsforgeMapView.class.getDeclaredField("backgroundLayer");
        field.setAccessible(true);
        return field.get(mapView);
    }

    // --- non-selected position list rebuild coalescing (issue #150 / spec 00015) --------------
    // repaintPositionListListener is the ChangeListener field that initialize() wires onto
    // RouteColorModel, RouteLineWidthModel, TrackColorModel, TrackLineWidthModel and
    // WaypointColorModel; driving it directly (instead of the full initialize() GUI bootstrap)
    // still exercises the real production listener instance and its delegation to
    // NonSelectedPositionListsRenderer.update(), whose own coalescing is unit-tested in
    // NonSelectedPositionListsRendererTest.

    private static class CountingPositionListsModel implements PositionListsModel {
        final AtomicInteger rebuilds = new AtomicInteger();
        public List<BaseRoute<?, ?>> getRoutes() { rebuilds.incrementAndGet(); return new ArrayList<>(); }
        public BaseRoute<?, ?> getSelectedRoute() { return null; }
        public void addListDataListener(ListDataListener l) { }
        public void removeListDataListener(ListDataListener l) { }
    }

    @Test
    public void testColorChangeCoalescesNonSelectedPositionListsRebuild() throws Exception {
        CountingPositionListsModel positionListsModel = new CountingPositionListsModel();
        NonSelectedPositionListsRenderer renderer = new NonSelectedPositionListsRenderer(mapView, positionListsModel,
                mock(ColorModel.class), mock(ColorModel.class), mock(IntegerModel.class), mock(IntegerModel.class),
                mock(BooleanModel.class), mock(GraphicFactory.class));
        setField(mapView, "nonSelectedPositionListsRenderer", renderer);
        setField(mapView, "updateDecoupler", mock(UpdateDecoupler.class));

        ChangeListener repaintPositionListListener = (ChangeListener) getField(mapView, "repaintPositionListListener");

        // simulate several route/track/waypoint color + line-width change events reaching the
        // same listener field within one drag, as RouteColorModel/TrackLineWidthModel/... do
        invokeAndWait(() -> {
            for (int i = 0; i < 5; i++)
                repaintPositionListListener.stateChanged(new ChangeEvent(this));
        });

        invokeAndWait(() -> { });   // drain the EDT so the deferred rebuild runs

        assertEquals(1,
                positionListsModel.rebuilds.get(), "multiple color/line-width change events must coalesce into a single non-selected rebuild");
    }

    private static void setField(Object target, String fieldName, Object value) throws Exception {
        Field field = MapsforgeMapView.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object getField(Object target, String fieldName) throws Exception {
        Field field = MapsforgeMapView.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(target);
    }

    // --- re-fit decision after a map dimension change (issue #274) -----------------------------
    // On macOS, fitAndCenter() can run before the frame layout has settled (the profile pane below
    // the map has not taken its height yet), fitting the route against a taller-than-final map and
    // picking a zoom one level too close. shouldRefitAfterResize() is the pure decision of whether
    // a dimension change shortly afterwards should redo that fit -- extracted so it is testable
    // without a real window, mirroring testDeviceScaleFactor() below. The window is always measured
    // from the original fit (refitAfterResize() never resets the stored timestamp), and either a
    // zoom or a pan since the fit counts as user interaction that abandons it.

    // --- isCovered(): whether the displayed map shows something around the border of a map -------

    private static BoundingBox box(double west, double south, double east, double north) {
        return new BoundingBox(new SimpleNavigationPosition(east, north), new SimpleNavigationPosition(west, south));
    }

    private static MapsforgeFileMap mapWith(BoundingBox boundingBox) {
        MapsforgeFileMap map = mock(MapsforgeFileMap.class);
        when(map.getBoundingBox()).thenReturn(boundingBox);
        return map;
    }

    private static final BoundingBox BERLIN = box(13.0, 52.3, 13.8, 52.7);
    private static final BoundingBox BRANDENBURG = box(11.2, 51.3, 14.8, 53.6);
    private static final BoundingBox LOWER_SAXONY = box(6.6, 51.2, 11.6, 53.9);
    private static final BoundingBox MECKLENBURG = box(10.5, 53.1, 14.5, 54.7);

    @Test
    public void testBorderIsCoveredByTheDisplayedMap() {
        assertTrue(MapsforgeMapView.isCovered(BERLIN, mapWith(BRANDENBURG)));
        assertTrue(MapsforgeMapView.isCovered(BERLIN, mapWith(BERLIN)));
        assertFalse(MapsforgeMapView.isCovered(BERLIN, mapWith(MECKLENBURG)));
        assertFalse(MapsforgeMapView.isCovered(BERLIN, null));
    }

    @Test
    public void testBorderIsCoveredByAnOnlineMap() {
        assertTrue(MapsforgeMapView.isCovered(BERLIN, new TileDownloadMap("OSM", "https://a/tiles", true, null, null)));
    }

    @Test
    public void testBorderBetweenTheMapsOfASetIsNotCovered() {
        MapsforgeMapSet mapSet = mock(MapsforgeMapSet.class);
        BoundingBox both = box(6.6, 51.2, 14.5, 54.7);
        List<MapsforgeFileMap> maps = List.of(mapWith(LOWER_SAXONY), mapWith(MECKLENBURG));
        when(mapSet.getBoundingBox()).thenReturn(both);
        when(mapSet.getMaps()).thenReturn(maps);

        assertTrue(both.contains(BERLIN));
        assertFalse(MapsforgeMapView.isCovered(BERLIN, mapSet));
        assertTrue(MapsforgeMapView.isCovered(box(8.4, 53.0, 9.0, 53.3), mapSet));
        assertTrue(MapsforgeMapView.isCovered(box(6.6, 51.2, 14.5, 54.7), mapSet));
    }

    @Test
    public void testRefitsWhenFitPendingAndDimensionChangedWithinWindow() {
        assertEquals(true, MapsforgeMapView.shouldRefitAfterResize(true, true, 0, 2000, false));
        assertEquals(true, MapsforgeMapView.shouldRefitAfterResize(true, true, 2000, 2000, false));
    }

    @Test
    public void testDoesNotRefitWithoutAPendingFit() {
        assertEquals(false, MapsforgeMapView.shouldRefitAfterResize(false, true, 0, 2000, false));
    }

    @Test
    public void testDoesNotRefitWhenDimensionDidNotChange() {
        assertEquals(false, MapsforgeMapView.shouldRefitAfterResize(true, false, 0, 2000, false));
    }

    @Test
    public void testDoesNotRefitOutsideTheTimeWindow() {
        assertEquals(false, MapsforgeMapView.shouldRefitAfterResize(true, true, 2001, 2000, false));
    }

    @Test
    public void testDoesNotRefitAfterUserInteraction() {
        // a fit the user has zoomed away from must not be repeated, even if still within the window
        assertEquals(false, MapsforgeMapView.shouldRefitAfterResize(true, true, 0, 2000, true));
    }

    @Test
    public void testRefitWindowIsMeasuredFromTheOriginalFitAcrossAChainOfResizes() {
        // three resizes arrive 1500ms apart; if the window were reset on every refit instead of
        // kept from the original fit, the third would still land inside a fresh 2000ms window and
        // wrongly refit again -- it must not, however many resizes arrived in between
        long refitWindowMillis = 2000;
        long firstResizeMillisSinceOriginalFit = 1500;
        long secondResizeMillisSinceOriginalFit = 3000;
        long thirdResizeMillisSinceOriginalFit = 4500;

        assertEquals(true, MapsforgeMapView.shouldRefitAfterResize(true, true, firstResizeMillisSinceOriginalFit, refitWindowMillis, false));
        assertEquals(false, MapsforgeMapView.shouldRefitAfterResize(true, true, secondResizeMillisSinceOriginalFit, refitWindowMillis, false));
        assertEquals(false, MapsforgeMapView.shouldRefitAfterResize(true, true, thirdResizeMillisSinceOriginalFit, refitWindowMillis, false));
    }

    @Test
    public void testDoesNotRefitAfterUserPanned() {
        // a pan (center changed, zoom unchanged) must abandon the pending fit just like a zoom
        // does -- refitAfterResize() folds zoomChanged || centerChanged into this single flag
        boolean zoomChanged = false;
        boolean centerChanged = true;
        assertEquals(false, MapsforgeMapView.shouldRefitAfterResize(true, true, 0, 2000, zoomChanged || centerChanged));
    }

    // --- isPannedSinceFit(): whether the map's live center counts as moved away from the fit's
    // target (issue #274 follow-up) -----------------------------------------------------------
    // fitAndCenter() must store the center the fit is heading for, not the live center
    // read back immediately after calling animateTo() -- that animation is still in progress and
    // the live center legitimately differs from the target without any user action.

    @Test
    public void testIsPannedSinceFitWhenAnimationInProgress() {
        LatLong current = new LatLong(1.0, 1.0);
        LatLong target = new LatLong(2.0, 2.0);
        assertEquals(false, MapsforgeMapView.isPannedSinceFit(true, current, target));
    }

    @Test
    public void testIsPannedSinceFitWhenCenterDiffersAndNoAnimation() {
        LatLong current = new LatLong(1.0, 1.0);
        LatLong target = new LatLong(2.0, 2.0);
        assertEquals(true, MapsforgeMapView.isPannedSinceFit(false, current, target));
    }

    @Test
    public void testIsPannedSinceFitWhenCenterEqualsTargetAndNoAnimation() {
        LatLong center = new LatLong(1.0, 1.0);
        assertEquals(false, MapsforgeMapView.isPannedSinceFit(false, center, center));
    }

    @Test
    public void testIsPannedSinceFitWithNullTargetIsNotAPan() {
        LatLong current = new LatLong(1.0, 1.0);
        assertEquals(false, MapsforgeMapView.isPannedSinceFit(false, current, null));
    }

    // --- fit requested before the map has its first dimension ----------------------------------
    // a file given at startup can be loaded before the map is laid out; the fit must then happen
    // as soon as the first dimension arrives instead of leaving the map at its initial zoom.

    private AwtGraphicMapView createMapViewWithoutDimension() throws Exception {
        AwtGraphicMapView view = new AwtGraphicMapView();
        view.getModel().mapViewPosition.setMapPosition(new MapPosition(new LatLong(35.0, -25.0), (byte) 2), false);
        setField(mapView, "mapView", view);
        return view;
    }

    private void showAllPositionsOf(BoundingBox boundingBox) throws Exception {
        BaseRoute<?, ?> route = mock(BaseRoute.class);
        doReturn(List.of(boundingBox.northEast(), boundingBox.southWest())).when(route).getPositions();
        PositionsModel positionsModel = mock(PositionsModel.class);
        doReturn(route).when(positionsModel).getRoute();
        setField(mapView, "positionsModel", positionsModel);
        mapView.showAllPositions();
    }

    private void layOut(AwtGraphicMapView view, int width, int height) {
        view.setSize(width, height);
        mapView.createResizer(view).componentResized(new ComponentEvent(view, COMPONENT_RESIZED));
    }

    private byte zoomToFit(BoundingBox boundingBox, int width, int height) {
        return zoomForBounds(new Dimension(width, height), mapView.asMapsforgeBoundingBox(boundingBox), mapView.getTileSize());
    }

    @Test
    public void testFitBeforeFirstDimensionIsCarriedOutWhenItArrives() throws Exception {
        AwtGraphicMapView view = createMapViewWithoutDimension();
        try {
            showAllPositionsOf(BERLIN);
            assertEquals(2, view.getModel().mapViewPosition.getZoomLevel());

            layOut(view, 800, 600);

            byte expected = zoomToFit(BERLIN, 800, 600);
            assertTrue(expected > 2);
            assertEquals(expected, view.getModel().mapViewPosition.getZoomLevel());
        } finally {
            view.destroy();
        }
    }

    @Test
    public void testLatestFitBeforeFirstDimensionWins() throws Exception {
        AwtGraphicMapView view = createMapViewWithoutDimension();
        try {
            showAllPositionsOf(BRANDENBURG);
            showAllPositionsOf(BERLIN);
            layOut(view, 800, 600);
            assertEquals(zoomToFit(BERLIN, 800, 600), view.getModel().mapViewPosition.getZoomLevel());
        } finally {
            view.destroy();
        }
    }

    @Test
    public void testDeferredFitIsCarriedOutOnlyOnce() throws Exception {
        AwtGraphicMapView view = createMapViewWithoutDimension();
        try {
            showAllPositionsOf(BERLIN);
            layOut(view, 800, 600);

            view.getModel().mapViewPosition.setZoomLevel((byte) 5, false);
            layOut(view, 1000, 800);
            assertEquals(5, view.getModel().mapViewPosition.getZoomLevel());
        } finally {
            view.destroy();
        }
    }

    @Test
    public void testDeferredFitDoesNotOverrideTheUser() throws Exception {
        AwtGraphicMapView view = createMapViewWithoutDimension();
        try {
            showAllPositionsOf(BERLIN);
            new MapViewMoverAndZoomer(view, view.getLayerManager(), mapView::cancelDeferredFit).animateCenter(0, 0);
            layOut(view, 800, 600);
            assertEquals(2, view.getModel().mapViewPosition.getZoomLevel());
        } finally {
            view.destroy();
        }
    }

    @Test
    public void testDeferredFitDoesNotOverrideAnExplicitCenter() throws Exception {
        AwtGraphicMapView view = createMapViewWithoutDimension();
        try {
            showAllPositionsOf(BERLIN);
            mapView.setCenter(new SimpleNavigationPosition(2.35, 48.85));
            layOut(view, 800, 600);
            assertEquals(2, view.getModel().mapViewPosition.getZoomLevel());
        } finally {
            view.destroy();
        }
    }

    // --- tolerating a null layer when adding/removing (issue #297) -----------------------------
    // a position-list renderer's layer may not be created yet or may already be destroyed when
    // addLayer()/removeLayer() runs on the EDT; withoutNullLayers() is the pure filter extracted
    // from addLayers()/removeLayers() so the null-tolerance can be tested without booting a real
    // mapsforge LayerManager.

    @Test
    public void testWithoutNullLayersDropsNullEntries() {
        org.mapsforge.map.layer.Layer layer = mock(org.mapsforge.map.layer.Layer.class);
        List<org.mapsforge.map.layer.Layer> withNulls = new ArrayList<>(List.of(layer));
        withNulls.add(null);

        List<org.mapsforge.map.layer.Layer> filtered = MapsforgeMapView.withoutNullLayers(withNulls);

        assertEquals(List.of(layer), filtered);
    }

    @Test
    public void testWithoutNullLayersOfAllNullsIsEmpty() {
        List<org.mapsforge.map.layer.Layer> allNulls = new ArrayList<>();
        allNulls.add(null);
        allNulls.add(null);

        List<org.mapsforge.map.layer.Layer> filtered = MapsforgeMapView.withoutNullLayers(allNulls);

        assertEquals(0, filtered.size());
    }

    // --- overlay group layer stays attached across handleOverlays() calls (thread-leak fix) --
    // shouldAttachOverlayLayer() is the pure guard extracted from handleOverlays(): removing and
    // re-adding the already-attached overlay group layer would give every TileDownloadLayer in it
    // a new job queue and new download threads that are never started, while the old ones never
    // finish -- so a second handleOverlays() call must not touch an already-attached layer.

    @Test
    public void testShouldAttachOverlayLayerWhenNotYetAttached() {
        assertEquals(true, MapsforgeMapView.shouldAttachOverlayLayer(-1));
    }

    @Test
    public void testShouldNotAttachOverlayLayerWhenAlreadyAttached() {
        assertEquals(false, MapsforgeMapView.shouldAttachOverlayLayer(0));
        assertEquals(false, MapsforgeMapView.shouldAttachOverlayLayer(2));
    }

    @Test
    public void testDeviceScaleFactor() {
        // Windows: the screen resolution already contains the display scale
        assertEquals(1.5f, MapsforgeMapView.getDeviceScaleFactor(1.5f, true, 1.5, 1f), 0.001f);
        // macOS Retina and Linux with GDK_SCALE: Java2D scales
        assertEquals(2f, MapsforgeMapView.getDeviceScaleFactor(1f, false, 2.0, 1f), 0.001f);
        // Linux desktop scaled without GDK_SCALE: only FlatLaf scales
        assertEquals(2f, MapsforgeMapView.getDeviceScaleFactor(1f, false, 1.0, 2f), 0.001f);
        assertEquals(1.5f, MapsforgeMapView.getDeviceScaleFactor(1f, false, 1.0, 1.5f), 0.001f);
        // a larger text size on top of the display scale does not enlarge the map further
        assertEquals(2f, MapsforgeMapView.getDeviceScaleFactor(1f, false, 2.0, 1.25f), 0.001f);
        // unscaled
        assertEquals(1f, MapsforgeMapView.getDeviceScaleFactor(1f, false, 1.0, 1f), 0.001f);
    }

    @Test
    public void testRoutedLegsAreTheCalculatedWaysOnly() {
        LatLong from = new LatLong(52.0, 13.0), between = new LatLong(52.5, 13.25), to = new LatLong(53.0, 14.0);
        mapView.getTrackLayer().layers.add(new Line(from, to, null, 256));
        assertEquals(List.of(), mapView.getRoutedLegs());

        mapView.getTrackLayer().layers.add(new Polyline(List.of(from, between, to), null, 256));
        assertEquals(List.of(List.of(new SimpleNavigationPosition(13.0, 52.0), new SimpleNavigationPosition(13.25, 52.5),
                new SimpleNavigationPosition(14.0, 53.0))), mapView.getRoutedLegs());
    }
}
