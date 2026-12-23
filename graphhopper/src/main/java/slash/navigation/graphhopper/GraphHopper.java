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

import com.graphhopper.GHRequest;
import com.graphhopper.GHResponse;
import com.graphhopper.ResponsePath;
import com.graphhopper.config.Profile;
import com.graphhopper.routing.ev.VehicleAccess;
import com.graphhopper.routing.util.AccessFilter;
import com.graphhopper.routing.util.EdgeFilter;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.storage.index.LocationIndex;
import com.graphhopper.storage.index.Snap;
import com.graphhopper.util.CustomModel;
import com.graphhopper.util.PointList;
import com.graphhopper.util.exceptions.DetailedIllegalArgumentException;
import com.graphhopper.util.shapes.GHPoint3D;
import slash.common.io.Files;
import slash.navigation.common.*;
import slash.navigation.datasources.DataSource;
import slash.navigation.datasources.Downloadable;
import slash.navigation.download.Action;
import slash.navigation.download.Download;
import slash.navigation.download.DownloadManager;
import slash.navigation.download.Checksum;
import slash.navigation.download.FileAndChecksum;
import slash.navigation.routing.*;
import slash.navigation.routing.RoutingResult.Validity;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.graphhopper.json.Statement.If;
import static com.graphhopper.json.Statement.Op.LIMIT;
import static com.graphhopper.json.Statement.Op.MULTIPLY;
import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static javax.swing.JOptionPane.*;
import static slash.common.io.Directories.ensureDirectory;
import static slash.common.io.Files.asLogString;
import static slash.common.io.Transfer.formatSize;
import static slash.common.io.Files.removeExtension;
import static slash.navigation.download.Action.Extract;
import static slash.navigation.graphhopper.PbfUtil.lookupGraphDirectory;
import static slash.navigation.routing.RoutingResult.Validity.*;

/**
 * Encapsulates access to the GraphHopper.
 *
 * @author Christian Pesch
 */

public class GraphHopper extends BaseRoutingService {
    private static final Preferences preferences = Preferences.userNodeForPackage(GraphHopper.class);
    private static final Logger log = Logger.getLogger(GraphHopper.class.getName());
    private static final String BASE_URL_PREFERENCE = "baseUrl";
    private static final TravelMode CAR = new TravelMode("car");
    private static final List<TravelMode> TRAVEL_MODES = asList(new TravelMode("bike"), CAR, new TravelMode("foot"));
    static boolean TEST_MODE = false;

    private static final String PBF_SUFFIX = "-latest.osm.pbf";
    private static final String POLY_SUFFIX = ".poly";

    private final DownloadManager downloadManager;
    // keyed by uri of the PBF; an empty value is a negative result (no or unusable polygon)
    private final Map<String, Optional<Polygon>> polygons = new ConcurrentHashMap<>();
    private final Set<String> polygonsRequested = ConcurrentHashMap.newKeySet();
    private final ExecutorService polygonExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "GraphHopper-Poly");
        thread.setDaemon(true);
        return thread;
    });
    private GraphManager graphManager;

    private DownloadableFinder finder;
    private volatile com.graphhopper.GraphHopper hopper;
    private java.io.File osmPbfFile;

    public GraphHopper(DownloadManager downloadManager) {
        this.downloadManager = downloadManager;
    }

    public String getName() {
        return "GraphHopper";
    }

    public synchronized boolean isInitialized() {
        return graphManager != null;
    }

    public synchronized void setDataSources(DataSource kurviger, DataSource mapsforge, DataSource graphHopper) throws IOException {
        this.graphManager = new GraphManager(kurviger, mapsforge, graphHopper);
        this.finder = new DownloadableFinder(graphManager);
    }

    public boolean isDownload() {
        return true;
    }

    public List<TravelMode> getAvailableTravelModes() {
        return TRAVEL_MODES;
    }

    public TravelMode getPreferredTravelMode() {
        return CAR;
    }

    public TravelRestrictions getAvailableTravelRestrictions() {
        return new TravelRestrictions(true, true, true, false, true);
    }

    public String getPath() {
        return graphManager != null ? graphManager.getPath() : "";
    }

    public void setPath(String path) {
        graphManager.setPath(path);
    }

    private String getBaseUrl(DataSource dataSource) {
        return preferences.get(BASE_URL_PREFERENCE + dataSource.getName(), dataSource.getBaseUrl());
    }

    private java.io.File getDirectory(DataSource dataSource) {
        return graphManager.getDirectory(dataSource);
    }

    private java.io.File createFile(Downloadable downloadable) {
        return new java.io.File(getDirectory(downloadable.getDataSource()), downloadable.getUri());
    }

    private java.io.File createFile(GraphDescriptor graphDescriptor) {
        return graphDescriptor.getLocalFile() != null ? graphDescriptor.getLocalFile() :
                new java.io.File(getDirectory(graphDescriptor.getRemoteFile().getDataSource()), graphDescriptor.getRemoteFile().getUri());
    }

    private java.io.File createDirectory(Downloadable downloadable) {
        return ensureDirectory(new java.io.File(getDirectory(downloadable.getDataSource()), removeExtension(downloadable.getUri())).getParentFile());
    }

    public RoutingResult getRouteBetween(NavigationPosition from, NavigationPosition to, TravelMode travelMode, TravelRestrictions travelRestrictions) {
        initializeHopper();
        com.graphhopper.GraphHopper hopper = this.hopper;
        if (hopper == null)
            throw new IllegalStateException("Could not initialize from graph directory of GraphHopper");

        SecondCounter counter = new SecondCounter() {
            protected void second(int second) {
                fireRouting(second);
            }
        };
        counter.start();

        long start = currentTimeMillis();
        try {
            GHRequest request = new GHRequest(from.getLatitude(), from.getLongitude(), to.getLatitude(), to.getLongitude());
            request.setProfile(travelMode.name());
            CustomModel customModel = new CustomModel();
            if (travelRestrictions.avoidBridges())
                customModel.addToPriority(If("road_environment == BRIDGE", MULTIPLY, "0"));
            if (travelRestrictions.avoidFerries())
                customModel.addToPriority(If("road_environment == FERRY", MULTIPLY, "0"));
            if (travelRestrictions.avoidMotorways())
                customModel.addToPriority(If("road_class == MOTORWAY", MULTIPLY, "0"));
            // if (travelRestrictions.isAvoidToll())
            //    customModel.addToPriority(Statement.If("toll == all", MULTIPLY, "0"));
            if (travelRestrictions.avoidTunnels())
                customModel.addToPriority(If("road_environment == TUNNEL", MULTIPLY, "0"));
            request.setCustomModel(customModel);
            GHResponse response = hopper.route(request);
            if (response.hasErrors()) {
                String errors = asLogString(response.getErrors());
                log.severe(format("Error while routing between %s and %s: %s", from, to, errors));

                boolean pointNotFound = !response.getErrors().isEmpty() && response.getErrors().get(0) instanceof DetailedIllegalArgumentException;
                if (pointNotFound)
                    return new RoutingResult(null, null, PointNotFound);

                throw new RuntimeException(errors);
            }
            ResponsePath path = response.getBest();
            Validity validity = path.getErrors().isEmpty() ? Valid : Invalid;
            return new RoutingResult(asPositions(path.getPoints()), new DistanceAndTime(path.getDistance(), path.getTime()), validity);
        } finally {
            counter.stop();

            long end = currentTimeMillis();
            log.info(format("Routing from %s to %s with %s took %d milliseconds", from, to, getOsmPbfFile(), end - start));
        }
    }

    /**
     * Snap only to edges the travel mode may use, in either direction: with all edges, a bicycle
     * position next to a motorway snaps onto the motorway and a car position next to a cycleway
     * onto the cycleway. Every profile from {@link #createHopper()} has a {@code <mode>_access}
     * encoded value; falls back to all edges if the graph lacks it.
     */
    static EdgeFilter createSnapFilter(EncodingManager encodingManager, TravelMode travelMode) {
        String accessKey = VehicleAccess.key(travelMode.name());
        if (!encodingManager.hasEncodedValue(accessKey))
            return EdgeFilter.ALL_EDGES;
        return AccessFilter.allEdges(encodingManager.getBooleanEncodedValue(accessKey));
    }

    public NavigationPosition getSnapToRoadPosition(NavigationPosition position, TravelMode travelMode) {
        try {
            com.graphhopper.GraphHopper hopper = this.hopper;
            if (hopper == null)
                return null;
            LocationIndex locationIndex = hopper.getLocationIndex();
            EdgeFilter filter = createSnapFilter(hopper.getEncodingManager(), travelMode != null ? travelMode : getPreferredTravelMode());
            Snap snap = locationIndex.findClosest(position.getLatitude(), position.getLongitude(), filter);

            log.info(format("Found snapping position %s for %s with query distance %s",
                    snap.getSnappedPoint(), position, snap.getQueryDistance()));
            if (snap.isValid() && snap.getQueryDistance() < 100.0) {
                GHPoint3D snappedPoint = snap.getSnappedPoint();
                return new SimpleNavigationPosition(snappedPoint.lon, snappedPoint.lat);
            }
        } catch (Exception e) {
            log.severe("Snapping position " + position + " failed: " + e.getMessage());
        }
        return null;
    }

    synchronized java.io.File getOsmPbfFile() {
        return osmPbfFile;
    }

    synchronized void setOsmPbfFile(java.io.File osmPbfFile) {
        this.osmPbfFile = osmPbfFile;
    }

    private boolean existsFile(File file) {
        return file != null && file.exists();
    }

    private boolean existsOsmPbfFile() {
        return existsFile(getOsmPbfFile());
    }

    private File getGraphDirectory(File file) {
        return file != null ? lookupGraphDirectory(file) : null;
    }

    private File getGraphDirectory() {
        return getGraphDirectory(getOsmPbfFile());
    }

    private boolean existsGraphDirectory(File file) {
        File graphDirectory = getGraphDirectory(file);
        return graphDirectory != null && PbfUtil.createPropertiesFile(graphDirectory).exists();
    }

    private boolean existsGraphDirectory() {
        return existsGraphDirectory(getOsmPbfFile());
    }

    synchronized void initializeHopper() {
        if (!existsGraphDirectory() && !existsOsmPbfFile())
            return;

        java.io.File osmPbfFile = getOsmPbfFile();
        File graphDirectory = getGraphDirectory();
        if (hopper != null) {
            // avoid close() and importOrLoad() if the osmPbfFile stayed the same
            String location = hopper.getGraphHopperLocation();
            if (location != null && graphDirectory != null && location.equals(graphDirectory.getAbsolutePath()))
                return;

            hopper.close();
            hopper = null;
        }

        SecondCounter counter = new SecondCounter() {
            protected void second(int second) {
                fireInitializing(second);
            }
        };
        counter.start();

        long start = currentTimeMillis();
        try {
            // load existing graph first
            if (existsGraphDirectory()) {
                log.info(format("Loading existing graph from %s", graphDirectory));
                this.hopper = graphDirectory != null ? loadHopper(graphDirectory) : null;
                if (this.hopper != null)
                    return;
            }

            // if there is none or it fails:
            log.info(format("Creating graph from %s to %s", osmPbfFile, graphDirectory));
            this.hopper = graphDirectory != null ? importHopper(osmPbfFile, graphDirectory) : null;
        } catch (IllegalStateException e) {
            log.warning("Could not initialize GraphHopper: " + e);
            throw e;
        } finally {
            counter.stop();

            long end = currentTimeMillis();
            log.info(format("Initializing from %s took %d milliseconds", graphDirectory, end - start));
        }
    }

    private com.graphhopper.GraphHopper createHopper() {
        List<Profile> profiles = getAvailableTravelModes().stream()
                .map(mode -> new Profile(mode.name())
                                .setName(mode.name())
                                .setCustomModel(new CustomModel()
                                        .addToPriority(If("!" + mode.name() + "_access", MULTIPLY, "0"))
                                        .addToSpeed(If("true", LIMIT, mode.name() + "_average_speed")))
                )
                .toList();

        String modePriorityAndSpeed = getAvailableTravelModes().stream()
                .flatMap(mode -> Stream.of(mode.name() + "_access", mode.name() + "_average_speed"))
                .collect(Collectors.joining(","));

        return new com.graphhopper.GraphHopper()
                .setEncodedValuesString("road_class,road_environment,toll," + modePriorityAndSpeed)
                .setProfiles(profiles);
    }

    private com.graphhopper.GraphHopper loadHopper(File graphDirectory) {
        com.graphhopper.GraphHopper result = createHopper()
                .setGraphHopperLocation(graphDirectory.getAbsolutePath());
        try {
            if (result.load())
                return result;
        } catch (IllegalStateException e) {
            log.warning(format("GraphHopper couldn't read %s: %s. Deleting then reimporting.", graphDirectory, e.getLocalizedMessage()));

            try {
                Files.recursiveDelete(graphDirectory);
                log.warning(format("Deleted %s. Now reimporting", graphDirectory));
            } catch (IOException ex) {
                log.warning(format("RouteConverter couldn't delete %s: %s. Failing.", graphDirectory, e.getLocalizedMessage()));
            }
        }
        return null;
    }

    private com.graphhopper.GraphHopper importHopper(File osmPbfFile, File graphDirectory) {
        com.graphhopper.GraphHopper result = createHopper();
        result.setOSMFile(osmPbfFile.getAbsolutePath())
                // could set .setElevation(true) and .setElevationProvider(...)
                .setGraphHopperLocation(graphDirectory.getAbsolutePath());
        return result.importOrLoad();
    }

    private List<NavigationPosition> asPositions(PointList points) {
        List<NavigationPosition> result = new ArrayList<>();
        for (int i = 0, c = points.size(); i < c; i++) {
            GHPoint3D ghPoint = points.get(i);
            result.add(new SimpleNavigationPosition(ghPoint.getLon(), ghPoint.getLat(), ghPoint.getEle(), null));
        }
        return result;
    }

    public DownloadFuture downloadRoutingDataFor(String mapIdentifier, List<LongitudeAndLatitude> longitudeAndLatitudes) {
        Set<MapDescriptor> mapDescriptors = new HashSet<>();
        for (int i = 0; i < longitudeAndLatitudes.size() - 1; i += 2) {
            LongitudeAndLatitude l1 = longitudeAndLatitudes.get(i);
            LongitudeAndLatitude l2 = longitudeAndLatitudes.get(i + 1);
            mapDescriptors.add(new LatitudeAndLongitudeMapDescriptor(mapIdentifier, l1, l2));
        }

        List<GraphDescriptor> graphDescriptors = finder.getGraphDescriptorsFor(mapDescriptors);
        // the local graphs are collected at the start only: one downloaded since then is known as a remote
        // graph, but still preferred over those that would have to be downloaded first (rc#494)
        graphDescriptors.sort(Comparator.comparing(graphDescriptor -> !isPresentForRouting(graphDescriptor)));
        return new DownloadFutureImpl(graphDescriptors, longitudeAndLatitudes);
    }

    // true if the loaded graph finds a road for every position; a graph that cannot be
    // loaded answers true, so the caller keeps its previous behaviour
    boolean coversAll(List<LongitudeAndLatitude> longitudeAndLatitudes) {
        initializeHopper();
        com.graphhopper.GraphHopper hopper = this.hopper;
        if (hopper == null)
            return true;

        LocationIndex locationIndex = hopper.getLocationIndex();
        for (LongitudeAndLatitude longitudeAndLatitude : longitudeAndLatitudes) {
            Snap snap = locationIndex.findClosest(longitudeAndLatitude.latitude(), longitudeAndLatitude.longitude(), EdgeFilter.ALL_EDGES);
            if (!snap.isValid())
                return false;
        }
        return true;
    }

    private boolean isPresentForRouting(GraphDescriptor graphDescriptor) {
        File file = createFile(graphDescriptor);
        return existsFile(file) || existsGraphDirectory(file);
    }

    private class DownloadFutureImpl implements DownloadFuture {
        private final List<GraphDescriptor> graphDescriptors;
        private final List<LongitudeAndLatitude> longitudeAndLatitudes;
        private GraphDescriptor next;

        DownloadFutureImpl(Collection<GraphDescriptor> graphDescriptors, List<LongitudeAndLatitude> longitudeAndLatitudes) {
            this.graphDescriptors = new ArrayList<>(graphDescriptors);
            this.longitudeAndLatitudes = longitudeAndLatitudes;
            this.next = !graphDescriptors.isEmpty() ? this.graphDescriptors.remove(0) : null;
        }

        public boolean isRequiresDownload() {
            while (next != null) {
                // check against the graph descriptor computed for THIS route (next), not against
                // whatever osmPbfFile/hopper happens to be loaded from an earlier, possibly distant
                // route: that stale singleton state otherwise stays "satisfied" forever and next is
                // silently discarded, so the wrong graph keeps being used (rc#105)
                File file = createFile(next);
                if (!isPresentForRouting(next)) {
                    log.fine("existsGraphDirectory(next)=" + existsGraphDirectory(file) + " getGraphDirectory(next)=" + getGraphDirectory(file) +
                            " existsFile(next)=" + existsFile(file) + " next=" + file +
                            " graphDescriptors=" + graphDescriptors);
                    return confirmDownload();
                }

                // next is already fully available locally: point osmPbfFile at it right away so
                // initializeHopper() (called unconditionally from getRouteBetween()) switches the
                // loaded graph even though no download/processing is triggered below
                setOsmPbfFile(file);

                // a local graph whose bounding box contains the route may still have no roads
                // there, e.g. dk+sh-latest.osm.pbf for Hamburg, which is a state of its own; only
                // an already imported graph can be asked cheaply, so try the next graph then (rc#243)
                if (!existsGraphDirectory(file) || coversAll(longitudeAndLatitudes))
                    return false;

                log.info(format("Graph %s has no roads for %s, trying the next graph", file, longitudeAndLatitudes));
                next = !graphDescriptors.isEmpty() ? graphDescriptors.remove(0) : null;
            }
            return false;
        }

        private boolean confirmDownload() {
            if (TEST_MODE)
                return true;

            while(!graphDescriptors.isEmpty()) {
                slash.navigation.datasources.File file = next.getRemoteFile();
                if (file == null)
                    return true;

                Long size = file.getLatestChecksum() != null ? file.getLatestChecksum().getContentLength() : null;
                int confirm = showConfirmDialog(null,
                        "Do you want to download the routing data\n" +
                                file.getUri() + "\n" +
                                "with a size of " + formatSize(size) + "?",
                        "GraphHopper", YES_NO_OPTION);
                if (confirm == YES_OPTION)
                    return true;
                this.next = graphDescriptors.remove(0);
                // may have been downloaded in the meantime: there is no need to ask for it
                if (isPresentForRouting(next))
                    break;
            }
            if (next != null)
                setOsmPbfFile(createFile(next));
            return false;
        }

        public void download() {
            fireDownloading();
            downloadAndWait(next);
            setOsmPbfFile(createFile(next));
        }

        public boolean isRequiresProcessing() {
            boolean requiresProcessing = !existsGraphDirectory() && existsOsmPbfFile();
            if (requiresProcessing)
                log.info("existsGraphDirectory()=" + existsGraphDirectory() + " getGraphDirectory()=" + getGraphDirectory() +
                        " existsOsmPbfFile()=" + existsOsmPbfFile() + " getOsmPbfFile()=" + getOsmPbfFile());
            return requiresProcessing;
        }

        public void process() {
            initializeHopper();
        }
    }

    private void downloadAndWait(GraphDescriptor graphDescriptor) {
        Downloadable downloadable = graphDescriptor.getRemoteFile();
        if (downloadable != null) {
            Download download = download(downloadable);
            downloadManager.waitForCompletion(singletonList(download));
        }
    }

    private void download(GraphDescriptor graphDescriptor) {
        Downloadable downloadable = graphDescriptor.getRemoteFile();
        if (downloadable != null) {
            download(downloadable);
        }
    }

    private Download download(Downloadable downloadable) {
        String uri = downloadable.getUri();
        String url = getBaseUrl(downloadable.getDataSource()) + uri;
        Action action = Action.valueOf(downloadable.getDataSource().getAction());
        File file = action.equals(Extract) ? createDirectory(downloadable) : createFile(downloadable);
        return downloadManager.queueForDownload(getName() + " Routing Data: " + uri, url, action,
                FileAndChecksum.forChecksums(file, downloadable.getChecksums()), null);
    }

    // overrides the getCoverageTiles()-based default: GraphHopper has no tile grid (see
    // getCoverageTiles()), so the default would always see an empty map and answer false,
    // while calculateRemainingDownloadSize() == 0 cannot tell "downloaded" from "nothing
    // published at all" -- which is what the coverage overlay showed as green (issue 178).
    // Deliberately any-of: a map whose bounding box intersects several published graphs counts
    // as available once the first of them is present locally, since routing then works inside
    // that graph -- and getRoutingCoverage() draws exactly its polygon, so the overlay shows
    // the served region rather than the whole, only partially served bounding box.
    @Override
    public boolean isRoutingDataAvailable(MapDescriptor mapDescriptor) {
        List<GraphDescriptor> graphDescriptors = finder.getGraphDescriptorsForMap(mapDescriptor);
        for (GraphDescriptor graphDescriptor : graphDescriptors) {
            if (graphDescriptor.getLocalFile() != null && graphDescriptor.hasGraphDirectory())
                return true;

            Downloadable downloadable = graphDescriptor.getRemoteFile();
            if (downloadable != null && createFile(downloadable).exists())
                return true;
        }
        return false;
    }

    public long calculateRemainingDownloadSize(List<MapDescriptor> mapDescriptors) {
        long total = 0L;
        for (GraphDescriptor graphDescriptor : findMissingGraphDescriptors(mapDescriptors)) {
            Checksum checksum = graphDescriptor.getRemoteFile().getLatestChecksum();
            if (checksum != null && checksum.getContentLength() != null)
                total += checksum.getContentLength();
        }
        return total;
    }

    public void downloadRoutingData(List<MapDescriptor> mapDescriptors) {
        for (GraphDescriptor graphDescriptor : findMissingGraphDescriptors(mapDescriptors))
            download(graphDescriptor);
    }

    // one graph per map, since kurviger, mapsforge graphs and geofabrik PBFs are interchangeable
    // sources for the same region; a graph serving several maps is contained only once
    private Set<GraphDescriptor> findMissingGraphDescriptors(List<MapDescriptor> mapDescriptors) {
        Set<GraphDescriptor> result = new LinkedHashSet<>();
        for (MapDescriptor mapDescriptor : mapDescriptors) {
            GraphDescriptor graphDescriptor = finder.getMissingGraphDescriptorForMap(mapDescriptor, this::isPresent);
            if (graphDescriptor != null)
                result.add(graphDescriptor);
        }
        return result;
    }

    private boolean isPresent(GraphDescriptor graphDescriptor) {
        return graphDescriptor.getLocalFile() != null || createFile(graphDescriptor.getRemoteFile()).exists();
    }

    // GraphHopper's routing data is downloaded per map region (see downloadRoutingData()), not
    // on a degree-tile grid, so there is no per-tile coverage to report here. Callers that need
    // GraphHopper coverage fall back to a per-map calculateRemainingDownloadSize() check instead
    // (see CoverageOverlayController#computeRoutingCoverageByMap()).
    public Map<BoundingBox, Boolean> getCoverageTiles(BoundingBox area) {
        return Collections.emptyMap();
    }

    // Geofabrik publishes the clip polygon of every extract next to it: europe/germany-latest.osm.pbf
    // has europe/germany.poly. Combined extracts have none, some polygons are empty, so a missing
    // or unusable polygon is a normal, silent case and the caller falls back to the bounding box.
    public Polygon getRoutingCoverage(MapDescriptor mapDescriptor, Runnable onAvailable) {
        if (finder == null)
            return null;

        List<Downloadable> downloadables = finder.getGraphDescriptorsForMap(mapDescriptor).stream()
                .map(GraphDescriptor::getRemoteFile)
                .filter(Objects::nonNull)
                .map(Downloadable.class::cast)
                .toList();
        // the best graph for the map may be missing while a neighbour that covers the map is present
        Downloadable downloadable = downloadables.stream()
                .filter(d -> createFile(d).exists())
                .findFirst().orElse(downloadables.isEmpty() ? null : downloadables.get(0));
        if (downloadable == null || !downloadable.getUri().endsWith(PBF_SUFFIX))
            return null;

        String uri = downloadable.getUri();
        Optional<Polygon> cached = polygons.get(uri);
        if (cached != null)
            return cached.orElse(null);

        // a download for this uri is already in flight: don't inspect the target file, since
        // downloadPolygon()'s queueForDownload/waitForCompletion may have created it before all
        // bytes are written, and reading it here would risk parsing a partial file
        if (polygonsRequested.contains(uri))
            return null;

        String polyUri = uri.substring(0, uri.length() - PBF_SUFFIX.length()) + POLY_SUFFIX;
        File file = new File(getDirectory(downloadable.getDataSource()), polyUri);
        if (file.isFile())
            return readPolygon(uri, file);

        if (polygonsRequested.add(uri)) {
            String url = getBaseUrl(downloadable.getDataSource()) + polyUri;
            polygonExecutor.execute(() -> downloadPolygon(uri, url, file, onAvailable));
        }
        return null;
    }

    private Polygon readPolygon(String uri, File file) {
        Polygon polygon = null;
        try (InputStream inputStream = new FileInputStream(file)) {
            polygon = PolyUtil.parse(inputStream);
        } catch (IOException e) {
            log.fine(format("Cannot read polygon %s: %s", file, e.getLocalizedMessage()));
        }
        if (polygon == null)
            log.fine(format("No usable polygon in %s, using bounding box", file));
        polygons.put(uri, Optional.ofNullable(polygon));
        return polygon;
    }

    private void downloadPolygon(String uri, String url, File file, Runnable onAvailable) {
        try {
            Download download = downloadManager.queueForDownload(getName() + " Coverage: " + uri, url, Action.Copy,
                    FileAndChecksum.forChecksums(file, null), null);
            downloadManager.waitForCompletion(singletonList(download));
        } catch (RuntimeException e) {
            log.fine(format("Cannot download polygon %s: %s", url, e.getLocalizedMessage()));
        }

        if (file.isFile())
            readPolygon(uri, file);
        else
            polygons.put(uri, Optional.empty());
        if (polygons.get(uri).isPresent() && onAvailable != null)
            onAvailable.run();
    }
}
