package slash.navigation.pois.mapsforge;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mapsforge.map.reader.MapFile;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.datasources.DataSource;
import slash.navigation.datasources.DataSourceManager;
import slash.navigation.datasources.helpers.DataSourceService;
import slash.navigation.geocoding.CategorizedNavigationPosition;
import slash.navigation.geocoding.GeocodingResult;
import slash.navigation.maps.item.ItemModel;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.MapType;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;

import java.io.File;
import java.io.IOException;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static slash.common.io.Directories.getApplicationDirectory;
import static slash.common.io.Files.recursiveDelete;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static java.util.Collections.emptyList;
import static slash.navigation.maps.mapsforge.MapType.Mapsforge;

public class MapsforgePoiGeocodingServiceTest {
	private static final BoundingBox MAP_BOUNDS = new BoundingBox(14.0, 53.0, 13.0, 52.0);
	private static final BoundingBox VISIBLE_BOUNDS = new BoundingBox(13.60, 52.60, 13.30, 52.30);
	private static final NavigationPosition CENTER = MAP_BOUNDS.getCenter();

	@TempDir
	public File temporaryFolder;
	private final List<File> directoriesToDelete = new ArrayList<>();

	@AfterEach
	public void deletePoiDirectories() throws Exception {
		for (File directory : directoriesToDelete)
			recursiveDelete(directory);
	}

	@Test
	public void returnsNullWhenNoDisplayedMapExistsAndEmptyListForBlankSearch() throws Exception {
		MapsforgePoiGeocodingService service = new MapsforgePoiGeocodingService(new MapsforgePoiLookup(mockDataSourceManager()), mockMapManager(null), () -> VISIBLE_BOUNDS);
		assertNull(service.getPositionsFor("Berlin"));
		assertNull(service.getAddressFor(CENTER));
		assertTrue(service.getPositionsFor("   ").isEmpty());
	}

	@Test
	public void searchesPoiDatabaseWithVisibleFallbackNamesCategoriesAndReverseLookup() throws Exception {
		String dataSourceDirectory = createDataSourceDirectory();
		File poiFile = createPoiFile(dataSourceDirectory);
		insertPoi(poiFile, 1, 52.8000, 13.8000, tags("name", "Outside View", "place", "village"));
		insertPoi(poiFile, 2, 52.5200, 13.4050, tags("name", "Prague", "name:cs", "Praha", "place", "city"));
		insertPoi(poiFile, 3, 52.5210, 13.4100, tags("name", "Tankstelle"), "fuel");
		insertPoi(poiFile, 4, 52.5220, 13.4110, tags("addr:street", "Main Street", "addr:housenumber", "1"));
		insertPoi(poiFile, 5, 52.5005, 13.4005, tags("name", "Near Place", "place", "hamlet"));
		MapsforgePoiGeocodingService service = serviceFor(dataSourceDirectory, VISIBLE_BOUNDS);

		List<GeocodingResult> outside = service.getPositionsFor("Outside");
		assertEquals(1, outside.size());
		assertEquals("Outside View", outside.get(0).getPosition().getDescription());
		assertEquals("village", categoryOf(outside.get(0).getPosition()));
		assertEquals("test", outside.get(0).getGeocodingServiceName());

		GeocodingResult nameVariant = service.getPositionsFor("Praha").get(0);
		assertEquals("Praha", nameVariant.getPosition().getDescription());
		assertEquals("city", categoryOf(nameVariant.getPosition()));

		GeocodingResult partialName = service.getPositionsFor("Prag").get(0);
		assertEquals("Prague", partialName.getPosition().getDescription());
		assertEquals("city", categoryOf(partialName.getPosition()));

		GeocodingResult category = service.getPositionsFor("fuel").get(0);
		assertEquals("Tankstelle", category.getPosition().getDescription());
		assertEquals("fuel", categoryOf(category.getPosition()));
		assertTrue(service.getPositionsFor("Main Street").isEmpty());
		assertEquals("Near Place (hamlet)", service.getAddressFor(new SimpleNavigationPosition(13.4000, 52.5000)));
	}

	@Test
	public void sortsByDistanceAndLimitsResults() throws Exception {
		String dataSourceDirectory = createDataSourceDirectory();
		File poiFile = createPoiFile(dataSourceDirectory);
		NavigationPosition center = MAP_BOUNDS.getCenter();
		for (int i = 0; i < 60; i++) {
			double offset = i * 0.001;
			insertPoi(poiFile, i + 1, center.getLatitude() + offset, center.getLongitude() + offset, tags("name", "Test " + i));
		}
		List<GeocodingResult> results = serviceFor(dataSourceDirectory, MAP_BOUNDS).getPositionsFor("test");
		assertEquals(50, results.size());
		assertEquals("Test 0", results.get(0).getPosition().getDescription());
		assertEquals("Test 49", results.get(49).getPosition().getDescription());
	}

	@Test
	public void searchesDownloadedPoiFileOfVisibleAreaWhenOnlineMapIsDisplayed() throws Exception {
		String dataSourceDirectory = createDataSourceDirectory();
		File poiFile = createPoiFile(dataSourceDirectory);
		insertPoi(poiFile, 1, 52.8000, 13.8000, tags("name", "Outside View", "place", "village"));
		insertPoi(poiFile, 2, 52.5200, 13.4050, tags("name", "Prague", "place", "city"));
		DataSourceManager dataSourceManager = mockDataSourceManager(dataSourceDirectory);
		MapsforgePoiGeocodingService service = new MapsforgePoiGeocodingService(new MapsforgePoiLookup(dataSourceManager), mockMapManager(onlineMap()), () -> VISIBLE_BOUNDS);

		List<GeocodingResult> inView = service.getPositionsFor("Prague");
		assertEquals(1, inView.size());
		assertEquals("Prague", inView.get(0).getPosition().getDescription());
		assertEquals("test", inView.get(0).getGeocodingServiceName());

		List<GeocodingResult> elsewhereInFile = service.getPositionsFor("Outside");
		assertEquals(1, elsewhereInFile.size());
		assertEquals("Outside View", elsewhereInFile.get(0).getPosition().getDescription());

		// positions added on an online map keep their address descriptions
		assertNull(service.getAddressFor(new SimpleNavigationPosition(13.4050, 52.5200)));
	}

	@Test
	public void neverDownloadsPoiFileWhenOnlineMapIsDisplayed() throws Exception {
		String dataSourceDirectory = createDataSourceDirectory();
		File poiFile = createPoiFile(dataSourceDirectory);
		insertPoi(poiFile, 1, 48.1374, 11.5755, tags("name", "Marienplatz", "place", "square"));
		DataSourceManager dataSourceManager = mockDataSourceManager(dataSourceDirectory);
		addRemotePoiFile(dataSourceManager, "berlin.poi", VISIBLE_BOUNDS);
		MapsforgePoiGeocodingService service = new MapsforgePoiGeocodingService(new MapsforgePoiLookup(dataSourceManager), mockMapManager(onlineMap()), () -> VISIBLE_BOUNDS);

		assertNull(service.getPositionsFor("Marienplatz"));
		verify(dataSourceManager, never()).queueForDownload(any(), any());
	}

	@Test
	public void searchesDownloadedPoiFilesOfAllMapsOfDisplayedMapSet() throws Exception {
		String dataSourceDirectory = createDataSourceDirectory();
		File west = createPoiFile(dataSourceDirectory, "west.poi");
		insertPoi(west, 1, 52.1000, 13.0500, tags("name", "Test Far West"));
		insertPoi(west, 2, 52.9000, 13.5500, tags("name", "Test Border"));
		File east = createPoiFile(dataSourceDirectory, "east.poi");
		insertPoi(east, 1, 52.9000, 13.5500, tags("name", "Test Border"));
		insertPoi(east, 2, 52.1000, 14.9000, tags("name", "Test Far East"));
		DataSourceManager dataSourceManager = mockDataSourceManager(dataSourceDirectory);
		addRemotePoiFile(dataSourceManager, "elsewhere.poi", new BoundingBox(21.0, 11.0, 20.0, 10.0));
		LocalMap mapSet = MapsforgeMapSet.of(List.of(
				fileMap("west.map", new BoundingBox(13.6, 53.0, 13.0, 52.0)),
				fileMap("east.map", new BoundingBox(15.0, 53.0, 13.5, 52.0)),
				fileMap("elsewhere.map", new BoundingBox(21.0, 11.0, 20.0, 10.0))));
		MapsforgePoiGeocodingService service = new MapsforgePoiGeocodingService(new MapsforgePoiLookup(dataSourceManager), mockMapManager(mapSet), () -> null);

		List<GeocodingResult> results = service.getPositionsFor("test");

		assertEquals(List.of("Test Border", "Test Far East", "Test Far West"),
				results.stream().map(result -> result.getPosition().getDescription()).sorted().toList());
		assertEquals("Test Far East", service.getAddressFor(new SimpleNavigationPosition(14.9001, 52.1000)));
		assertNull(service.getAddressFor(new SimpleNavigationPosition(20.5, 10.5)));
		verify(dataSourceManager, never()).queueForDownload(any(), any());
	}

	private MapsforgeFileMap fileMap(String description, BoundingBox boundingBox) {
		MapFile mapFile = mock(MapFile.class);
		when(mapFile.boundingBox()).thenReturn(new org.mapsforge.core.model.BoundingBox(
				boundingBox.southWest().getLatitude(), boundingBox.southWest().getLongitude(),
				boundingBox.northEast().getLatitude(), boundingBox.northEast().getLongitude()));
		MapsforgeFileMap map = mock(MapsforgeFileMap.class);
		when(map.description()).thenReturn(description);
		when(map.getUrl()).thenReturn("file:/" + description);
		when(map.getMapFile()).thenReturn(mapFile);
		when(map.getBoundingBox()).thenReturn(boundingBox);
		return map;
	}

	private MapsforgePoiGeocodingService serviceFor(String dataSourceDirectory, BoundingBox visibleBounds) throws Exception {
		File mapFile = newFile(temporaryFolder, "test.map");
		return new MapsforgePoiGeocodingService(new MapsforgePoiLookup(mockDataSourceManager(dataSourceDirectory)), mockMapManager(new TestLocalMap(MAP_BOUNDS, mapFile.toURI().toString())), () -> visibleBounds);
	}

	private String categoryOf(NavigationPosition position) {
		return position instanceof CategorizedNavigationPosition categorized ? categorized.getCategory() : null;
	}

	private DataSourceManager mockDataSourceManager() {
		return mockDataSourceManager(null);
	}

	private DataSourceManager mockDataSourceManager(String dataSourceDirectory) {
		DataSourceManager dataSourceManager = mock(DataSourceManager.class);
		DataSourceService dataSourceService = new DataSourceService();
		if (dataSourceDirectory != null) {
			DataSource dataSource = mock(DataSource.class);
			when(dataSource.getDirectory()).thenReturn(dataSourceDirectory);
			when(dataSource.getName()).thenReturn("test");
			when(dataSource.getFiles()).thenReturn(emptyList());
			dataSourceService.getDataSources().add(dataSource);
		}
		when(dataSourceManager.getDataSourceService()).thenReturn(dataSourceService);
		return dataSourceManager;
	}

	private void addRemotePoiFile(DataSourceManager dataSourceManager, String uri, BoundingBox boundingBox) {
		DataSource dataSource = dataSourceManager.getDataSourceService().getDataSources().get(0);
		slash.navigation.datasources.File remoteFile = mock(slash.navigation.datasources.File.class);
		when(remoteFile.getUri()).thenReturn(uri);
		when(remoteFile.getBoundingBox()).thenReturn(boundingBox);
		when(remoteFile.getDataSource()).thenReturn(dataSource);
		when(dataSource.getFiles()).thenReturn(List.of(remoteFile));
	}

	// an online map like TileDownloadMap has no bounding box
	private LocalMap onlineMap() {
		return new TestLocalMap(null, "OpenStreetMap");
	}

	@SuppressWarnings("unchecked")
	private MapsforgeMapManager mockMapManager(LocalMap localMap) {
		MapsforgeMapManager mapsforgeMapManager = mock(MapsforgeMapManager.class);
		ItemModel<LocalMap> displayedMapModel = mock(ItemModel.class);
		when(mapsforgeMapManager.getDisplayedMapModel()).thenReturn(displayedMapModel);
		when(displayedMapModel.getItem()).thenReturn(localMap);
		return mapsforgeMapManager;
	}

	private String createDataSourceDirectory() {
		String directory = "test-pois/" + UUID.randomUUID();
		directoriesToDelete.add(getApplicationDirectory(directory));
		return directory;
	}

	private File createPoiFile(String dataSourceDirectory) throws Exception {
		return createPoiFile(dataSourceDirectory, "test.poi");
	}

	private File createPoiFile(String dataSourceDirectory, String name) throws Exception {
		File file = new File(getApplicationDirectory(dataSourceDirectory), name);
		try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath()); Statement statement = connection.createStatement()) {
			statement.executeUpdate("CREATE TABLE poi_index (id INTEGER, lat REAL, lon REAL, PRIMARY KEY (id))");
			statement.executeUpdate("CREATE TABLE poi_data (id INTEGER, data TEXT, PRIMARY KEY (id))");
			statement.executeUpdate("CREATE TABLE poi_categories (id INTEGER, name TEXT, parent INTEGER, PRIMARY KEY (id))");
			statement.executeUpdate("CREATE TABLE poi_category_map (id INTEGER, category INTEGER, PRIMARY KEY (id, category))");
		}
		return file;
	}

	private void insertPoi(File file, long id, double latitude, double longitude, String data, String... categories) throws Exception {
		try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath())) {
			try (PreparedStatement statement = connection.prepareStatement("INSERT INTO poi_index VALUES (?, ?, ?)")) {
				statement.setLong(1, id); statement.setDouble(2, latitude); statement.setDouble(3, longitude); statement.executeUpdate();
			}
			try (PreparedStatement statement = connection.prepareStatement("INSERT INTO poi_data VALUES (?, ?)")) {
				statement.setLong(1, id); statement.setString(2, data); statement.executeUpdate();
			}
			for (int i = 0; i < categories.length; i++) {
				int categoryId = (int) (id * 100 + i);
				try (PreparedStatement statement = connection.prepareStatement("INSERT INTO poi_categories VALUES (?, ?, NULL)")) {
					statement.setInt(1, categoryId); statement.setString(2, categories[i]); statement.executeUpdate();
				}
				try (PreparedStatement statement = connection.prepareStatement("INSERT INTO poi_category_map VALUES (?, ?)")) {
					statement.setLong(1, id); statement.setInt(2, categoryId); statement.executeUpdate();
				}
			}
		}
	}

	private String tags(String... keyValues) {
		StringBuilder builder = new StringBuilder();
		for (int i = 0; i < keyValues.length; i += 2) {
			if (builder.length() > 0)
				builder.append('\r');
			builder.append(keyValues[i]).append('=').append(keyValues[i + 1]);
		}
		return builder.toString();
	}

	private record TestLocalMap(BoundingBox boundingBox, String url) implements LocalMap {
		public MapType getType() { return Mapsforge; }
		public String getProvider() { return "test"; }
		public Integer getZoomLevelMin() { return null; }
		public Integer getZoomLevelMax() { return null; }
		public BoundingBox getBoundingBox() { return boundingBox; }
		public String getCopyrightText() { return null; }
		public void close() { }
		public void delete() { }
		public String description() { return "test"; }
		public String getUrl() { return url; }
	}

    private static File newFile(File parent, String child) throws IOException {
        File result = new File(parent, child);
        result.createNewFile();
        return result;
    }
}

