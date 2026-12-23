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
package slash.navigation.graphhopper;

import crosby.binary.Fileformat;
import crosby.binary.Osmformat;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.LongitudeAndLatitude;
import slash.navigation.common.MapDescriptor;
import slash.navigation.datasources.DataSource;
import slash.navigation.download.Action;
import slash.navigation.download.Checksum;
import slash.navigation.download.DownloadManager;
import slash.navigation.routing.DownloadFuture;

import javax.swing.*;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static slash.common.io.Directories.ensureDirectory;
import static slash.common.io.Directories.getApplicationDirectory;
import static slash.common.io.Files.recursiveDelete;

public class GraphHopperTest {
    private static final String MALA_FATRA_URI = "europe/slovakia/mala-fatra-latest.osm.pbf";
    private static final String DK_SH_URI = "europe/dk+sh-latest.osm.pbf";
    private static final String GREAT_BRITAIN_URI = "europe/great-britain-latest.osm.pbf";
    private static final String BRITAIN_AND_IRELAND_URI = "europe/britain-and-ireland-latest.osm.pbf";
    private static final List<LongitudeAndLatitude> INVERNESS = asList(
            new LongitudeAndLatitude(-4.2247, 57.4778), new LongitudeAndLatitude(-4.0247, 57.5778));
    private static final String HAMBURG_URI = "europe/germany/hamburg-latest.osm.pbf";

    @TempDir
    public File temporaryFolder;

    // the production code resolves graph files below the application directory, so use a name
    // unique per test and delete whatever the test created below it again in tearDown()
    private String dataSourceDirectoryName;

    @BeforeEach
    public void setUp() {
        GraphHopper.TEST_MODE = true;

        dataSourceDirectoryName = "graphhopper-test-" + UUID.randomUUID();
    }

    @AfterEach
    public void tearDown() throws IOException {
        GraphHopper.TEST_MODE = true;

        // dataSource() appends the name of the data source
        File[] directories = getApplicationDirectory().listFiles((parent, name) -> name.startsWith(dataSourceDirectoryName));
        if (directories != null)
            for (File directory : directories)
                recursiveDelete(directory);
    }

    private slash.navigation.datasources.File downloadable(String uri, BoundingBox boundingBox, Long contentLength) {
        slash.navigation.datasources.File file = mock(slash.navigation.datasources.File.class);
        when(file.getUri()).thenReturn(uri);
        when(file.getBoundingBox()).thenReturn(boundingBox);
        if (contentLength != null) {
            Checksum checksum = mock(Checksum.class);
            when(checksum.getContentLength()).thenReturn(contentLength);
            when(file.getLatestChecksum()).thenReturn(checksum);
        } // else getLatestChecksum() stays unstubbed, i.e. null -- unknown content length
        return file;
    }

    private DataSource dataSource(String name, slash.navigation.datasources.File... files) {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getDirectory()).thenReturn(dataSourceDirectoryName + "-" + name);
        when(dataSource.getFiles()).thenReturn(asList(files));
        for (slash.navigation.datasources.File file : files)
            when(file.getDataSource()).thenReturn(dataSource);
        return dataSource;
    }

    private GraphHopper hopperWith(DataSource kurviger, DataSource mapsforge, DataSource graphHopper) throws IOException {
        GraphHopper hopper = new GraphHopper(mock(DownloadManager.class));
        hopper.setDataSources(kurviger, mapsforge, graphHopper);
        return hopper;
    }

    private MapDescriptor mapDescriptor(String identifier, BoundingBox boundingBox) {
        MapDescriptor mapDescriptor = mock(MapDescriptor.class);
        when(mapDescriptor.getIdentifier()).thenReturn(identifier);
        when(mapDescriptor.getBoundingBox()).thenReturn(boundingBox);
        return mapDescriptor;
    }

    private File createLocalFile(DataSource dataSource, String uri) throws IOException {
        File file = new File(getApplicationDirectory(dataSource.getDirectory()), uri);
        ensureDirectory(file.getParentFile());
        assertTrue(file.createNewFile());
        return file;
    }

    // rc#105: a graph already loaded for one region must not make GraphHopper believe a later,
    // geographically distant route is already covered. isRequiresDownload() has to check the
    // graph descriptor computed for the CURRENT route (next), not whatever osmPbfFile/hopper
    // happens to still be loaded from an earlier, unrelated route.
    @Test
    public void isRequiresDownloadChecksTheGraphNeededForTheCurrentRouteNotTheOneAlreadyLoaded() throws IOException {
        slash.navigation.datasources.File malaFatraFile = mock(slash.navigation.datasources.File.class);
        when(malaFatraFile.getUri()).thenReturn(MALA_FATRA_URI);
        when(malaFatraFile.getBoundingBox()).thenReturn(new BoundingBox(19.5, 49.6, 18.5, 48.9));

        DataSource graphHopperDataSource = mock(DataSource.class);
        when(graphHopperDataSource.getDirectory()).thenReturn(dataSourceDirectoryName);
        when(graphHopperDataSource.getAction()).thenReturn(Action.Copy.name());
        when(graphHopperDataSource.getBaseUrl()).thenReturn("http://download.geofabrik.de/");
        when(graphHopperDataSource.getFiles()).thenReturn(singletonList(malaFatraFile));
        when(malaFatraFile.getDataSource()).thenReturn(graphHopperDataSource);

        GraphHopper hopper = new GraphHopper(new DownloadManager(newFile(temporaryFolder, "queueFile.xml")));
        hopper.setDataSources(mock(DataSource.class), mock(DataSource.class), graphHopperDataSource);

        // simulate a graph for a distant, unrelated region that is already loaded from an
        // earlier route drawn in this session -- the file still exists on disk
        File previouslyLoadedFile = newFile(temporaryFolder, "denmark-latest.osm.pbf");
        hopper.setOsmPbfFile(previouslyLoadedFile);

        // now route through Mala Fatra, Slovakia: nowhere near the previously loaded graph
        // and not downloaded yet
        DownloadFuture future = hopper.downloadRoutingDataFor("test-map", asList(
                new LongitudeAndLatitude(19.0663111, 49.2578493),
                new LongitudeAndLatitude(19.0763111, 49.2678493)));

        assertTrue(future.isRequiresDownload(),
                "GraphHopper must recognize it needs to download the graph for the route's " +
                        "actual region instead of trusting the previously loaded, unrelated graph");
    }

    // rc#105: when the graph descriptor computed for the current route is already fully present
    // locally, isRequiresDownload() must not just report "no download needed" -- it must also
    // switch osmPbfFile to that graph so getRouteBetween()'s initializeHopper() call loads it,
    // instead of leaving the stale, previously loaded graph in place.
    @Test
    public void isRequiresDownloadSwitchesToAnAlreadyPresentGraphForTheCurrentRoute() throws IOException {
        slash.navigation.datasources.File malaFatraFile = mock(slash.navigation.datasources.File.class);
        when(malaFatraFile.getUri()).thenReturn(MALA_FATRA_URI);
        when(malaFatraFile.getBoundingBox()).thenReturn(new BoundingBox(19.5, 49.6, 18.5, 48.9));

        DataSource graphHopperDataSource = mock(DataSource.class);
        when(graphHopperDataSource.getDirectory()).thenReturn(dataSourceDirectoryName);
        when(graphHopperDataSource.getAction()).thenReturn(Action.Copy.name());
        when(graphHopperDataSource.getBaseUrl()).thenReturn("http://download.geofabrik.de/");
        when(graphHopperDataSource.getFiles()).thenReturn(singletonList(malaFatraFile));
        when(malaFatraFile.getDataSource()).thenReturn(graphHopperDataSource);

        // the file GraphHopper resolves for the Mala Fatra graph descriptor is already fully
        // downloaded at the location the production code would compute for it
        File malaFatraLocalFile = new File(getApplicationDirectory(dataSourceDirectoryName), MALA_FATRA_URI);
        ensureDirectory(malaFatraLocalFile.getParentFile());
        assertTrue(malaFatraLocalFile.createNewFile());

        GraphHopper hopper = new GraphHopper(new DownloadManager(newFile(temporaryFolder, "queueFile.xml")));
        hopper.setDataSources(mock(DataSource.class), mock(DataSource.class), graphHopperDataSource);

        // simulate a graph for a distant, unrelated region that is already loaded from an
        // earlier route drawn in this session -- the file still exists on disk
        File previouslyLoadedFile = newFile(temporaryFolder, "denmark-latest.osm.pbf");
        hopper.setOsmPbfFile(previouslyLoadedFile);

        // now route through Mala Fatra, Slovakia, whose graph is already present locally
        DownloadFuture future = hopper.downloadRoutingDataFor("test-map", asList(
                new LongitudeAndLatitude(19.0663111, 49.2578493),
                new LongitudeAndLatitude(19.0763111, 49.2678493)));

        assertFalse(future.isRequiresDownload(),
                "GraphHopper must not require a download when the graph for the route's " +
                        "actual region is already present locally");
        assertEquals(malaFatraLocalFile,
                hopper.getOsmPbfFile(), "GraphHopper must switch osmPbfFile to the already present graph for the " +
                        "current route instead of leaving the previously loaded graph in place");
    }

    // rc#243: a local graph whose bounding box contains the route may still have no roads there --
    // dk+sh-latest.osm.pbf (Denmark + Schleswig-Holstein) for Hamburg, which is a state of its own.
    // isRequiresDownload() must then move on to the next graph instead of routing with the local one.
    private GraphHopper hopperWithLocalDkShAndRemoteHamburg(boolean localGraphCoversRoute) throws IOException {
        slash.navigation.datasources.File dkShFile = mock(slash.navigation.datasources.File.class);
        when(dkShFile.getUri()).thenReturn(DK_SH_URI);
        when(dkShFile.getBoundingBox()).thenReturn(new BoundingBox(15.65449, 58.06239, 7.46458, 53.356904));
        slash.navigation.datasources.File hamburgFile = mock(slash.navigation.datasources.File.class);
        when(hamburgFile.getUri()).thenReturn(HAMBURG_URI);
        when(hamburgFile.getBoundingBox()).thenReturn(new BoundingBox(10.33637, 53.7465, 9.613465, 53.38581));

        DataSource graphHopperDataSource = mock(DataSource.class);
        when(graphHopperDataSource.getDirectory()).thenReturn(dataSourceDirectoryName);
        when(graphHopperDataSource.getAction()).thenReturn(Action.Copy.name());
        when(graphHopperDataSource.getBaseUrl()).thenReturn("http://download.geofabrik.de/");
        when(graphHopperDataSource.getFiles()).thenReturn(asList(dkShFile, hamburgFile));
        when(dkShFile.getDataSource()).thenReturn(graphHopperDataSource);
        when(hamburgFile.getDataSource()).thenReturn(graphHopperDataSource);

        // dk+sh is downloaded and already imported as a graph, Hamburg is not downloaded
        File dkShLocalFile = new File(getApplicationDirectory(dataSourceDirectoryName), DK_SH_URI);
        ensureDirectory(dkShLocalFile.getParentFile());
        // a PBF header with the real dk+sh bounding box, so the local file becomes a graph descriptor
        writePbfHeader(dkShLocalFile, 7.46458, 15.65449, 58.06239, 53.356904);
        File dkShProperties = new File(new File(dkShLocalFile.getParentFile(), "dk+sh"), PbfUtil.PROPERTIES);
        ensureDirectory(dkShProperties.getParentFile());
        assertTrue(dkShProperties.createNewFile());

        GraphHopper hopper = new GraphHopper(new DownloadManager(newFile(temporaryFolder, "queueFile.xml"))) {
            boolean coversAll(java.util.List<LongitudeAndLatitude> longitudeAndLatitudes) {
                return localGraphCoversRoute;
            }
        };
        hopper.setDataSources(mock(DataSource.class), mock(DataSource.class), graphHopperDataSource);
        return hopper;
    }

    // the smallest PBF that PbfUtil.extractBoundingBox() reads: one raw OSMHeader blob with a bounding box
    private static void writePbfHeader(File file, double left, double right, double top, double bottom) throws IOException {
        Osmformat.HeaderBlock headerBlock = Osmformat.HeaderBlock.newBuilder()
                .setBbox(Osmformat.HeaderBBox.newBuilder()
                        .setLeft(nanoDegrees(left)).setRight(nanoDegrees(right))
                        .setTop(nanoDegrees(top)).setBottom(nanoDegrees(bottom)))
                .build();
        byte[] blob = Fileformat.Blob.newBuilder().setRaw(headerBlock.toByteString()).build().toByteArray();
        byte[] blobHeader = Fileformat.BlobHeader.newBuilder().setType("OSMHeader").setDatasize(blob.length).build().toByteArray();
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file))) {
            out.writeInt(blobHeader.length);
            out.write(blobHeader);
            out.write(blob);
        }
    }

    private static long nanoDegrees(double degrees) {
        return Math.round(degrees * 1000.0 * 1000.0 * 1000.0);
    }

    @Test
    public void isRequiresDownloadMovesOnWhenTheLocalGraphHasNoRoadsForTheRoute() throws IOException {
        GraphHopper hopper = hopperWithLocalDkShAndRemoteHamburg(false);

        // Hamburg: inside the dk+sh bounding box, but not part of the dk+sh extract
        DownloadFuture future = hopper.downloadRoutingDataFor("test-map", asList(
                new LongitudeAndLatitude(9.97, 53.55),
                new LongitudeAndLatitude(9.98, 53.552)));

        assertTrue(future.isRequiresDownload(),
                "GraphHopper must move on to the Hamburg graph and require its download when " +
                        "the local dk+sh graph has no roads for the route");
    }

    @Test
    public void isRequiresDownloadKeepsTheLocalGraphWhenItHasRoadsForTheRoute() throws IOException {
        GraphHopper hopper = hopperWithLocalDkShAndRemoteHamburg(true);

        // Kiel: covered by the local dk+sh graph
        DownloadFuture future = hopper.downloadRoutingDataFor("test-map", asList(
                new LongitudeAndLatitude(10.12, 54.32),
                new LongitudeAndLatitude(10.14, 54.33)));

        assertFalse(future.isRequiresDownload(),
                "GraphHopper must not require a download when the local graph covers the route");
        assertEquals(new File(getApplicationDirectory(dataSourceDirectoryName), DK_SH_URI), hopper.getOsmPbfFile());
    }

    // rc#178: calculateRemainingDownloadSize(...) == 0 used to double as "covered", but it is also
    // 0 when GraphHopper has nothing published for the region at all -- the headline regression,
    // green-on-nothing. isRoutingDataAvailable() must tell the two apart.
    // rc#494: the graphs of Great Britain and of Britain and Ireland both contain Scotland, the smaller is preferred
    private DataSource britishGraphs() {
        return dataSource("routing",
                downloadable(GREAT_BRITAIN_URI, new BoundingBox(2.25, 61.92858, -9.667832, 48.79409), 2150123770L),
                downloadable(BRITAIN_AND_IRELAND_URI, new BoundingBox(3.454774, 61.13564, -15.056252, 49.0), 2557730780L),
                downloadable("europe-latest.osm.pbf", new BoundingBox(46.75, 81.47, -34.49, 29.63), 30000000000L));
    }

    // declines every download, returns the graphs that were asked for
    private List<String> declineDownloads(DownloadFuture future, Runnable whileAsking) {
        GraphHopper.TEST_MODE = false;
        List<String> asked = new ArrayList<>();
        try (MockedStatic<JOptionPane> optionPane = mockStatic(JOptionPane.class)) {
            optionPane.when(() -> JOptionPane.showConfirmDialog(any(), any(), any(), anyInt())).thenAnswer(invocation -> {
                asked.add(invocation.getArgument(1).toString().split("\n")[1]);
                whileAsking.run();
                return JOptionPane.NO_OPTION;
            });
            assertFalse(future.isRequiresDownload());
        }
        return asked;
    }

    @Test
    public void doesNotAskForDownloadsWhenAGraphWasDownloadedSinceTheStart() throws IOException {
        DataSource dataSource = britishGraphs();
        GraphHopper hopper = hopperWith(null, null, dataSource);
        File local = createLocalFile(dataSource, BRITAIN_AND_IRELAND_URI);

        assertEquals(List.of(), declineDownloads(hopper.downloadRoutingDataFor("test-map", INVERNESS), () -> {}));
        assertEquals(local, hopper.getOsmPbfFile());
    }

    @Test
    public void doesNotAskForAGraphThatWasDownloadedWhileAskingForAnother() throws IOException {
        DataSource dataSource = britishGraphs();
        GraphHopper hopper = hopperWith(null, null, dataSource);
        File local = new File(getApplicationDirectory(dataSource.getDirectory()), BRITAIN_AND_IRELAND_URI);

        assertEquals(List.of(GREAT_BRITAIN_URI), declineDownloads(hopper.downloadRoutingDataFor("test-map", INVERNESS), () -> {
            try {
                createLocalFile(dataSource, BRITAIN_AND_IRELAND_URI);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }));
        assertEquals(local, hopper.getOsmPbfFile());
    }

    @Test
    public void asksForTheGraphsOneByOneWhenNoneIsPresent() throws IOException {
        GraphHopper hopper = hopperWith(null, null, britishGraphs());

        assertEquals(List.of(GREAT_BRITAIN_URI, BRITAIN_AND_IRELAND_URI),
                declineDownloads(hopper.downloadRoutingDataFor("test-map", INVERNESS), () -> {}));
    }

    @Test
    public void isRoutingDataAvailableIsFalseWhenNoGraphIsPublishedForTheRegion() throws IOException {
        DataSource graphHopperDataSource = mock(DataSource.class);
        when(graphHopperDataSource.getDirectory()).thenReturn(dataSourceDirectoryName);
        when(graphHopperDataSource.getFiles()).thenReturn(emptyList());

        GraphHopper hopper = new GraphHopper(new DownloadManager(newFile(temporaryFolder, "queueFile.xml")));
        hopper.setDataSources(mock(DataSource.class), mock(DataSource.class), graphHopperDataSource);

        MapDescriptor mapDescriptor = mock(MapDescriptor.class);
        when(mapDescriptor.getIdentifier()).thenReturn("test-map");
        when(mapDescriptor.getBoundingBox()).thenReturn(new BoundingBox(19.5, 49.6, 18.5, 48.9));

        assertFalse(hopper.isRoutingDataAvailable(mapDescriptor),
                "No graph descriptor at all for the region must not be reported as available");
    }

    @Test
    public void isRoutingDataAvailableIsFalseWhenTheRemoteFileHasNoChecksum() throws IOException {
        slash.navigation.datasources.File malaFatraFile = mock(slash.navigation.datasources.File.class);
        when(malaFatraFile.getUri()).thenReturn(MALA_FATRA_URI);
        when(malaFatraFile.getBoundingBox()).thenReturn(new BoundingBox(19.5, 49.6, 18.5, 48.9));
        // getLatestChecksum() is left unstubbed, i.e. null -- unknown content length

        DataSource graphHopperDataSource = mock(DataSource.class);
        when(graphHopperDataSource.getDirectory()).thenReturn(dataSourceDirectoryName);
        when(graphHopperDataSource.getFiles()).thenReturn(singletonList(malaFatraFile));
        when(malaFatraFile.getDataSource()).thenReturn(graphHopperDataSource);

        GraphHopper hopper = new GraphHopper(new DownloadManager(newFile(temporaryFolder, "queueFile.xml")));
        hopper.setDataSources(mock(DataSource.class), mock(DataSource.class), graphHopperDataSource);

        MapDescriptor mapDescriptor = mock(MapDescriptor.class);
        when(mapDescriptor.getIdentifier()).thenReturn("test-map");
        when(mapDescriptor.getBoundingBox()).thenReturn(new BoundingBox(19.2, 49.5, 18.7, 49.0));

        assertFalse(hopper.isRoutingDataAvailable(mapDescriptor),
                "A remote file without a checksum must not be reported as available");
    }

    @Test
    public void isRoutingDataAvailableIsFalseWhenTheGraphIsPublishedButNotDownloaded() throws IOException {
        slash.navigation.datasources.File malaFatraFile = mock(slash.navigation.datasources.File.class);
        when(malaFatraFile.getUri()).thenReturn(MALA_FATRA_URI);
        when(malaFatraFile.getBoundingBox()).thenReturn(new BoundingBox(19.5, 49.6, 18.5, 48.9));
        Checksum checksum = mock(Checksum.class);
        when(checksum.getContentLength()).thenReturn(1234L);
        when(malaFatraFile.getLatestChecksum()).thenReturn(checksum);

        DataSource graphHopperDataSource = mock(DataSource.class);
        when(graphHopperDataSource.getDirectory()).thenReturn(dataSourceDirectoryName);
        when(graphHopperDataSource.getFiles()).thenReturn(singletonList(malaFatraFile));
        when(malaFatraFile.getDataSource()).thenReturn(graphHopperDataSource);

        GraphHopper hopper = new GraphHopper(new DownloadManager(newFile(temporaryFolder, "queueFile.xml")));
        hopper.setDataSources(mock(DataSource.class), mock(DataSource.class), graphHopperDataSource);

        MapDescriptor mapDescriptor = mock(MapDescriptor.class);
        when(mapDescriptor.getIdentifier()).thenReturn("test-map");
        when(mapDescriptor.getBoundingBox()).thenReturn(new BoundingBox(19.2, 49.5, 18.7, 49.0));

        assertFalse(hopper.isRoutingDataAvailable(mapDescriptor),
                "A graph that is published but not yet downloaded must not be reported as available");
    }

    @Test
    public void isRoutingDataAvailableIsTrueWhenTheGraphDirectoryExistsLocally() throws IOException {
        DataSource graphHopperDataSource = mock(DataSource.class);
        when(graphHopperDataSource.getDirectory()).thenReturn(dataSourceDirectoryName);

        // a graph directory ("mala-fatra") with its properties marker file, sitting next to the
        // PBF it was imported from -- the genuine "already downloaded and processed" case
        File graphHopperDirectory = getApplicationDirectory(dataSourceDirectoryName);
        File pbfFile = new File(graphHopperDirectory, "mala-fatra-latest.osm.pbf");
        assertTrue(pbfFile.createNewFile());
        File graphDirectory = ensureDirectory(new File(graphHopperDirectory, "mala-fatra"));
        assertTrue(new File(graphDirectory, "properties").createNewFile());

        GraphHopper hopper = new GraphHopper(new DownloadManager(newFile(temporaryFolder, "queueFile.xml")));
        hopper.setDataSources(mock(DataSource.class), mock(DataSource.class), graphHopperDataSource);

        MapDescriptor mapDescriptor = mock(MapDescriptor.class);
        when(mapDescriptor.getIdentifier()).thenReturn("mala-fatra");

        assertTrue(hopper.isRoutingDataAvailable(mapDescriptor),
                "A graph directory that already exists locally must be reported as available");
    }

    // rc#180: the method is named "remaining download size" and sums into an accumulator, but
    // stopped at the first missing graph -- a call covering several maps reported the size of the
    // first missing one, not the remaining total. The pick-one-alternative rule has to apply per
    // map, the sum across maps.
    @Test
    public void remainingSizeSumsAcrossSeveralMissingMaps() throws IOException {
        DataSource dataSource = dataSource("routing",
                downloadable("europe/germany/germany-latest.osm.pbf", new BoundingBox(15.0, 55.1, 5.9, 47.3), 100L),
                downloadable("europe/austria/austria-latest.osm.pbf", new BoundingBox(17.2, 49.0, 9.5, 46.4), 200L));

        GraphHopper hopper = hopperWith(dataSource("kurviger"), dataSource("mapsforge"), dataSource);

        assertEquals(300L,
                hopper.calculateRemainingDownloadSize(asList(
                        mapDescriptor("europe/germany", new BoundingBox(13.8, 54.9, 6.2, 47.5)),
                        mapDescriptor("europe/austria", new BoundingBox(16.9, 48.8, 9.7, 46.5)))), "The remaining download size for several maps must sum the sizes of every " +
                        "map's missing graph instead of stopping after the first");
    }

    // rc#180: kurviger graphs, mapsforge graphs and geofabrik PBFs are interchangeable sources
    // for the same region -- only one of them would ever be downloaded, so only one of them is
    // counted (mirroring the deliberate break in downloadRoutingData()).
    @Test
    public void remainingSizeCountsOneAlternativePerMap() throws IOException {
        BoundingBox germany = new BoundingBox(15.0, 55.1, 5.9, 47.3);
        GraphHopper hopper = hopperWith(
                dataSource("kurviger", downloadable("europe/germany.zip", germany, 100L)),
                dataSource("mapsforge", downloadable("mapsforge/europe/germany.map", germany, 200L)),
                dataSource("routing", downloadable("europe/germany-latest.osm.pbf", germany, 300L)));

        assertEquals(100L,
                hopper.calculateRemainingDownloadSize(singletonList(
                        mapDescriptor("europe/germany", new BoundingBox(13.8, 54.9, 6.2, 47.5)))), "Interchangeable alternatives for one map must count once, not add up");
    }

    // rc#180: since the per-map rule now looks at every map separately, a downloadable that
    // serves several maps of one call (a Europe-wide PBF serving both germany and austria) must
    // still be counted only once.
    @Test
    public void remainingSizeCountsASharedDownloadableOnce() throws IOException {
        DataSource dataSource = dataSource("routing",
                downloadable("europe/europe-latest.osm.pbf", new BoundingBox(30.0, 70.0, 5.0, 45.0), 100L));

        GraphHopper hopper = hopperWith(dataSource("kurviger"), dataSource("mapsforge"), dataSource);

        assertEquals(100L,
                hopper.calculateRemainingDownloadSize(asList(
                        mapDescriptor("europe/germany", new BoundingBox(13.8, 54.9, 6.2, 47.5)),
                        mapDescriptor("europe/austria", new BoundingBox(16.9, 48.8, 9.7, 46.5)))), "A downloadable serving several maps of one call must be counted once");
    }

    // rc#180: nothing is missing, so nothing remains to download -- for any number of maps.
    @Test
    public void remainingSizeIsZeroWhenEveryGraphIsPresent() throws IOException {
        DataSource dataSource = dataSource("routing",
                downloadable("europe/germany/germany-latest.osm.pbf", new BoundingBox(15.0, 55.1, 5.9, 47.3), 100L),
                downloadable("europe/austria/austria-latest.osm.pbf", new BoundingBox(17.2, 49.0, 9.5, 46.4), 200L));
        createLocalFile(dataSource, "europe/germany/germany-latest.osm.pbf");
        createLocalFile(dataSource, "europe/austria/austria-latest.osm.pbf");

        GraphHopper hopper = hopperWith(dataSource("kurviger"), dataSource("mapsforge"), dataSource);

        assertEquals(0L,
                hopper.calculateRemainingDownloadSize(asList(
                        mapDescriptor("europe/germany", new BoundingBox(13.8, 54.9, 6.2, 47.5)),
                        mapDescriptor("europe/austria", new BoundingBox(16.9, 48.8, 9.7, 46.5)))), "Present graphs must not add to the remaining download size");
    }

    // rc#180: a downloadable without a checksum has an unknown size -- it is skipped, and the
    // search for the map's first countable alternative continues with the next descriptor.
    @Test
    public void remainingSizeSkipsDescriptorsWithoutChecksum() throws IOException {
        BoundingBox germany = new BoundingBox(15.0, 55.1, 5.9, 47.3);
        GraphHopper hopper = hopperWith(
                dataSource("kurviger", downloadable("europe/germany.zip", germany, null)),
                dataSource("mapsforge", downloadable("mapsforge/europe/germany.map", germany, 200L)),
                dataSource("routing"));

        assertEquals(200L,
                hopper.calculateRemainingDownloadSize(singletonList(
                        mapDescriptor("europe/germany", new BoundingBox(13.8, 54.9, 6.2, 47.5)))), "A descriptor without a checksum must be skipped in favor of the next " +
                        "alternative instead of ending the search for the map's size");
    }

    // boxes and sizes from the catalog: the box of the Openandromaps map of Iceland is a little wider
    // than that of Iceland's graph, so only Greenland and Europe contain the map
    private static final BoundingBox ICELAND_OAM_MAP = new BoundingBox(-12.0, 67.5, -26.0, 63.0);
    private static final BoundingBox ICELAND_MAPSFORGE_MAP = new BoundingBox(-12.31708, 67.60085, -25.8, 62.74553);

    private DataSource geofabrik() {
        return dataSource("routing",
                downloadable("north-america/greenland-latest.osm.pbf", new BoundingBox(-9.454384, 84.44358, -75.3894, 58.60788), 25L),
                downloadable("europe-latest.osm.pbf", new BoundingBox(45.0, 81.47299, -34.49296, 30.81659), 34839L),
                downloadable("europe/iceland-latest.osm.pbf", new BoundingBox(-12.41708, 67.50085, -25.74085, 62.84553), 64L));
    }

    @Test
    public void downloadsTheGraphOfTheMapInsteadOfANeighbourThatContainsIt() throws IOException {
        GraphHopper hopper = hopperWith(dataSource("kurviger"), dataSource("mapsforge"), geofabrik());

        assertEquals(64L, hopper.calculateRemainingDownloadSize(singletonList(mapDescriptor("europe/Iceland.zip", ICELAND_OAM_MAP))));
        assertEquals(64L, hopper.calculateRemainingDownloadSize(singletonList(mapDescriptor("europe/iceland.map", ICELAND_MAPSFORGE_MAP))));
    }

    @Test
    public void offersNoOtherGraphWhenTheGraphOfTheMapIsPresent() throws IOException {
        DataSource geofabrik = geofabrik();
        createLocalFile(geofabrik, "europe/iceland-latest.osm.pbf");

        GraphHopper hopper = hopperWith(dataSource("kurviger"), dataSource("mapsforge"), geofabrik);

        assertEquals(0L, hopper.calculateRemainingDownloadSize(singletonList(mapDescriptor("europe/Iceland.zip", ICELAND_OAM_MAP))));
    }

    @Test
    public void offersNoOtherGraphWhenADatedExtractOfTheMapIsPresent() throws IOException {
        DataSource geofabrik = geofabrik();
        writePbfHeader(createLocalFile(geofabrik, "europe/iceland-261214.osm.pbf"), -25.74085, -12.41708, 67.50085, 62.84553);

        GraphHopper hopper = hopperWith(dataSource("kurviger"), dataSource("mapsforge"), geofabrik);

        assertEquals(0L, hopper.calculateRemainingDownloadSize(singletonList(mapDescriptor("europe/Iceland.zip", ICELAND_OAM_MAP))));
    }

    @Test
    public void prefersThePbfOverAPrebuiltGraphWithoutBoundingBox() throws IOException {
        GraphHopper hopper = hopperWith(dataSource("kurviger"),
                dataSource("mapsforge", downloadable("europe/iceland.zip", null, 12L)), geofabrik());

        assertEquals(64L, hopper.calculateRemainingDownloadSize(singletonList(mapDescriptor("europe/iceland.map", ICELAND_MAPSFORGE_MAP))));
    }

    @Test
    public void prefersAContinentOverAnExtractThatSpansTheGlobe() throws IOException {
        GraphHopper hopper = hopperWith(dataSource("kurviger"), dataSource("mapsforge"), dataSource("routing",
                downloadable("north-america/us/alaska-latest.osm.pbf", new BoundingBox(179.99, 72.0, -179.99, 50.0), 143L),
                downloadable("europe-latest.osm.pbf", new BoundingBox(100.0, 81.47299, -34.49296, 30.81659), 34839L)));

        assertEquals(34839L, hopper.calculateRemainingDownloadSize(singletonList(
                mapDescriptor("russia/volga-fed-district.map", new BoundingBox(61.0, 61.0, 41.0, 51.0)))));
    }

    @Test
    public void offersTheGraphOfTheMapWhenOneWithALongerNameIsPresent() throws IOException {
        DataSource kurviger = dataSource("kurviger");
        createLocalFile(kurviger, "africa/south-sudan/properties");
        GraphHopper hopper = hopperWith(kurviger, dataSource("mapsforge"), dataSource("routing",
                downloadable("africa/sudan-latest.osm.pbf", new BoundingBox(39.0, 22.3, 21.7, 8.6), 130L)));

        assertEquals(130L, hopper.calculateRemainingDownloadSize(singletonList(
                mapDescriptor("africa/sudan.map", new BoundingBox(38.9, 22.2, 21.8, 8.7)))));
    }

    @Test
    public void offersTheGraphOfTheMapWhenOneWithTheSameNameElsewhereIsPresent() throws IOException {
        DataSource geofabrik = dataSource("routing",
                downloadable("europe/georgia-latest.osm.pbf", new BoundingBox(46.8, 43.6, 39.9, 41.0), 90L));
        writePbfHeader(createLocalFile(geofabrik, "north-america/us/georgia-latest.osm.pbf"), -85.61, -80.75, 35.0, 30.35);
        GraphHopper hopper = hopperWith(dataSource("kurviger"), dataSource("mapsforge"), geofabrik);

        assertEquals(90L, hopper.calculateRemainingDownloadSize(singletonList(
                mapDescriptor("asia/Georgia.zip", new BoundingBox(46.7, 43.5, 40.0, 41.1)))));
    }

    @Test
    public void downloadsOneGraphForEveryMap() throws IOException {
        DownloadManager downloadManager = mock(DownloadManager.class);
        DataSource dataSource = dataSource("routing",
                downloadable("europe/germany-latest.osm.pbf", new BoundingBox(15.0, 55.1, 5.9, 47.3), 100L),
                downloadable("europe/austria-latest.osm.pbf", new BoundingBox(17.2, 49.0, 9.5, 46.4), 200L));
        when(dataSource.getBaseUrl()).thenReturn("https://example.org/");
        when(dataSource.getAction()).thenReturn("Copy");
        GraphHopper hopper = new GraphHopper(downloadManager);
        hopper.setDataSources(dataSource("kurviger"), dataSource("mapsforge"), dataSource);

        hopper.downloadRoutingData(asList(
                mapDescriptor("europe/germany.map", new BoundingBox(15.1, 55.2, 5.8, 47.2)),
                mapDescriptor("europe/austria.map", new BoundingBox(17.3, 49.1, 9.4, 46.3))));

        verify(downloadManager).queueForDownload(any(), eq("https://example.org/europe/germany-latest.osm.pbf"), any(), any(), any());
        verify(downloadManager).queueForDownload(any(), eq("https://example.org/europe/austria-latest.osm.pbf"), any(), any(), any());
    }

    private static File newFile(File parent, String child) throws IOException {
        File result = new File(parent, child);
        result.createNewFile();
        return result;
    }
}
