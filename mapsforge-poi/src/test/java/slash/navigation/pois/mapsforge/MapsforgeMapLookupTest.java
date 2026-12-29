package slash.navigation.pois.mapsforge;

import org.junit.jupiter.api.Test;
import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.Tag;
import org.mapsforge.core.model.Tile;
import org.mapsforge.map.datastore.MapReadResult;
import org.mapsforge.map.datastore.PointOfInterest;
import org.mapsforge.map.datastore.Way;
import org.mapsforge.map.reader.MapFile;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.geocoding.CategorizedNavigationPosition;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static slash.navigation.pois.mapsforge.MapsforgeGeocodingHelper.normalize;

public class MapsforgeMapLookupTest {
    private static final BoundingBox MAP_BOUNDS = new BoundingBox(14.0, 53.0, 13.0, 52.0);
    private static final BoundingBox VISIBLE_BOUNDS = new BoundingBox(13.60, 52.60, 13.30, 52.30);
    private static final NavigationPosition CENTER = MAP_BOUNDS.getCenter();

    @Test
    public void returnsEmptyListWhenBoundsAreNull() {
        MapFile mapFile = mock(MapFile.class);
        MapsforgeMapLookup lookup = new MapsforgeMapLookup();

        List<CategorizedNavigationPosition> results = lookup.search(List.of(mapFile), normalize("Berlin"), null, CENTER);

        assertNotNull(results);
        assertTrue(results.isEmpty());
        verifyNoInteractions(mapFile);
    }

    @Test
    public void searchesNamesNameVariantsAndCategoriesButIgnoresAddressOnlyTags() {
        MapFile mapFile = mock(MapFile.class);
        when(mapFile.readNamedItems(any(Tile.class), any(Tile.class))).thenReturn(readResult(
                poi(13.4050, 52.5200, new Tag("name", "Prague"), new Tag("name:cs", "Praha"), new Tag("place", "city")),
                poi(13.4100, 52.5210, new Tag("amenity", "fuel")),
                poi(13.4110, 52.5220, new Tag("addr:street", "Main Street"), new Tag("addr:housenumber", "1"))
        ));
        MapsforgeMapLookup lookup = new MapsforgeMapLookup();

        List<CategorizedNavigationPosition> multilingual = lookup.search(List.of(mapFile), normalize("Praha"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, multilingual.size());
        assertEquals("Praha", multilingual.get(0).getDescription());
        assertEquals("city", categoryOf(multilingual.get(0)));

        List<CategorizedNavigationPosition> category = lookup.search(List.of(mapFile), normalize("fuel"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, category.size());
        assertEquals("fuel", category.get(0).getDescription());
        assertNull(categoryOf(category.get(0)));

        assertTrue(lookup.search(List.of(mapFile), normalize("Main Street"), VISIBLE_BOUNDS, CENTER).isEmpty());
    }

    @Test
    public void sortsByDistanceAndLimitsResults() {
        MapFile mapFile = mock(MapFile.class);
        List<PointOfInterest> pois = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            double offset = i * 0.001;
            pois.add(poi(CENTER.getLongitude() + offset, CENTER.getLatitude() + offset, new Tag("name", "Test " + i)));
        }
        when(mapFile.readNamedItems(any(Tile.class), any(Tile.class))).thenReturn(readResult(pois.toArray(new PointOfInterest[0])));
        MapsforgeMapLookup lookup = new MapsforgeMapLookup();

        List<CategorizedNavigationPosition> results = lookup.search(List.of(mapFile), normalize("test"), MAP_BOUNDS, CENTER);

        assertEquals(50, results.size());
        assertEquals("Test 0", results.get(0).getDescription());
        assertEquals("Test 49", results.get(49).getDescription());
    }

    @Test
    public void reverseLookupReturnsNearestNamedFeatureWithinRadius() {
        MapFile mapFile = mock(MapFile.class);
        when(mapFile.readNamedItems(any(Tile.class), any(Tile.class))).thenReturn(readResult(
                poi(13.4005, 52.5005, new Tag("name", "Near Place"), new Tag("place", "hamlet")),
                poi(13.4060, 52.5060, new Tag("name", "Farther Place"), new Tag("place", "hamlet"))
        ));
        MapsforgeMapLookup lookup = new MapsforgeMapLookup();

        String address = lookup.lookup(List.of(mapFile), new SimpleNavigationPosition(13.4000, 52.5000));

        assertEquals("Near Place (hamlet)", address);
    }

    @Test
    public void usesWayLabelPositionBeforeWayGeometry() {
        MapFile mapFile = mock(MapFile.class);
        LatLong geometryPoint = new LatLong(52.1000, 13.1000);
        LatLong labelPosition = new LatLong(52.5200, 13.4050);
        when(mapFile.readNamedItems(any(Tile.class), any(Tile.class))).thenReturn(readResult(way(
                new LatLong[][]{{geometryPoint}}, labelPosition, new Tag("name", "Label Way"), new Tag("highway", "residential")
        )));
        MapsforgeMapLookup lookup = new MapsforgeMapLookup();

        List<CategorizedNavigationPosition> results = lookup.search(List.of(mapFile), normalize("Label"), VISIBLE_BOUNDS, CENTER);

        assertEquals(1, results.size());
        assertEquals(labelPosition.longitude, results.get(0).getLongitude(), 0.0);
        assertEquals(labelPosition.latitude, results.get(0).getLatitude(), 0.0);
        assertEquals("Label Way", results.get(0).getDescription());
        assertEquals("residential", categoryOf(results.get(0)));
    }

    @Test
    public void fallsBackToFirstWayGeometryPoint() {
        MapFile mapFile = mock(MapFile.class);
        LatLong geometryPoint = new LatLong(52.5200, 13.4050);
        when(mapFile.readNamedItems(any(Tile.class), any(Tile.class))).thenReturn(readResult(way(
                new LatLong[][]{{geometryPoint}}, null, new Tag("name", "Geometry Way"), new Tag("highway", "service")
        )));
        MapsforgeMapLookup lookup = new MapsforgeMapLookup();

        List<CategorizedNavigationPosition> results = lookup.search(List.of(mapFile), normalize("Geometry"), VISIBLE_BOUNDS, CENTER);

        assertEquals(1, results.size());
        assertEquals(geometryPoint.longitude, results.get(0).getLongitude(), 0.0);
        assertEquals(geometryPoint.latitude, results.get(0).getLatitude(), 0.0);
        assertEquals("Geometry Way", results.get(0).getDescription());
        assertEquals("service", categoryOf(results.get(0)));
    }

    @Test
    public void readsCategoriesFromPoiTagsOfHeader() {
        MapFile mapFile = mock(MapFile.class);
        MapsforgeMapLookup lookup = spy(new MapsforgeMapLookup());
        doReturn(new Tag[]{new Tag("shop", "bakery"), new Tag("amenity", "fast_food"), new Tag("amenity", "bank"),
                new Tag("name", "ignored"), new Tag("ele", "%f"), new Tag("natural", "%s")}).when(lookup).readPoiTags(mapFile);

        List<PoiCategory> categories = lookup.readCategories(List.of(mapFile));

        assertEquals(List.of("amenity", "shop"), categories.stream().map(PoiCategory::key).toList());
        assertEquals(List.of("amenity=bank", "amenity=fast_food"), categories.get(0).children().stream().map(PoiCategory::key).toList());
        assertEquals("fast food", categories.get(0).children().get(1).label());
        assertTrue(categories.get(0).children().get(0).children().isEmpty());
    }

    @Test
    public void searchesSelectedKeysAndValuesNearestFirstAtMaximumZoom() {
        MapFile mapFile = mock(MapFile.class);
        MapsforgeMapLookup lookup = spy(new MapsforgeMapLookup());
        doReturn(new Tag[]{new Tag("amenity", "bank"), new Tag("amenity", "toilets"), new Tag("shop", "bakery")}).when(lookup).readPoiTags(mapFile);
        doReturn((byte) 20).when(lookup).readMaximumZoomLevel(mapFile);
        NavigationPosition center = VISIBLE_BOUNDS.getCenter();
        when(mapFile.readPoiData(any(Tile.class), any(Tile.class))).thenReturn(readResult(
                poi(center.getLongitude(), center.getLatitude() + 0.02, new Tag("name", "Far Bank"), new Tag("amenity", "bank")),
                poi(center.getLongitude(), center.getLatitude() + 0.001, new Tag("name", "Near Bank"), new Tag("amenity", "bank")),
                poi(center.getLongitude(), center.getLatitude() + 0.01, new Tag("amenity", "toilets")),
                poi(center.getLongitude(), center.getLatitude(), new Tag("name", "Bakery"), new Tag("shop", "bakery")),
                poi(12.0, 51.0, new Tag("name", "Outside Bank"), new Tag("amenity", "bank"))
        ));

        CategoryPoiResult result = lookup.searchCategories(List.of(mapFile), VISIBLE_BOUNDS, Set.of("amenity=bank", "shop"), 10);

        assertFalse(result.truncated());
        assertEquals(List.of("Near Bank", "Far Bank", "Bakery"), result.pois().stream().map(poi -> poi.position().getDescription()).toList());
        assertEquals(List.of(0, 0, 1), result.pois().stream().map(CategoryPoi::group).toList());
        verify(mapFile).readPoiData(argThat(tile -> tile.zoomLevel == 20), any(Tile.class));
    }

    @Test
    public void limitsEachKeyAndReportsTruncation() {
        MapFile mapFile = mock(MapFile.class);
        MapsforgeMapLookup lookup = spy(new MapsforgeMapLookup());
        doReturn(new Tag[]{new Tag("amenity", "bank")}).when(lookup).readPoiTags(mapFile);
        doReturn((byte) 17).when(lookup).readMaximumZoomLevel(mapFile);
        NavigationPosition center = VISIBLE_BOUNDS.getCenter();
        List<PointOfInterest> pois = new ArrayList<>();
        for (int i = 0; i < 4; i++)
            pois.add(poi(center.getLongitude(), center.getLatitude() + i * 0.001, new Tag("name", "Bank " + i), new Tag("amenity", "bank")));
        when(mapFile.readPoiData(any(Tile.class), any(Tile.class))).thenReturn(readResult(pois.toArray(new PointOfInterest[0])));

        CategoryPoiResult result = lookup.searchCategories(List.of(mapFile), VISIBLE_BOUNDS, Set.of("amenity"), 2);

        assertTrue(result.truncated());
        assertEquals(List.of("Bank 0", "Bank 1"), result.pois().stream().map(poi -> poi.position().getDescription()).toList());
    }

    @Test
    public void searchesNothingWithoutSelectedKeys() {
        MapFile mapFile = mock(MapFile.class);
        MapsforgeMapLookup lookup = new MapsforgeMapLookup();

        assertTrue(lookup.searchCategories(List.of(mapFile), VISIBLE_BOUNDS, Set.of(), 10).pois().isEmpty());
        assertTrue(lookup.searchCategories(List.of(mapFile), null, Set.of("amenity"), 10).pois().isEmpty());
        verifyNoInteractions(mapFile);
    }

    private String categoryOf(NavigationPosition position) {
        return position instanceof CategorizedNavigationPosition categorized ? categorized.getCategory() : null;
    }

    private MapReadResult readResult(PointOfInterest... pois) {
        MapReadResult result = new MapReadResult();
        result.pois.addAll(asList(pois));
        return result;
    }

    private MapReadResult readResult(Way... ways) {
        MapReadResult result = new MapReadResult();
        result.ways.addAll(asList(ways));
        return result;
    }

    private PointOfInterest poi(double longitude, double latitude, Tag... tags) {
        return new PointOfInterest((byte) 0, asList(tags), new LatLong(latitude, longitude));
    }

    private Way way(LatLong[][] latLongs, LatLong labelPosition, Tag... tags) {
        return new Way((byte) 0, asList(tags), latLongs, labelPosition);
    }

    @Test
    public void searchesSeveralMapFilesWithoutTheirSharedFeatures() {
        PointOfInterest shared = poi(13.41, 52.51, new Tag("name", "Test Border"));
        MapFile west = mapFile(new org.mapsforge.core.model.BoundingBox(52.0, 13.0, 53.0, 13.42),
                shared, poi(13.39, 52.51, new Tag("name", "Test West")));
        MapFile east = mapFile(new org.mapsforge.core.model.BoundingBox(52.0, 13.38, 53.0, 14.0),
                shared, poi(13.45, 52.51, new Tag("name", "Test East")));
        MapFile elsewhere = mapFile(new org.mapsforge.core.model.BoundingBox(10.0, 10.0, 11.0, 11.0));
        MapsforgeMapLookup lookup = new MapsforgeMapLookup();
        List<MapFile> mapFiles = List.of(west, east, elsewhere);

        List<CategorizedNavigationPosition> results = lookup.search(mapFiles, normalize("test"), MAP_BOUNDS,
                new SimpleNavigationPosition(13.411, 52.51));

        assertEquals(List.of("Test Border", "Test West", "Test East"),
                results.stream().map(CategorizedNavigationPosition::getDescription).toList());
        verify(elsewhere, never()).readNamedItems(any(Tile.class), any(Tile.class));
        assertEquals("Test East", lookup.lookup(mapFiles, new SimpleNavigationPosition(13.4501, 52.51)));
    }

    @Test
    public void mergesTheCategoriesOfSeveralMapFiles() {
        PointOfInterest shared = poi(13.40, 52.52, new Tag("name", "Shared Bank"), new Tag("amenity", "bank"));
        MapFile west = mapFile(null);
        MapFile east = mapFile(null);
        when(west.readPoiData(any(Tile.class), any(Tile.class))).thenReturn(readResult(shared));
        when(east.readPoiData(any(Tile.class), any(Tile.class))).thenReturn(readResult(shared,
                poi(13.41, 52.52, new Tag("name", "Bakery"), new Tag("shop", "bakery"))));
        MapsforgeMapLookup lookup = spy(new MapsforgeMapLookup());
        doReturn(new Tag[]{new Tag("shop", "bakery")}).when(lookup).readPoiTags(east);
        doReturn(new Tag[]{new Tag("amenity", "bank"), new Tag("shop", "books")}).when(lookup).readPoiTags(west);
        doReturn((byte) 20).when(lookup).readMaximumZoomLevel(any());

        List<PoiCategory> categories = lookup.readCategories(List.of(west, east));
        assertEquals(List.of("amenity", "shop"), categories.stream().map(PoiCategory::key).toList());
        assertEquals(List.of("shop=bakery", "shop=books"), categories.get(1).children().stream().map(PoiCategory::key).toList());

        CategoryPoiResult result = lookup.searchCategories(List.of(west, east), VISIBLE_BOUNDS, Set.of("amenity", "shop"), 10);
        assertEquals(List.of("Shared Bank", "Bakery"), result.pois().stream().map(poi -> poi.position().getDescription()).toList());
        // the index refers to the merged categories, not to those of a single file
        assertEquals(List.of(0, 1), result.pois().stream().map(CategoryPoi::group).toList());
    }

    private MapFile mapFile(org.mapsforge.core.model.BoundingBox boundingBox, PointOfInterest... pois) {
        MapFile mapFile = mock(MapFile.class);
        when(mapFile.boundingBox()).thenReturn(boundingBox);
        when(mapFile.readNamedItems(any(Tile.class), any(Tile.class))).thenReturn(readResult(pois));
        return mapFile;
    }
}
