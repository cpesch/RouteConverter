package slash.navigation.pois.mapsforge;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.MapDescriptor;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.datasources.DataSource;
import slash.navigation.datasources.DataSourceManager;
import slash.navigation.datasources.Downloadable;
import slash.navigation.datasources.binding.DatasourceType;
import slash.navigation.datasources.binding.FileType;
import slash.navigation.datasources.binding.ObjectFactory;
import slash.navigation.datasources.helpers.DataSourceService;
import slash.navigation.datasources.helpers.DataSourcesUtil;
import slash.navigation.datasources.impl.DataSourceImpl;
import slash.navigation.download.Checksum;
import slash.navigation.download.Download;
import slash.navigation.download.DownloadManager;
import slash.navigation.geocoding.CategorizedNavigationPosition;

import java.io.File;
import java.io.IOException;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static java.util.Collections.emptyList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static slash.common.io.Directories.getApplicationDirectory;
import static slash.common.io.Files.recursiveDelete;
import static slash.navigation.pois.mapsforge.MapsforgeGeocodingHelper.normalize;

public class MapsforgePoiLookupTest {
    private static final BoundingBox MAP_BOUNDS = new BoundingBox(14.0, 53.0, 13.0, 52.0);
    private static final BoundingBox VISIBLE_BOUNDS = new BoundingBox(13.60, 52.60, 13.30, 52.30);
    private static final NavigationPosition CENTER = MAP_BOUNDS.getCenter();

    @TempDir
    public File temporaryFolder;
    private final List<File> applicationDirectoriesToDelete = new ArrayList<>();

    @AfterEach
    public void deleteApplicationDirectories() throws Exception {
        for (File directory : applicationDirectoriesToDelete)
            recursiveDelete(directory);
    }

    @Test
    public void normalizesQueryText() {
        assertEquals("", normalize(null));
        assertEquals("", normalize("   "));
        assertEquals("new york", normalize(" New_York "));
    }

    @Test
    public void searchesNamesNameVariantsCategoriesAndIgnoresAddressOnlyTags() throws Exception {
        File poiFile = createPoiFile();
        insertPoi(poiFile, 1, 52.5200, 13.4050, tags("name", "Prague", "name:cs", "Praha", "place", "city"));
        insertPoi(poiFile, 2, 52.5210, 13.4100, tags("name", "Tankstelle"), "fuel");
        insertPoi(poiFile, 3, 52.5220, 13.4110, tags("addr:street", "Main Street", "addr:housenumber", "1"));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> nameVariant = lookup.search(poiFile, normalize("Praha"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, nameVariant.size());
        assertEquals("Praha", nameVariant.get(0).getDescription());
        assertEquals("city", categoryOf(nameVariant.get(0)));

        List<CategorizedNavigationPosition> partialName = lookup.search(poiFile, normalize("Prag"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, partialName.size());
        assertEquals("Prague", partialName.get(0).getDescription());
        assertEquals("city", categoryOf(partialName.get(0)));

        List<CategorizedNavigationPosition> category = lookup.search(poiFile, normalize("fuel"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, category.size());
        assertEquals("Tankstelle", category.get(0).getDescription());
        assertEquals("fuel", categoryOf(category.get(0)));

        assertTrue(lookup.search(poiFile, normalize("Main Street"), VISIBLE_BOUNDS, CENTER).isEmpty());
    }

    @Test
    public void reverseLookupReturnsNearestNamedPoiWithinRadius() throws Exception {
        File poiFile = createPoiFile();
        insertPoi(poiFile, 1, 52.5005, 13.4005, tags("name", "Near Place", "place", "hamlet"));
        insertPoi(poiFile, 2, 52.5060, 13.4060, tags("name", "Farther Place", "place", "hamlet"));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        String address = lookup.lookup(poiFile, new SimpleNavigationPosition(13.4000, 52.5000));

        assertEquals("Near Place (hamlet)", address);
    }

    @Test
    public void sortsByDistanceAndLimitsResults() throws Exception {
        File poiFile = createPoiFile();
        for (int i = 0; i < 60; i++) {
            double offset = i * 0.001;
            insertPoi(poiFile, i + 1, CENTER.getLatitude() + offset, CENTER.getLongitude() + offset, tags("name", "Test " + i));
        }
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> results = lookup.search(poiFile, normalize("test"), MAP_BOUNDS, CENTER);

        assertEquals(50, results.size());
        assertEquals("Test 0", results.get(0).getDescription());
        assertEquals("Test 49", results.get(49).getDescription());
    }

    @Test
    public void searchesNamesNameVariantsCategoriesAndIgnoresAddressOnlyTagsV4() throws Exception {
        File poiFile = createPoiFileV4();
        insertPoiV4(poiFile, 1, 52.5200, 13.4050, tags("name", "Prague", "name:cs", "Praha", "place", "city"));
        insertPoiV4(poiFile, 2, 52.5210, 13.4100, tags("name", "Tankstelle"), "fuel");
        insertPoiV4(poiFile, 3, 52.5220, 13.4110, tags("addr:street", "Main Street", "addr:housenumber", "1"));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> nameVariant = lookup.search(poiFile, normalize("Praha"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, nameVariant.size());
        assertEquals("Praha", nameVariant.get(0).getDescription());
        assertEquals("city", categoryOf(nameVariant.get(0)));

        List<CategorizedNavigationPosition> partialName = lookup.search(poiFile, normalize("Prag"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, partialName.size());
        assertEquals("Prague", partialName.get(0).getDescription());
        assertEquals("city", categoryOf(partialName.get(0)));

        List<CategorizedNavigationPosition> category = lookup.search(poiFile, normalize("fuel"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, category.size());
        assertEquals("Tankstelle", category.get(0).getDescription());
        assertEquals("fuel", categoryOf(category.get(0)));

        assertTrue(lookup.search(poiFile, normalize("Main Street"), VISIBLE_BOUNDS, CENTER).isEmpty());
    }

    @Test
    public void findsInfixMatchViaLikeFallbackOnV4() throws Exception {
        File poiFile = createPoiFileV4();
        insertPoiV4(poiFile, 1, 52.5210, 13.4100, tags("name", "Tankstelle"), "fuel");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> result = lookup.search(poiFile, normalize("stelle"), VISIBLE_BOUNDS, CENTER);

        assertEquals(1, result.size());
        assertEquals("Tankstelle", result.get(0).getDescription());
    }

    @Test
    public void mergesTextAndCategoryMatchesWithoutDuplicatesOnV4() throws Exception {
        File poiFile = createPoiFileV4();
        insertPoiV4(poiFile, 1, 52.5210, 13.4100, tags("name", "Fuel Depot"), "fuel");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> result = lookup.search(poiFile, normalize("fuel"), VISIBLE_BOUNDS, CENTER);

        assertEquals(1, result.size());
        assertEquals("Fuel Depot", result.get(0).getDescription());
    }

    @Test
    public void reverseLookupReturnsNearestNamedPoiWithinRadiusV4() throws Exception {
        File poiFile = createPoiFileV4();
        insertPoiV4(poiFile, 1, 52.5005, 13.4005, tags("name", "Near Place", "place", "hamlet"));
        insertPoiV4(poiFile, 2, 52.5060, 13.4060, tags("name", "Farther Place", "place", "hamlet"));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        String address = lookup.lookup(poiFile, new SimpleNavigationPosition(13.4000, 52.5000));

        assertEquals("Near Place (hamlet)", address);
    }

    @Test
    public void sortsByDistanceAndLimitsResultsV4() throws Exception {
        File poiFile = createPoiFileV4();
        for (int i = 0; i < 60; i++) {
            double offset = i * 0.001;
            insertPoiV4(poiFile, i + 1, CENTER.getLatitude() + offset, CENTER.getLongitude() + offset, tags("name", "Test " + i));
        }
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> results = lookup.search(poiFile, normalize("test"), MAP_BOUNDS, CENTER);

        assertEquals(50, results.size());
        assertEquals("Test 0", results.get(0).getDescription());
        assertEquals("Test 49", results.get(49).getDescription());
    }

    @Test
    public void readsBoundsFromMetadata() throws Exception {
        File poiFile = createPoiFileV4();
        insertMetadata(poiFile, "bounds", "52.3,13.3,52.6,13.6");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        BoundingBox bounds = lookup.readBounds(poiFile);

        assertEquals(52.6, bounds.northEast().getLatitude(), 1e-9);
        assertEquals(13.6, bounds.northEast().getLongitude(), 1e-9);
        assertEquals(52.3, bounds.southWest().getLatitude(), 1e-9);
        assertEquals(13.3, bounds.southWest().getLongitude(), 1e-9);
    }

    @Test
    public void readsBoundsFromRtreeWhenMetadataMissing() throws Exception {
        File poiFile = createPoiFileV4();
        insertPoiV4(poiFile, 1, 52.30, 13.30, tags("name", "Southwest"));
        insertPoiV4(poiFile, 2, 52.60, 13.60, tags("name", "Northeast"));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        BoundingBox bounds = lookup.readBounds(poiFile);

        assertEquals(52.60, bounds.northEast().getLatitude(), 1e-5);
        assertEquals(13.60, bounds.northEast().getLongitude(), 1e-5);
        assertEquals(52.30, bounds.southWest().getLatitude(), 1e-5);
        assertEquals(13.30, bounds.southWest().getLongitude(), 1e-5);
    }

    @Test
    public void treatsMissingVersionAsV3() throws Exception {
        File poiFile = createPoiFile();
        insertPoi(poiFile, 1, 52.5200, 13.4050, tags("name", "Prague"));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> result = lookup.search(poiFile, normalize("Prague"), VISIBLE_BOUNDS, CENTER);

        assertEquals(1, result.size());
        assertEquals("Prague", result.get(0).getDescription());
    }

    @Test
    public void sanitizesQueryWithFtsOperators() throws Exception {
        File poiFile = createPoiFileV4();
        insertPoiV4(poiFile, 1, 52.5200, 13.4050, tags("name", "a-b OR c"));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> result = lookup.search(poiFile, normalize("a-b OR c"), VISIBLE_BOUNDS, CENTER);

        assertNotNull(result);
    }

    @Test
    public void explainPlanForFtsSearchIsDrivenByFts5Index() throws Exception {
        File poiFile = createPoiFileV4();
        insertPoiV4(poiFile, 1, 52.5200, 13.4050, tags("name", "Prague"));

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + poiFile.getAbsolutePath());
             PreparedStatement statement = connection.prepareStatement("EXPLAIN QUERY PLAN " + MapsforgePoiLookup.Q1_FTS_SQL)) {
            statement.setString(1, "\"prague\"*");
            statement.setDouble(2, 90);
            statement.setDouble(3, 180);
            statement.setDouble(4, -90);
            statement.setDouble(5, -180);
            statement.setInt(6, MapsforgePoiLookup.MAX_DATABASE_ROWS);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertTrue(resultSet.getString("detail").contains("poi_data_fts"),
                        "plan should scan poi_data_fts first, was: " + resultSet.getString("detail"));
            }
        }
    }

    @Test
    public void searchesNamePrefixInfixAndCategoryOnTrigramIndexV4() throws Exception {
        File poiFile = createPoiFileV4WithTrigramIndex();
        insertPoiV4(poiFile, 1, 52.5200, 13.4050, tags("name", "Mundsburg", "railway", "station"));
        insertPoiV4(poiFile, 2, 52.5210, 13.4100, tags("name", "Tankstelle"), "fuel");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> name = lookup.search(poiFile, normalize("Mundsburg"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, name.size());
        assertEquals("Mundsburg", name.get(0).getDescription());

        List<CategorizedNavigationPosition> prefix = lookup.search(poiFile, normalize("Mundsb"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, prefix.size());
        assertEquals("Mundsburg", prefix.get(0).getDescription());

        List<CategorizedNavigationPosition> infix = lookup.search(poiFile, normalize("stelle"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, infix.size());
        assertEquals("Tankstelle", infix.get(0).getDescription());

        List<CategorizedNavigationPosition> category = lookup.search(poiFile, normalize("fuel"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, category.size());
        assertEquals("Tankstelle", category.get(0).getDescription());

        // shorter than a trigram: no index lookup, but still a match
        List<CategorizedNavigationPosition> shortQuery = lookup.search(poiFile, normalize("Mu"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, shortQuery.size());
        assertEquals("Mundsburg", shortQuery.get(0).getDescription());

        assertTrue(lookup.search(poiFile, normalize("Hauptbahnhof"), VISIBLE_BOUNDS, CENTER).isEmpty());
    }

    @Test
    public void explainPlanForTrigramSearchIsDrivenByFts5Index() throws Exception {
        File poiFile = createPoiFileV4WithTrigramIndex();
        insertPoiV4(poiFile, 1, 52.5200, 13.4050, tags("name", "Mundsburg"));

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + poiFile.getAbsolutePath());
             PreparedStatement statement = connection.prepareStatement("EXPLAIN QUERY PLAN " + MapsforgePoiLookup.Q1_TRIGRAM_SQL)) {
            statement.setString(1, "%mundsburg%");
            statement.setDouble(2, 90);
            statement.setDouble(3, 180);
            statement.setDouble(4, -90);
            statement.setDouble(5, -180);
            statement.setInt(6, MapsforgePoiLookup.MAX_DATABASE_ROWS);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertTrue(resultSet.getString("detail").contains("poi_data_fts"),
                        "plan should scan poi_data_fts first, was: " + resultSet.getString("detail"));
            }
        }
    }

    @Test
    public void foldsCaseOfNonAsciiLettersOnV3() throws Exception {
        File poiFile = createPoiFile();
        insertPoi(poiFile, 1, 52.5200, 13.4050, tags("name", "Ölmühle"));
        insertPoi(poiFile, 2, 52.5210, 13.4100, tags("name", "Kiosk"), "Öffentliche Toilette");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> name = lookup.search(poiFile, normalize("ÖLMÜHLE"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, name.size());
        assertEquals("Ölmühle", name.get(0).getDescription());

        List<CategorizedNavigationPosition> category = lookup.search(poiFile, normalize("öffentliche"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, category.size());
        assertEquals("Kiosk", category.get(0).getDescription());
    }

    @Test
    public void foldsCaseOfNonAsciiLettersOnTrigramIndexV4() throws Exception {
        File poiFile = createPoiFileV4WithTrigramIndex();
        insertPoiV4(poiFile, 1, 52.5200, 13.4050, tags("name", "Überseering"));
        insertPoiV4(poiFile, 2, 52.5210, 13.4100, tags("name", "Kiosk"), "Öffentliche Toilette");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> name = lookup.search(poiFile, normalize("überseering"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, name.size());
        assertEquals("Überseering", name.get(0).getDescription());

        List<CategorizedNavigationPosition> category = lookup.search(poiFile, normalize("ÖFFENTLICHE"), VISIBLE_BOUNDS, CENTER);
        assertEquals(1, category.size());
        assertEquals("Kiosk", category.get(0).getDescription());
    }

    @Test
    public void translatesLikePatternToRegexThatFoldsCaseOfAllLetters() {
        assertTrue(MapsforgePoiLookup.likeToRegex("%überseering%").matcher("name=Überseering\rplace=square").matches());
        assertTrue(MapsforgePoiLookup.likeToRegex("m_ller").matcher("MÜLLER").matches());
        assertFalse(MapsforgePoiLookup.likeToRegex("m_ller").matcher("Mueller").matches());
        assertFalse(MapsforgePoiLookup.likeToRegex("ller").matcher("Müller").matches());
        assertTrue(MapsforgePoiLookup.likeToRegex("%(a+b)%").matcher("x (A+B) y").matches());
        assertFalse(MapsforgePoiLookup.likeToRegex("%(a+b)%").matcher("aab").matches());
    }

    @Test
    public void fallsBackToLikeWhenFullTextIndexRejectsMatchV4() throws Exception {
        // splitting "mundsburg" at 'u' turns the query into a phrase, which detail='none' rejects
        File poiFile = createPoiFileV4(", tokenize=\"unicode61 separators 'u'\", detail='none'");
        insertPoiV4(poiFile, 1, 52.5200, 13.4050, tags("name", "Mundsburg"));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<CategorizedNavigationPosition> result = lookup.search(poiFile, normalize("Mundsburg"), VISIBLE_BOUNDS, CENTER);

        assertEquals(1, result.size());
        assertEquals("Mundsburg", result.get(0).getDescription());
    }

    @Test
    public void remoteV4BeatsLocalV3WithIdenticalBoundingBox() {
        MapsforgePoiLookup.PoiDescriptor localV3 = new MapsforgePoiLookup.PoiDescriptor(
                new File("germany.poi"), null, MAP_BOUNDS, 3, "mapsforge-pois");
        MapsforgePoiLookup.PoiDescriptor remoteV4 = new MapsforgePoiLookup.PoiDescriptor(
                null, null, MAP_BOUNDS, 4, "mapsforge-pois-4");

        List<MapsforgePoiLookup.PoiDescriptor> descriptors = sorted(localV3, remoteV4);

        assertEquals(remoteV4, descriptors.get(0));
        assertEquals(localV3, descriptors.get(1));
    }

    @Test
    public void tighterBoundingBoxBeatsHigherSpecVersion() {
        MapsforgePoiLookup.PoiDescriptor smallV3 = new MapsforgePoiLookup.PoiDescriptor(
                new File("region.poi"), null, VISIBLE_BOUNDS, 3, "mapsforge-pois");
        MapsforgePoiLookup.PoiDescriptor largeV4 = new MapsforgePoiLookup.PoiDescriptor(
                null, null, MAP_BOUNDS, 4, "mapsforge-pois-4");

        List<MapsforgePoiLookup.PoiDescriptor> descriptors = sorted(largeV4, smallV3);

        assertEquals(smallV3, descriptors.get(0));
        assertEquals(largeV4, descriptors.get(1));
    }

    @Test
    public void localBeatsRemoteWhenBoundingBoxAndSpecVersionAreEqual() {
        MapsforgePoiLookup.PoiDescriptor local = new MapsforgePoiLookup.PoiDescriptor(
                new File("germany.poi"), null, MAP_BOUNDS, 4, "mapsforge-pois-4");
        MapsforgePoiLookup.PoiDescriptor remote = new MapsforgePoiLookup.PoiDescriptor(
                null, null, MAP_BOUNDS, 4, "mapsforge-pois-4");

        List<MapsforgePoiLookup.PoiDescriptor> descriptors = sorted(remote, local);

        assertEquals(local, descriptors.get(0));
        assertEquals(remote, descriptors.get(1));
    }

    @Test
    public void nullBoundingBoxSortsLastRegardlessOfSpecVersion() {
        MapsforgePoiLookup.PoiDescriptor withoutBounds = new MapsforgePoiLookup.PoiDescriptor(
                new File("world.poi"), null, null, 4, "mapsforge-pois-4");
        MapsforgePoiLookup.PoiDescriptor withBounds = new MapsforgePoiLookup.PoiDescriptor(
                new File("region.poi"), null, MAP_BOUNDS, 3, "mapsforge-pois");

        List<MapsforgePoiLookup.PoiDescriptor> descriptors = sorted(withoutBounds, withBounds);

        assertEquals(withBounds, descriptors.get(0));
        assertEquals(withoutBounds, descriptors.get(1));
    }

    @Test
    public void unmappedDataSourceIdDefaultsToVersion3ForRemoteInferenceAndLocalReadFailure() {
        MapsforgePoiLookup.PoiDescriptor localReadFailure = new MapsforgePoiLookup.PoiDescriptor(
                new File("unreadable.poi"), null, MAP_BOUNDS, 3, "some-local-datasource");
        MapsforgePoiLookup.PoiDescriptor remoteInference = new MapsforgePoiLookup.PoiDescriptor(
                null, null, MAP_BOUNDS, 3, "some-unmapped-datasource");

        List<MapsforgePoiLookup.PoiDescriptor> descriptors = sorted(remoteInference, localReadFailure);

        assertEquals(localReadFailure, descriptors.get(0));
        assertEquals(remoteInference, descriptors.get(1));
    }

    @Test
    public void remoteDataSourceKnownToServeV4IsPreferredOverLocalV3ViaRealDataSourceId() throws Exception {
        String remoteDirectory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(remoteDirectory));
        DataSource remoteDataSource = mock(DataSource.class);
        when(remoteDataSource.getId()).thenReturn("mapsforge-pois-4");
        when(remoteDataSource.getName()).thenReturn("mapsforge-pois-4");
        when(remoteDataSource.getDirectory()).thenReturn(remoteDirectory);
        slash.navigation.datasources.File remoteFile = mock(slash.navigation.datasources.File.class);
        when(remoteFile.getUri()).thenReturn("region.poi");
        when(remoteFile.getBoundingBox()).thenReturn(MAP_BOUNDS);
        when(remoteFile.getDataSource()).thenReturn(remoteDataSource);
        when(remoteDataSource.getFiles()).thenReturn(List.of(remoteFile));

        String localDirectory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(localDirectory));
        DataSource localDataSource = mock(DataSource.class);
        when(localDataSource.getId()).thenReturn("some-local-datasource");
        when(localDataSource.getName()).thenReturn("some-local-datasource");
        when(localDataSource.getDirectory()).thenReturn(localDirectory);
        when(localDataSource.getFiles()).thenReturn(emptyList());
        File localPoiFile = new File(getApplicationDirectory(localDirectory), "germany.poi");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + localPoiFile.getAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE metadata (name TEXT, value TEXT)");
        }
        insertMetadata(localPoiFile, "bounds", "52,13,53,14");

        DataSourceService dataSourceService = new DataSourceService();
        dataSourceService.getDataSources().add(remoteDataSource);
        dataSourceService.getDataSources().add(localDataSource);
        DataSourceManager dataSourceManager = mock(DataSourceManager.class);
        when(dataSourceManager.getDataSourceService()).thenReturn(dataSourceService);
        when(dataSourceManager.queueForDownload(any(), any())).thenReturn(mock(Download.class));
        when(dataSourceManager.getDownloadManager()).thenReturn(mock(DownloadManager.class));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManager);

        lookup.findPoiFile(MAP_BOUNDS);

        verify(dataSourceManager).queueForDownload(remoteDataSource, remoteFile);
    }

    private List<MapsforgePoiLookup.PoiDescriptor> sorted(MapsforgePoiLookup.PoiDescriptor... descriptors) {
        List<MapsforgePoiLookup.PoiDescriptor> result = new ArrayList<>(List.of(descriptors));
        result.sort(MapsforgePoiLookup.descriptorPreference());
        return result;
    }

    @Test
    public void buildsFtsMatchExpression() {
        assertEquals("\"prag\"*", MapsforgePoiLookup.toFtsMatchExpression("prag"));
        assertEquals("\"new\"* \"york\"*", MapsforgePoiLookup.toFtsMatchExpression("new york"));
        assertEquals("\"st\"* \"peter\"* \"ording\"*", MapsforgePoiLookup.toFtsMatchExpression("st. peter-ording"));
        assertEquals("\"a\"* \"b\"* \"or\"* \"c\"*", MapsforgePoiLookup.toFtsMatchExpression("a-b or c"));
        assertNull(MapsforgePoiLookup.toFtsMatchExpression("---"));
        assertNull(MapsforgePoiLookup.toFtsMatchExpression(""));
        assertNull(MapsforgePoiLookup.toFtsMatchExpression(null));
    }

    @Test
    public void calculatesRemainingDownloadSizeForMissingRemoteFile() throws Exception {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        DataSource dataSource = poiDataSource(directory, poiFileType("missing.poi", MAP_BOUNDS, 12345L));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(dataSource));

        long size = lookup.calculateRemainingDownloadSize(List.of(mapDescriptor(MAP_BOUNDS)));

        assertEquals(12345L, size);
    }

    @Test
    public void calculatesZeroWhenRemoteFileAlreadyExistsLocally() throws Exception {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        DataSource dataSource = poiDataSource(directory, poiFileType("present.poi", MAP_BOUNDS, 12345L));
        markAsExistingLocally(directory, "present.poi");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(dataSource));

        long size = lookup.calculateRemainingDownloadSize(List.of(mapDescriptor(MAP_BOUNDS)));

        assertEquals(0L, size);
    }

    @Test
    public void calculatesZeroWhenBoundingBoxIntersectsNoRemoteFile() throws Exception {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        BoundingBox farAway = new BoundingBox(-60.0, -10.0, -61.0, -11.0);
        DataSource dataSource = poiDataSource(directory, poiFileType("far.poi", farAway, 999L));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(dataSource));

        long size = lookup.calculateRemainingDownloadSize(List.of(mapDescriptor(MAP_BOUNDS)));

        assertEquals(0L, size);
    }

    @Test
    public void fileWithoutBoundingBoxNeverMatchesAnyQueryBounds() throws Exception {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        DataSource dataSource = poiDataSource(directory, poiFileType("unbounded.poi", null, 999L));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(dataSource));

        long sizeForGermany = lookup.calculateRemainingDownloadSize(List.of(mapDescriptor(MAP_BOUNDS)));
        long sizeForAntarctica = lookup.calculateRemainingDownloadSize(List.of(mapDescriptor(new BoundingBox(-60.0, -10.0, -61.0, -11.0))));

        assertEquals(0L, sizeForGermany);
        assertEquals(0L, sizeForAntarctica);
    }

    private static final BoundingBox FAROE_MAP = new BoundingBox(-6.0, 62.5, -8.0, 61.25);
    private static final BoundingBox FAROE_POIS = new BoundingBox(-5.415148, 63.00523, -8.790197, 60.76632);
    private static final BoundingBox NORWAY_POIS = new BoundingBox(34.0, 81.0, -12.0, 57.5);

    private String poiDirectory() {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        return directory;
    }

    private DataSource mapsforgePois(String id, String directory, long faroeSize) {
        return poiDataSource(id, directory,
                poiFileType("europe/norway.poi", NORWAY_POIS, 100000L),
                poiFileType("europe/faroe-islands.poi", FAROE_POIS, faroeSize));
    }

    private DataSource openandromapsPois(String directory) {
        return poiDataSource("openandromaps-pois", directory,
                DataSourcesUtil.createFileType("locus_only/europe/FaroeIslands.LocusPoi.zip", List.of(), null),
                DataSourcesUtil.createFileType("mapsforge/europe/FaroeIslands.Poi.zip", List.of(), null),
                DataSourcesUtil.createFileType("mapsforge_old/europe/FaroeIslands.PoiOld.zip", List.of(), null));
    }

    private List<String> downloadedUris(List<MapDescriptor> maps, DataSource... dataSources) {
        DataSourceManager dataSourceManager = dataSourceManagerWith(dataSources);
        new MapsforgePoiLookup(dataSourceManager).downloadPoiData(maps);
        ArgumentCaptor<Downloadable> captor = ArgumentCaptor.forClass(Downloadable.class);
        verify(dataSourceManager, atLeast(0)).queueForDownload(any(), captor.capture());
        return captor.getAllValues().stream().map(d -> d.getDataSource().getId() + ":" + d.getUri()).toList();
    }

    @Test
    public void downloadsOnlyTheLatestPoiFileOfTheMapAndNoNeighbours() {
        assertEquals(List.of("mapsforge-pois-4:europe/faroe-islands.poi"),
                downloadedUris(List.of(mapDescriptor("europe/faroe-islands.map", FAROE_MAP)),
                        mapsforgePois("mapsforge-pois", poiDirectory(), 2L),
                        mapsforgePois("mapsforge-pois-4", poiDirectory(), 4L), openandromapsPois(poiDirectory())));
    }

    @Test
    public void downloadsThePoiFileOfTheProviderOfTheMap() {
        assertEquals(List.of("openandromaps-pois:mapsforge/europe/FaroeIslands.Poi.zip"),
                downloadedUris(List.of(mapDescriptor("europe/FaroeIslands.zip", FAROE_MAP)),
                        mapsforgePois("mapsforge-pois-4", poiDirectory(), 4L), openandromapsPois(poiDirectory())));
    }

    @Test
    public void offersPoiFilesOfUnknownSize() {
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(openandromapsPois(poiDirectory())));
        List<MapDescriptor> maps = List.of(mapDescriptor("europe/FaroeIslands.zip", FAROE_MAP));

        assertEquals(0L, lookup.calculateRemainingDownloadSize(maps));
        assertTrue(lookup.hasRemainingDownload(maps));
    }

    @Test
    public void downloadsNothingWhenAnyPoiFileOfTheMapIsPresent() throws Exception {
        String directory = poiDirectory();
        File extracted = new File(getApplicationDirectory(directory), "mapsforge/europe/FaroeIslands_oam.osm.poi");
        assertTrue(extracted.getParentFile().mkdirs());
        assertTrue(extracted.createNewFile());

        assertEquals(List.of(),
                downloadedUris(List.of(mapDescriptor("europe/FaroeIslands.zip", FAROE_MAP)),
                        mapsforgePois("mapsforge-pois-4", poiDirectory(), 4L), openandromapsPois(directory)));
    }

    @Test
    public void sumsMissingFilesOfSeveralMaps() throws Exception {
        String directory = poiDirectory();
        BoundingBox east = new BoundingBox(24.0, 53.0, 23.0, 52.0);
        BoundingBox west = new BoundingBox(4.0, 53.0, 3.0, 52.0);
        DataSource dataSource = poiDataSource(directory, poiFileType("missing.poi", MAP_BOUNDS, 500L),
                poiFileType("east.poi", east, 600L), poiFileType("present.poi", west, 700L));
        markAsExistingLocally(directory, "present.poi");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(dataSource));

        assertEquals(1100L, lookup.calculateRemainingDownloadSize(List.of(mapDescriptor(MAP_BOUNDS), mapDescriptor(east), mapDescriptor(west))));
    }

    @Test
    public void findsLocalPoiCoverageForExistingFile() throws Exception {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        DataSource dataSource = poiDataSource(directory, poiFileType("present.poi", MAP_BOUNDS, 12345L));
        markAsExistingLocally(directory, "present.poi");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(dataSource));

        List<BoundingBox> coverage = lookup.findLocalPoiCoverage(MAP_BOUNDS);

        assertEquals(List.of(MAP_BOUNDS), coverage);
    }

    @Test
    public void findsLocalPoiCoverageOfExtractedOpenandromapsFile() throws Exception {
        String directory = poiDirectory();
        File europe = new File(getApplicationDirectory(directory), "mapsforge/europe");
        assertTrue(europe.mkdirs());
        createLocalPoiFile(directory, "mapsforge/europe/FaroeIslands_oam.osm.poi", "61.25,-8.0,62.5,-6.0");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(openandromapsPois(directory)));

        assertEquals(List.of(FAROE_MAP), lookup.findLocalPoiCoverage(FAROE_MAP));
        assertTrue(lookup.findLocalPoiCoverage(MAP_BOUNDS).isEmpty());
    }

    @Test
    public void findsNoLocalPoiCoverageForMissingFile() throws Exception {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        DataSource dataSource = poiDataSource(directory, poiFileType("missing.poi", MAP_BOUNDS, 12345L));
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(dataSource));

        assertTrue(lookup.findLocalPoiCoverage(MAP_BOUNDS).isEmpty());
    }

    @Test
    public void findsNoLocalPoiCoverageWhenViewportDoesNotIntersect() throws Exception {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        DataSource dataSource = poiDataSource(directory, poiFileType("present.poi", MAP_BOUNDS, 12345L));
        markAsExistingLocally(directory, "present.poi");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(dataSource));

        BoundingBox farAway = new BoundingBox(-60.0, -10.0, -61.0, -11.0);
        assertTrue(lookup.findLocalPoiCoverage(farAway).isEmpty());
    }

    @Test
    public void findsLocalPoiCoverageOnlyForFilesThatActuallyExist() throws Exception {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        BoundingBox presentBounds = new BoundingBox(14.0, 53.0, 13.0, 52.0);
        BoundingBox missingBounds = new BoundingBox(15.0, 53.0, 14.0, 52.0);
        DataSource dataSource = poiDataSource(directory,
                poiFileType("present.poi", presentBounds, 500L),
                poiFileType("missing.poi", missingBounds, 700L));
        markAsExistingLocally(directory, "present.poi");
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManagerWith(dataSource));

        BoundingBox viewport = new BoundingBox(15.0, 53.0, 13.0, 52.0);
        List<BoundingBox> coverage = lookup.findLocalPoiCoverage(viewport);

        assertEquals(List.of(presentBounds), coverage);
    }

    @Test
    public void readsCategoryTreeBelowRootSortedByLabel() throws Exception {
        File poiFile = createPoiFileV4();
        insertCategoryTree(poiFile);
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        List<PoiCategory> categories = lookup.readCategories(poiFile);

        assertEquals(List.of("Amenities", "Shop"), categories.stream().map(PoiCategory::label).toList());
        PoiCategory financial = categories.get(0).children().get(0);
        assertEquals("Financial institutes", financial.key());
        assertEquals(List.of("ATMs", "Banks"), financial.children().stream().map(PoiCategory::label).toList());
        PoiCategory toilets = categories.get(0).children().get(1);
        assertEquals("Toilets ", toilets.key());
        assertEquals("Toilets", toilets.label());
        assertTrue(toilets.children().isEmpty());
    }

    @Test
    public void readsCategoriesWithoutRootAsTopLevel() throws Exception {
        File poiFile = createPoiFile();
        insertCategory(poiFile, 1, "Fuel", null);
        insertCategory(poiFile, 2, "Banks", null);
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        assertEquals(List.of("Banks", "Fuel"), lookup.readCategories(poiFile).stream().map(PoiCategory::key).toList());
    }

    @Test
    public void searchesSelectedCategoryWithSubcategoriesNearestFirstV4() throws Exception {
        File poiFile = createPoiFileV4();
        insertCategoryTree(poiFile);
        NavigationPosition center = VISIBLE_BOUNDS.getCenter();
        insertPoiInCategories(poiFile, true, 1, center.getLatitude() + 0.02, center.getLongitude(), tags("name", "Far Bank", "amenity", "bank"), BANKS);
        insertPoiInCategories(poiFile, true, 2, center.getLatitude() + 0.001, center.getLongitude(), tags("name", "Near Bank", "amenity", "bank"), BANKS);
        insertPoiInCategories(poiFile, true, 3, center.getLatitude() + 0.01, center.getLongitude(), tags("amenity", "atm"), ATMS);
        insertPoiInCategories(poiFile, true, 4, center.getLatitude(), center.getLongitude() + 0.001, tags("name", "Bakery", "shop", "bakery"), BAKERIES);
        insertPoiInCategories(poiFile, true, 5, 51.0, 12.0, tags("name", "Outside Bank", "amenity", "bank"), BANKS);
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        CategoryPoiResult result = lookup.searchCategories(poiFile, VISIBLE_BOUNDS, Set.of("Financial institutes"), 10);

        assertFalse(result.truncated());
        assertEquals(List.of("Near Bank", "atm", "Far Bank"), descriptions(result));
        assertEquals("bank", categoryOf(result.pois().get(0).position()));
        assertTrue(result.pois().stream().allMatch(poi -> poi.group() == 0));
    }

    @Test
    public void limitsEachGroupAndReportsTruncationV3() throws Exception {
        File poiFile = createPoiFile();
        insertCategoryTree(poiFile);
        NavigationPosition center = VISIBLE_BOUNDS.getCenter();
        for (int i = 0; i < 5; i++)
            insertPoiInCategories(poiFile, false, i + 1, center.getLatitude() + i * 0.001, center.getLongitude(), tags("name", "Bank " + i), BANKS);
        insertPoiInCategories(poiFile, false, 10, center.getLatitude(), center.getLongitude(), tags("name", "Bakery"), BAKERIES);
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        CategoryPoiResult result = lookup.searchCategories(poiFile, VISIBLE_BOUNDS, Set.of("Banks", "Shop"), 3);

        assertTrue(result.truncated());
        assertEquals(List.of("Bank 0", "Bank 1", "Bank 2", "Bakery"), descriptions(result));
        assertEquals(List.of(0, 0, 0, 1), result.pois().stream().map(CategoryPoi::group).toList());
    }

    @Test
    public void showsPoiOfTwoSelectedGroupsOnce() throws Exception {
        File poiFile = createPoiFileV4();
        insertCategoryTree(poiFile);
        NavigationPosition center = VISIBLE_BOUNDS.getCenter();
        insertPoiInCategories(poiFile, true, 1, center.getLatitude(), center.getLongitude(), tags("name", "Bank Shop"), BANKS, BAKERIES);
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        CategoryPoiResult result = lookup.searchCategories(poiFile, VISIBLE_BOUNDS, Set.of("Amenities", "Shop"), 10);

        assertEquals(List.of("Bank Shop"), descriptions(result));
        assertEquals(0, result.pois().get(0).group());
    }

    @Test
    public void searchesNothingWithoutSelectedCategory() throws Exception {
        File poiFile = createPoiFileV4();
        insertCategoryTree(poiFile);
        insertPoiInCategories(poiFile, true, 1, 52.5, 13.4, tags("name", "Bank"), BANKS);
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(mockDataSourceManager());

        assertTrue(lookup.searchCategories(poiFile, VISIBLE_BOUNDS, Set.of(), 10).pois().isEmpty());
        assertTrue(lookup.searchCategories(poiFile, VISIBLE_BOUNDS, Set.of("Unknown"), 10).pois().isEmpty());
        assertTrue(lookup.searchCategories(poiFile, null, Set.of("Banks"), 10).pois().isEmpty());
    }

    @Test
    public void prefersLocalPoiFileCoveringViewportCenterAndNeverDownloads() throws Exception {
        String directory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(directory));
        DataSource localDataSource = mock(DataSource.class);
        when(localDataSource.getId()).thenReturn("local");
        when(localDataSource.getName()).thenReturn("local");
        when(localDataSource.getDirectory()).thenReturn(directory);
        when(localDataSource.getFiles()).thenReturn(emptyList());
        // the small file only touches the edge of the viewport, the large one covers its center
        createLocalPoiFile(directory, "edge.poi", "52.55,13.55,52.65,13.65");
        File center = createLocalPoiFile(directory, "center.poi", "52.0,13.0,53.0,14.0");

        String remoteDirectory = "test-pois/" + UUID.randomUUID();
        applicationDirectoriesToDelete.add(getApplicationDirectory(remoteDirectory));
        DataSource remoteDataSource = mock(DataSource.class);
        when(remoteDataSource.getId()).thenReturn("remote");
        when(remoteDataSource.getDirectory()).thenReturn(remoteDirectory);
        slash.navigation.datasources.File remoteFile = mock(slash.navigation.datasources.File.class);
        when(remoteFile.getUri()).thenReturn("tiny.poi");
        when(remoteFile.getBoundingBox()).thenReturn(new BoundingBox(13.46, 52.46, 13.44, 52.44));
        when(remoteFile.getDataSource()).thenReturn(remoteDataSource);
        when(remoteDataSource.getFiles()).thenReturn(List.of(remoteFile));

        DataSourceService dataSourceService = new DataSourceService();
        dataSourceService.getDataSources().add(localDataSource);
        dataSourceService.getDataSources().add(remoteDataSource);
        DataSourceManager dataSourceManager = mock(DataSourceManager.class);
        when(dataSourceManager.getDataSourceService()).thenReturn(dataSourceService);
        MapsforgePoiLookup lookup = new MapsforgePoiLookup(dataSourceManager);

        MapsforgePoiLookup.PoiFile poiFile = lookup.findPoiFile(VISIBLE_BOUNDS, false);

        assertEquals(center, poiFile.file());
        verify(dataSourceManager, never()).queueForDownload(any(), any());
    }

    private static final long BANKS = 6, ATMS = 7, BAKERIES = 5;

    // root > Amenities > Financial institutes > Banks, ATMs; Amenities > "Toilets "; root > Shop > Bakeries
    private void insertCategoryTree(File poiFile) throws Exception {
        insertCategory(poiFile, 1, "root", null);
        insertCategory(poiFile, 2, "Shop", 1L);
        insertCategory(poiFile, 3, "Amenities", 1L);
        insertCategory(poiFile, 4, "Financial institutes", 3L);
        insertCategory(poiFile, BAKERIES, "Bakeries", 2L);
        insertCategory(poiFile, BANKS, "Banks", 4L);
        insertCategory(poiFile, ATMS, "ATMs", 4L);
        insertCategory(poiFile, 8, "Toilets ", 3L);
    }

    private void insertCategory(File file, long id, String name, Long parent) throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
             PreparedStatement statement = connection.prepareStatement("INSERT INTO poi_categories VALUES (?, ?, ?)")) {
            statement.setLong(1, id);
            statement.setString(2, name);
            if (parent != null)
                statement.setLong(3, parent);
            else
                statement.setNull(3, Types.INTEGER);
            statement.executeUpdate();
        }
    }

    private void insertPoiInCategories(File file, boolean v4, long id, double latitude, double longitude, String data,
                                       long... categoryIds) throws Exception {
        if (v4)
            insertPoiV4(file, id, latitude, longitude, data);
        else
            insertPoi(file, id, latitude, longitude, data);
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
             PreparedStatement statement = connection.prepareStatement("INSERT INTO poi_category_map VALUES (?, ?)")) {
            for (long categoryId : categoryIds) {
                statement.setLong(1, id);
                statement.setLong(2, categoryId);
                statement.executeUpdate();
            }
        }
    }

    private File createLocalPoiFile(String directory, String name, String bounds) throws Exception {
        File file = new File(getApplicationDirectory(directory), name);
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE metadata (name TEXT, value TEXT)");
        }
        insertMetadata(file, "bounds", bounds);
        return file;
    }

    private List<String> descriptions(CategoryPoiResult result) {
        return result.pois().stream().map(poi -> poi.position().getDescription()).toList();
    }

    private DataSource poiDataSource(String directory, FileType... fileTypes) {
        return poiDataSource("mapsforge-pois", directory, fileTypes);
    }

    private DataSource poiDataSource(String id, String directory, FileType... fileTypes) {
        ObjectFactory factory = new ObjectFactory();
        DatasourceType datasourceType = factory.createDatasourceType();
        datasourceType.setId(id);
        datasourceType.setDirectory(directory);
        for (FileType fileType : fileTypes)
            datasourceType.getFile().add(fileType);
        return new DataSourceImpl(datasourceType);
    }

    private FileType poiFileType(String uri, BoundingBox boundingBox, long contentLength) {
        return DataSourcesUtil.createFileType(uri, List.of(new Checksum(null, contentLength, null)), boundingBox);
    }

    private void markAsExistingLocally(String directory, String uri) throws Exception {
        File file = new File(getApplicationDirectory(directory), uri);
        assertTrue(file.createNewFile());
    }

    private MapDescriptor mapDescriptor(BoundingBox boundingBox) {
        return mapDescriptor("test-map", boundingBox);
    }

    private MapDescriptor mapDescriptor(String identifier, BoundingBox boundingBox) {
        return new MapDescriptor() {
            public String getIdentifier() {
                return identifier;
            }

            public BoundingBox getBoundingBox() {
                return boundingBox;
            }
        };
    }

    private DataSourceManager dataSourceManagerWith(DataSource... dataSources) {
        DataSourceService dataSourceService = new DataSourceService();
        dataSourceService.getDataSources().addAll(List.of(dataSources));
        DataSourceManager dataSourceManager = mock(DataSourceManager.class);
        when(dataSourceManager.getDataSourceService()).thenReturn(dataSourceService);
        return dataSourceManager;
    }

    private DataSourceManager mockDataSourceManager() {
        DataSourceManager dataSourceManager = mock(DataSourceManager.class);
        when(dataSourceManager.getDataSourceService()).thenReturn(new DataSourceService());
        return dataSourceManager;
    }

    private String categoryOf(NavigationPosition position) {
        return position instanceof CategorizedNavigationPosition categorized ? categorized.getCategory() : null;
    }

    private File createPoiFile() throws Exception {
        File file = newFile(temporaryFolder, "test.poi");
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

    private File createPoiFileV4() throws Exception {
        return createPoiFileV4("");
    }

    // the schema the mapsforge POI writer creates
    private File createPoiFileV4WithTrigramIndex() throws Exception {
        return createPoiFileV4(", tokenize='trigram', detail='none'");
    }

    private File createPoiFileV4(String fullTextOptions) throws Exception {
        File file = newFile(temporaryFolder, "test-v4.poi");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath()); Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE VIRTUAL TABLE poi_index USING rtree(id, minLat, maxLat, minLon, maxLon)");
            statement.executeUpdate("CREATE TABLE poi_data (id INTEGER, data TEXT, PRIMARY KEY (id))");
            statement.executeUpdate("CREATE VIRTUAL TABLE poi_data_fts USING fts5(data, content='poi_data', content_rowid='id'" + fullTextOptions + ")");
            statement.executeUpdate("CREATE TABLE poi_categories (id INTEGER, name TEXT, parent INTEGER, PRIMARY KEY (id))");
            statement.executeUpdate("CREATE TABLE poi_category_map (id INTEGER, category INTEGER, PRIMARY KEY (id, category))");
            statement.executeUpdate("CREATE TABLE metadata (name TEXT, value TEXT)");
            statement.executeUpdate("INSERT INTO metadata VALUES ('version', '4')");
        }
        return file;
    }

    private void insertPoiV4(File file, long id, double latitude, double longitude, String data, String... categories) throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath())) {
            try (PreparedStatement statement = connection.prepareStatement("INSERT INTO poi_index VALUES (?, ?, ?, ?, ?)")) {
                statement.setLong(1, id);
                statement.setDouble(2, latitude);
                statement.setDouble(3, latitude);
                statement.setDouble(4, longitude);
                statement.setDouble(5, longitude);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement("INSERT INTO poi_data VALUES (?, ?)")) {
                statement.setLong(1, id); statement.setString(2, data); statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement("INSERT INTO poi_data_fts(rowid, data) VALUES (?, ?)")) {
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

    private void insertMetadata(File file, String name, String value) throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
             PreparedStatement statement = connection.prepareStatement("INSERT INTO metadata VALUES (?, ?)")) {
            statement.setString(1, name); statement.setString(2, value); statement.executeUpdate();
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

    private static File newFile(File parent, String child) throws IOException {
        File result = new File(parent, child);
        result.createNewFile();
        return result;
    }
}


