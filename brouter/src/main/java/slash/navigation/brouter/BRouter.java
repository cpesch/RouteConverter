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
package slash.navigation.brouter;

import btools.expressions.BExpressionMetaData;
import btools.mapaccess.PhysicalFile;
import btools.router.*;
import slash.common.type.CompactCalendar;
import slash.navigation.common.*;
import slash.navigation.datasources.DataSource;
import slash.navigation.datasources.Downloadable;
import slash.navigation.download.*;
import slash.navigation.routing.*;
import slash.navigation.routing.RoutingResult.Validity;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

import static java.io.File.separator;
import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static java.util.Arrays.asList;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;
import static slash.common.helpers.ExceptionHelper.getLocalizedMessage;
import static slash.common.io.Directories.ensureDirectory;
import static slash.common.io.Directories.getApplicationDirectory;
import static slash.common.io.Files.collectFiles;
import static slash.common.io.Files.removeExtension;
import static slash.common.io.Transfer.isEmpty;
import static slash.navigation.common.Bearing.calculateBearing;
import static slash.navigation.download.Checksum.createChecksum;
import static slash.navigation.routing.RoutingResult.Validity.Invalid;
import static slash.navigation.routing.RoutingResult.Validity.Timeout;
import static slash.navigation.routing.RoutingResult.Validity.Valid;
import static slash.navigation.routing.TravelRestrictions.NO_RESTRICTIONS;

/**
 * Encapsulates access to the BRouter.
 *
 * @author Christian Pesch
 */

public class BRouter extends BaseRoutingService {
    private static final Preferences preferences = Preferences.userNodeForPackage(BRouter.class);
    private static final Logger log = Logger.getLogger(BRouter.class.getName());
    private static final String DIRECTORY_PREFERENCE = "directory";
    private static final String PROFILES_BASE_URL_PREFERENCE = "profilesBaseUrl";
    private static final String SEGMENTS_BASE_URL_PREFERENCE = "segmentsBaseUrl";
    private static final String SEGMENTS_MAX_AGE_DAYS_PREFERENCE = "segmentsMaxAgeDays";
    private static final TravelMode CAR_ECO = new TravelMode("car-eco");
    public static final String DOT_BRF = ".brf";
    public static final String DOT_RD5 = ".rd5";
    private static final String LOOKUPS_DAT = "lookups.dat";

    private final DownloadManager downloadManager;
    private DataSource profiles, segments;

    public BRouter(DownloadManager downloadManager) {
        this.downloadManager = downloadManager;
    }

    public String getName() {
        return "BRouter";
    }

    public synchronized boolean isInitialized() {
        return getProfiles() != null && getSegments() != null;
    }

    private synchronized DataSource getProfiles() {
        return profiles;
    }

    private synchronized DataSource getSegments() {
        return segments;
    }

    public synchronized void setProfilesAndSegments(DataSource profiles, DataSource segments) {
        this.profiles = profiles;
        this.segments = segments;

        File segmentsDirectory = getSegmentsDirectory();
        if (segmentsDirectory != null) {
            File storageConfig = new File(segmentsDirectory, "storageconfig.txt");
            try {
                PrintWriter writer = new PrintWriter(storageConfig);
                writer.println("secondary_segment_dir=" + segmentsDirectory.getPath());
                writer.close();
            } catch (FileNotFoundException e) {
                log.severe(format("Error while writing storage config: %s", getLocalizedMessage(e)));
            }
        }

        refreshLookupsIfStale();
        removeOutdatedSegments();
    }

    /**
     * Blocks until a locally cached {@code lookups.dat} that no longer matches the latest expected
     * checksum has been re-downloaded. Must run before {@link #removeOutdatedSegments()}, which reads
     * the local file's embedded lookup version synchronously right afterwards: a stale {@code
     * lookups.dat} would otherwise make {@code removeOutdatedSegments()} misjudge already-current
     * segments as outdated and delete them, and the fixed-up version would only take effect after a
     * restart. Does nothing if the file is missing (nothing to compare against yet -- handled by the
     * regular, asynchronous {@link #downloadProfiles()} instead), the datasource has no matching entry,
     * or no download manager is available (e.g. in hermetic tests).
     */
    private void refreshLookupsIfStale() {
        if (downloadManager == null)
            return;

        File profilesDirectory = getProfilesDirectory();
        if (profilesDirectory == null)
            return;

        File lookups = new File(profilesDirectory, LOOKUPS_DAT);
        if (!lookups.exists())
            return;

        Downloadable downloadable = getProfiles().getDownloadable(LOOKUPS_DAT);
        if (downloadable == null)
            return;

        try {
            Checksum actual = createChecksum(lookups, true);
            if (actual == null || profileFileNeedsRefresh(actual.getSHA1(), actual.getContentLength(), downloadable.getChecksums())) {
                Download download = downloadProfile(downloadable);
                downloadManager.waitForCompletion(Collections.singletonList(download));
            }
        } catch (IOException e) {
            log.warning(format("Cannot calculate checksum for profile %s: %s", lookups, getLocalizedMessage(e)));
        }
    }

    /**
     * Reads the lookup version bundled with the BRouter library (from {@code lookups.dat}) and
     * removes any locally cached {@code .rd5} segment whose embedded lookup version is <em>older</em>.
     * Such segments predate a BRouter format bump and would otherwise make routing fail hard with
     * "lookup version mismatch (old rd5?)". Removed segments are re-downloaded on demand by the
     * regular routing path, so this method only deletes and never starts a download itself.
     * <p>
     * Segments that are <em>newer</em> than the local {@code lookups.dat} are deliberately kept: that
     * skew means {@code lookups.dat} itself is stale (the profiles datasource has not caught up with a
     * BRouter format bump yet, so {@link #refreshLookupsIfStale()} could not update it). Deleting them
     * would only trigger a re-download of the same newer version on the next routing request and again
     * on the next launch -- an endless re-download loop of large segment files. We log an actionable
     * hint instead and leave the segment in place.
     */
    void removeOutdatedSegments() {
        File profilesDirectory = getProfilesDirectory();
        if (profilesDirectory == null)
            return;

        File segmentsDirectory = getSegmentsDirectory();
        if (segmentsDirectory == null)
            return;

        File lookups = new File(profilesDirectory, LOOKUPS_DAT);
        if (!lookups.exists())
            return;

        int expectedVersion;
        try {
            BExpressionMetaData meta = new BExpressionMetaData();
            meta.readMetaData(lookups);
            expectedVersion = meta.lookupVersion;
        } catch (Exception e) {
            log.warning(format("Cannot read lookup version from %s: %s", lookups, getLocalizedMessage(e)));
            return;
        }

        for (File file : collectFiles(segmentsDirectory, DOT_RD5)) {
            int version;
            try {
                version = PhysicalFile.checkVersionIntegrity(file);
            } catch (Exception e) {
                log.warning(format("Cannot read lookup version from segment %s: %s", file, getLocalizedMessage(e)));
                continue;
            }
            if (version == expectedVersion)
                continue;

            if (version > expectedVersion) {
                log.warning(format("Keeping BRouter segment %s with newer lookup version %d than %s (%d): " +
                                "the profiles datasource is stale, deleting would only re-download the same version",
                        file, version, LOOKUPS_DAT, expectedVersion));
                continue;
            }

            log.warning(format("Removing outdated BRouter segment %s with lookup version %d (expected %d)", file, version, expectedVersion));
            if (!file.delete())
                log.warning(format("Cannot delete outdated BRouter segment %s", file));
        }
    }

    public boolean isDownload() {
        return true;
    }

    public List<TravelMode> getAvailableTravelModes() {
        List<TravelMode> result = new ArrayList<>();
        if (getProfiles() != null) {
            List<File> files = collectFiles(getProfilesDirectory(), DOT_BRF);
            for (File file : files) {
                result.add(new TravelMode(removeExtension(file.getName())));
            }
        }
        return result;
    }

    public TravelMode getPreferredTravelMode() {
        return CAR_ECO;
    }

    public TravelRestrictions getAvailableTravelRestrictions() {
        return NO_RESTRICTIONS;
    }

    public String getPath() {
        return preferences.get(DIRECTORY_PREFERENCE, "");
    }

    public void setPath(String path) {
        preferences.put(DIRECTORY_PREFERENCE, path);
    }

    private String getProfilesBaseUrl() {
        return preferences.get(PROFILES_BASE_URL_PREFERENCE, getProfiles().getBaseUrl());
    }

    private String getSegmentsBaseUrl() {
        return preferences.get(SEGMENTS_BASE_URL_PREFERENCE, getSegments().getBaseUrl());
    }

    private java.io.File getDirectory(DataSource dataSource) {
        if(dataSource == null)
            return null;

        String path = getPath() + separator + dataSource.getDirectory();
        if (isEmpty(path) || !new java.io.File(path).exists())
            path = getApplicationDirectory(dataSource.getDirectory()).getAbsolutePath();
        return ensureDirectory(path);
    }

    private java.io.File getProfilesDirectory() {
        return getDirectory(getProfiles());
    }

    private java.io.File createProfileFile(String key) {
        return new java.io.File(getProfilesDirectory(), key);
    }

    private java.io.File getSegmentsDirectory() {
        return getDirectory(getSegments());
    }

    private java.io.File createSegmentFile(String key) {
        return new java.io.File(getSegmentsDirectory(), key);
    }

    String createFileKey(double longitude, double latitude) {
        // code borrowed from NodesCache in BRouter
        int lonDegree = asLongitude(longitude) / 1000000;
        int latDegree = asLatitude(latitude) / 1000000;

        int lonMod5 = lonDegree % 5;
        int latMod5 = latDegree % 5;

        int lon = lonDegree - 180 - lonMod5;
        int lat = latDegree - 90 - latMod5;

        return format("%s%d_%s%d" + DOT_RD5,
                lon < 0 ? "W" : "E",
                lon < 0 ? -lon : lon,
                lat < 0 ? "S" : "N",
                lat < 0 ? -lat : lat);
    }

    Set<String> createFileKeys(double longitude, double latitude) {
        // logic borrowed from RoutingEngine#preloadPosition in BRouter
        Set<String> result = new HashSet<>();
        for (int latitudeStep = -1; latitudeStep <= 1; latitudeStep++) {
            for (int longitudeStep = -1; longitudeStep <= 1; longitudeStep++) {
                result.add(createFileKey(longitude + longitudeStep * 0.1, latitude + latitudeStep * 0.1));
            }
        }
        return result;
    }

    public RoutingResult getRouteBetween(NavigationPosition from, NavigationPosition to, TravelMode travelMode, TravelRestrictions travelRestrictions) {
        SecondCounter secondCounter = new SecondCounter() {
            protected void second(int second) {
                fireRouting(second);
            }
        };
        secondCounter.start();

        long start = currentTimeMillis();
        try {
            File profilesDirectory = getProfilesDirectory();
            if(profilesDirectory == null) {
                log.warning(format("Cannot route between %s and %s: no profiles directory found", from, to));
                return new RoutingResult(asList(from, to), new DistanceAndTime(calculateBearing(from.getLongitude(), from.getLatitude(), to.getLongitude(), to.getLatitude()).getDistance(), null), Invalid);
            }
            File segmentsDirectory = getSegmentsDirectory();
            if(segmentsDirectory == null) {
                log.warning(format("Cannot route between %s and %s: no segments directory found", from, to));
                return new RoutingResult(asList(from, to), new DistanceAndTime(calculateBearing(from.getLongitude(), from.getLatitude(), to.getLongitude(), to.getLatitude()).getDistance(), null), Invalid);
            }
            File profile = new File(profilesDirectory, travelMode.name() + ".brf");
            if (!profile.exists()) {
                profile = new File(profilesDirectory, getPreferredTravelMode().name() + ".brf");
                log.warning(format("Chosen travel mode %s has no profile file; routing with fallback travel mode %s instead", travelMode, getPreferredTravelMode()));
            }
            if (!profile.exists()) {
                List<TravelMode> availableTravelModes = getAvailableTravelModes();
                if (availableTravelModes.isEmpty()) {
                    log.warning(format("Cannot route between %s and %s: no travel modes found in %s", from, to, profilesDirectory));
                    return new RoutingResult(asList(from, to), new DistanceAndTime(calculateBearing(from.getLongitude(), from.getLatitude(), to.getLongitude(), to.getLatitude()).getDistance(), null), Invalid);
                }

                TravelMode firstTravelMode = availableTravelModes.get(0);
                profile = new File(profilesDirectory, firstTravelMode.name() + ".brf");
                log.warning(format("Failed to find profile for travel mode %s; using first travel mode %s", travelMode, firstTravelMode));
            }

            double bearing = Bearing.calculateBearing(from.getLongitude(), from.getLatitude(),
                    to.getLongitude(), to.getLatitude()).getDistance();
            long routingTimeout = (long) (10000L + bearing / 15.0);
            log.fine(format("Distance %f results to default routing timeout %d milliseconds", bearing, routingTimeout));

            RoutingContext routingContext = new RoutingContext();
            routingContext.localFunction = profile.getPath();

            RoutingEngine routingEngine = new RoutingEngine(null, null, segmentsDirectory, createWaypoints(from, to), routingContext);
            routingEngine.quite = true;
            try {
                routingEngine.doRun(preferences.getLong("routingTimeout", routingTimeout));
            } catch (RuntimeException e) {
                log.severe(format("Error while routing between %s and %s: %s", from, to, getLocalizedMessage(e)));
                return new RoutingResult(asList(from, to), new DistanceAndTime(bearing, null), validityOf(getLocalizedMessage(e)));
            }

            if (routingEngine.getErrorMessage() != null)
                log.severe(format("Error while routing between %s and %s: %s", from, to, routingEngine.getErrorMessage()));

            OsmTrack track = routingEngine.getFoundTrack();
            double distance = routingEngine.getDistance();
            Validity validity = validityOf(routingEngine.getErrorMessage());
            return new RoutingResult(asPositions(track), new DistanceAndTime(distance, getTime(track)), validity);
        } finally {
            secondCounter.stop();

            long end = currentTimeMillis();
            log.info("Routing from " + from + " to " + to + " took " + (end - start) + " milliseconds");
        }
    }

    static Validity validityOf(String errorMessage) {
        if (errorMessage == null)
            return Valid;
        if (errorMessage.contains(" timeout after "))
            return Timeout;
        return Invalid;
    }

    private static final double DUPLICATE_OFFSET = 0.0001;

    TravelMode getSnapTravelMode(TravelMode travelMode) {
        return travelMode != null ? travelMode : getPreferredTravelMode();
    }

    public NavigationPosition getSnapToRoadPosition(NavigationPosition position, TravelMode travelMode) {
        NavigationPosition duplicate = new SimpleNavigationPosition(position.getLongitude() + DUPLICATE_OFFSET, position.getLatitude() + DUPLICATE_OFFSET);
        // snap with the travel mode the user routes with: BRouter matches a waypoint to the nearest
        // way the profile allows, so snapping with the preferred car profile pulls a position off a
        // cycleway onto the adjacent road even though the route itself is calculated for bicycles
        RoutingResult result = getRouteBetween(position, duplicate, getSnapTravelMode(travelMode), NO_RESTRICTIONS);
        NavigationPosition snapPosition = result.validity().equals(Valid) && !result.positions().isEmpty() ? result.positions().get(0) : null;
        if (snapPosition != null) {
            double bearing = Bearing.calculateBearing(position.getLongitude(), position.getLatitude(),
                    snapPosition.getLongitude(), snapPosition.getLatitude()).getDistance();
            log.info(format("Found snapping position %s for %s with distance %s", snapPosition, position, bearing));
            if (bearing < 100.0)
                return snapPosition;
        }
        return null;
    }

    private long getTime(OsmTrack track) {
        float s = track.nodes.size() < 2 ? 0 : track.nodes.get(track.nodes.size() - 1).getTime() - track.nodes.get(0).getTime();
        return (long)((s + 0.5) * 1000);
    }

    List<OsmNodeNamed> createWaypoints(NavigationPosition from, NavigationPosition to) {
        List<OsmNodeNamed> result = new ArrayList<>();
        result.add(asOsmNodeNamed(from.getDescription(), from.getLongitude(), from.getLatitude()));
        result.add(asOsmNodeNamed(to.getDescription(), to.getLongitude(), to.getLatitude()));
        return result;
    }

    private OsmNodeNamed asOsmNodeNamed(String name, Double toLongitude, Double toLatitude) {
        OsmNodeNamed result = new OsmNodeNamed();
        // a freshly added position may not have a description yet (reverse geocoding still
        // pending); BRouter's RoutingEngine requires a non-null name (e.g. startWp.name.startsWith(...))
        result.name = name != null ? name : "";
        result.ilon = asLongitude(toLongitude);
        result.ilat = asLatitude(toLatitude);
        return result;
    }

    int asLongitude(Double longitude) {
        return longitude != null ? (int) ((longitude + 180.0) * 1000000.0 + 0.5) : 0;
    }

    int asLatitude(Double latitude) {
        return latitude != null ? (int) ((latitude + 90.0) * 1000000.0 + 0.5) : 0;
    }

    private List<NavigationPosition> asPositions(OsmTrack track) {
        List<NavigationPosition> result = new ArrayList<>();
        for (OsmPathElement element : track.nodes) {
            result.add(new SimpleNavigationPosition(asLongitude(element.getILon()), asLatitude(element.getILat()), element.getElev(), null));
        }
        return result;
    }

    double asLongitude(int longitude) {
        return (longitude / 1000000.0) - 180.0;
    }

    double asLatitude(int latitude) {
        return (latitude / 1000000.0) - 90.0;
    }


    public long calculateRemainingDownloadSize(List<MapDescriptor> mapDescriptors) {
        // Segments stay null until the data source catalog has loaded; MapsDialog.updateLabel
        // can ask for a selected map's download size before that has happened.
        if (getSegments() == null)
            return 0L;

        Collection<Downloadable> downloadables = getDownloadablesFor(mapDescriptors.stream()
                .map(MapDescriptor::getBoundingBox)
                .collect(Collectors.toList())
        );
        long notExists = 0L;
        for (Downloadable downloadable : downloadables) {
            Long contentLength = downloadable.getLatestChecksum().getContentLength();
            if (contentLength == null)
                continue;

            java.io.File file = createSegmentFile(downloadable.getUri());
            if (!file.exists())
                notExists += contentLength;
        }
        return notExists;
    }

    public Map<BoundingBox, Boolean> getCoverageTiles(BoundingBox area) {
        if (getSegments() == null)
            return new HashMap<>();

        Map<BoundingBox, Boolean> result = new HashMap<>();
        forEachTileInBoundingBox(area, (longitude, latitude, tileBoundingBox) -> {
            String key = createFileKey(longitude, latitude);
            Downloadable downloadable = getSegments().getDownloadable(key);
            boolean covered = downloadable != null && createSegmentFile(downloadable.getUri()).exists();
            result.put(tileBoundingBox, covered);
        });
        return result;
    }

    private Collection<Downloadable> getDownloadablesFor(BoundingBox boundingBox) {
        Collection<Downloadable> result = new HashSet<>();
        forEachTileInBoundingBox(boundingBox, (longitude, latitude, tileBoundingBox) -> {
            String key = createFileKey(longitude, latitude);
            Downloadable downloadable = getSegments().getDownloadable(key);
            if (downloadable != null)
                result.add(downloadable);
        });
        return result;
    }

    /**
     * Iterates over 1°×1° tiles within a bounding box and calls the consumer for each tile.
     * Shared helper used by getDownloadablesFor and getCoverageTiles.
     */
    private void forEachTileInBoundingBox(BoundingBox boundingBox, TileConsumer consumer) {
        double longitude = boundingBox.southWest().getLongitude();
        while (longitude < boundingBox.northEast().getLongitude()) {

            double latitude = boundingBox.southWest().getLatitude();
            while (latitude < boundingBox.northEast().getLatitude()) {
                double west = longitude;
                double east = Math.min(longitude + 1.0, boundingBox.northEast().getLongitude());
                double south = latitude;
                double north = Math.min(latitude + 1.0, boundingBox.northEast().getLatitude());
                BoundingBox tileBoundingBox = new BoundingBox(east, north, west, south);
                consumer.accept(longitude, latitude, tileBoundingBox);
                latitude += 1.0;
            }

            longitude += 1.0;
        }
    }

    @FunctionalInterface
    private interface TileConsumer {
        void accept(double longitude, double latitude, BoundingBox tileBoundingBox);
    }

    private Collection<Downloadable> getDownloadablesFor(List<BoundingBox> boundingBoxes) {
        // A map without a bounding box (MapDescriptor.getBoundingBox() == null) covers no
        // routing tiles. Unfiltered it threw a NullPointerException in
        // forEachTileInBoundingBox from MapsDialog.updateLabel on the Swing thread:
        // ~190 crash reports a week from 3.6/3.7 (crash telemetry, 2026-10).
        return boundingBoxes.stream()
                .filter(Objects::nonNull)
                .flatMap(boundingBox -> getDownloadablesFor(boundingBox).stream())
                .collect(toSet());
    }

    private Download downloadSegment(Downloadable downloadable) {
        String uri = downloadable.getUri();
        String url = getSegmentsBaseUrl() + uri;
        return downloadManager.queueForDownload(getName() + " Routing Segment: " + uri, url, Action.valueOf(getSegments().getAction()),
                FileAndChecksum.forChecksums(createSegmentFile(downloadable.getUri()), downloadable.getChecksums()), null);
    }

    public void downloadRoutingData(List<MapDescriptor> mapDescriptors) {
        if (getSegments() == null)
            return;

        Collection<Downloadable> downloadables = getDownloadablesFor(mapDescriptors.stream()
                .map(MapDescriptor::getBoundingBox)
                .collect(toList())
        );
        for (Downloadable downloadable : downloadables) {
            downloadSegment(downloadable);
        }
    }

    private void downloadAndWait(Collection<Downloadable> segments) {
        Collection<Download> downloads = new HashSet<>();
        for (Downloadable downloadable : segments)
            downloads.add(downloadSegment(downloadable));

        if (!downloads.isEmpty())
            downloadManager.waitForCompletion(downloads);
    }

    private Collection<Downloadable> collectDownloadables(Collection<String> uris) {
        Collection<Downloadable> result = new HashSet<>();

        for (String key : uris) {
            Downloadable downloadable = getSegments().getDownloadable(key);
            if (downloadable == null) {
                log.warning(format("Cannot find downloadable for segment %s", key));
                continue;
            }
            result.add(downloadable);
        }
        return result;
    }

    private List<Checksum> collectLocalChecksums(Collection<Downloadable> segments) {
        List<Checksum> result = new ArrayList<>();
        for (Downloadable downloadable : segments) {
            File file = createSegmentFile(downloadable.getUri());
            Checksum fileChecksum = null;
            try {
                fileChecksum = createChecksum(file, false);
            } catch (IOException e) {
                log.warning(format("Cannot calculate checksum for %s: %s", file, e.getLocalizedMessage()));
            }
            result.add(fileChecksum);
        }
        return result;
    }

    /**
     * Returns the oldest of {@code localChecksums} if all of them are present, have a known
     * {@link Checksum#getLastModified()} and fall on the same day; {@code null} otherwise (a missing
     * file, an unreadable checksum or tiles spanning more than one day each force a download, same as
     * before this check existed).
     */
    private static Checksum oldestIfConsistent(List<Checksum> localChecksums) {
        Checksum reference = null;
        Checksum oldest = null;

        for (Checksum checksum : localChecksums) {
            if (checksum == null || checksum.getLastModified() == null)
                return null;

            if (reference == null)
                reference = checksum;
            else if (!checksum.sameDay(reference))
                return null;

            if (oldest == null || checksum.getLastModified().before(oldest.getLastModified()))
                oldest = checksum;
        }
        return oldest;
    }

    private static boolean isOlderThan(Checksum checksum, CompactCalendar now, int maxAgeDays) {
        long ageMillis = now.getTimeInMillis() - checksum.getLastModified().getTimeInMillis();
        return ageMillis > maxAgeDays * 24L * 60 * 60 * 1000;
    }

    /**
     * Decides whether {@code localChecksums} (one per requested segment, {@code null} for a missing
     * or unreadable file) must be (re-)downloaded: a missing/unreadable file or a missing
     * last-modified timestamp always forces a download, as does the existing rule that all segments
     * must be from the same day. On top of that, segments older than {@code maxAgeDays} (measured
     * from the oldest segment's last-modified timestamp to {@code now}) are considered stale and must
     * be refreshed, e.g. because the underlying OSM data changed (road closures/reopenings, #423).
     * {@code maxAgeDays <= 0} disables that age rule.
     */
    static boolean segmentsRequireDownload(List<Checksum> localChecksums, CompactCalendar now, int maxAgeDays) {
        if (localChecksums.isEmpty())
            return false;

        Checksum oldest = oldestIfConsistent(localChecksums);
        if (oldest == null)
            return true;

        return maxAgeDays > 0 && isOlderThan(oldest, now, maxAgeDays);
    }

    public DownloadFuture downloadRoutingDataFor(String mapIdentifier, List<LongitudeAndLatitude> longitudeAndLatitudes) {
        if (!isInitialized()) {
            return new DownloadFutureImpl(Collections.emptySet());
        }
        Collection<String> uris = new HashSet<>();

        for (LongitudeAndLatitude longitudeAndLatitude : longitudeAndLatitudes) {
            uris.addAll(createFileKeys(longitudeAndLatitude.longitude(), longitudeAndLatitude.latitude()));
        }

        Collection<Downloadable> segments = collectDownloadables(uris);
        List<Checksum> localChecksums = collectLocalChecksums(segments);
        int maxAgeDays = preferences.getInt(SEGMENTS_MAX_AGE_DAYS_PREFERENCE, 7);
        CompactCalendar now = CompactCalendar.now();

        if (segmentsRequireDownload(localChecksums, now, maxAgeDays)) {
            Checksum oldest = oldestIfConsistent(localChecksums);
            if (oldest != null && maxAgeDays > 0 && isOlderThan(oldest, now, maxAgeDays))
                log.info(format("Refreshing BRouter segments older than %d days: %s", maxAgeDays, uris));
        } else {
            segments = new HashSet<>();
        }
        return new DownloadFutureImpl(segments);
    }

    private class DownloadFutureImpl implements DownloadFuture {
        private final Collection<Downloadable> segments;

        public DownloadFutureImpl(Collection<Downloadable> segments) {
            this.segments = segments;
        }

        public boolean isRequiresDownload() {
            return !segments.isEmpty();
        }

        public void download() {
            fireDownloading();
            downloadAndWait(segments);
            segments.clear();
        }

        public boolean isRequiresProcessing() {
            return false;
        }

        public void process() {
        }
    }


    private Download downloadProfile(Downloadable downloadable) {
        String uri = downloadable.getUri();
        String url = getProfilesBaseUrl() + uri;
        return downloadManager.queueForDownload(getName() + " Routing Profile: " + uri, url, Action.valueOf(getProfiles().getAction()),
                FileAndChecksum.forChecksums(createProfileFile(downloadable.getUri()), downloadable.getChecksums()), null);
    }

    /**
     * Returns {@code true} if a local profile file with the given actual SHA-1 and content length
     * must be re-downloaded because it does not match the latest expected checksum (by
     * {@link Checksum#getLastModified()}) among {@code expectedChecksums}. Returns {@code false}
     * when {@code expectedChecksums} is null/empty (undecidable -- keep the existing file).
     */
    static boolean profileFileNeedsRefresh(String localSha1, Long localContentLength, List<Checksum> expectedChecksums) {
        if (expectedChecksums == null || expectedChecksums.isEmpty())
            return false;

        Checksum latest = Checksum.getLatestChecksum(expectedChecksums);
        if (latest == null)
            return false;

        return !Objects.equals(localSha1, latest.getSHA1()) || !Objects.equals(localContentLength, latest.getContentLength());
    }

    public void downloadProfiles() {
        if (isInitialized()) {
            for (Downloadable downloadable : getProfiles().getFiles()) {
                File file = createProfileFile(downloadable.getUri());
                if (!file.exists()) {
                    downloadProfile(downloadable);
                    continue;
                }

                try {
                    Checksum actual = createChecksum(file, true);
                    if (actual != null && profileFileNeedsRefresh(actual.getSHA1(), actual.getContentLength(), downloadable.getChecksums()))
                        downloadProfile(downloadable);
                } catch (IOException e) {
                    log.warning(format("Cannot calculate checksum for profile %s: %s", file, getLocalizedMessage(e)));
                }
            }
        }
    }
}
