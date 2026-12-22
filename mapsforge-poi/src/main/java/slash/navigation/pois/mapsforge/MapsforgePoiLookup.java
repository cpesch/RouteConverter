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
package slash.navigation.pois.mapsforge;

import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.Tag;
import org.sqlite.Function;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.MapDescriptor;
import slash.navigation.common.NavigationPosition;
import slash.navigation.datasources.DataSource;
import slash.navigation.datasources.DataSourceManager;
import slash.navigation.datasources.Downloadable;
import slash.navigation.download.Download;
import slash.navigation.geocoding.CategorizedNavigationPosition;

import java.io.File;
import java.io.IOException;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import static java.lang.Math.min;
import static java.lang.String.format;
import static java.util.Collections.emptyList;
import static java.util.stream.Collectors.joining;
import static java.util.Collections.singletonList;
import static slash.common.io.Directories.getApplicationDirectory;
import static slash.common.io.Files.collectFiles;
import static slash.common.io.Files.getExtension;
import static slash.common.io.Files.removeExtension;
import static slash.navigation.common.RegionMatcher.*;
import static slash.navigation.pois.mapsforge.MapsforgeGeocodingHelper.*;
import static slash.navigation.pois.mapsforge.MapsforgeTagMatcher.*;

/**
 * Finds Mapsforge POI database files and searches them.
 * <p>
 * Supports both the v3 POI schema (plain {@code poi_index} table, {@code LIKE} text search) and the
 * v4 schema introduced in mapsforge 0.29 ({@code poi_index} as an R-Tree, {@code poi_data_fts} FTS5
 * full-text index). The schema version is read per file from its {@code metadata} table.
 *
 * @author Christian Pesch
 */
public class MapsforgePoiLookup {
    private static final Logger log = Logger.getLogger(MapsforgePoiLookup.class.getName());

    static final int MAX_RESULTS = 50;
    static final int MAX_DATABASE_ROWS = 2000;
    static final int REVERSE_LOOKUP_RADIUS_METERS = 1000;
    static final String DOT_POI = ".poi";
    private static final String OPENANDROMAPS_POI_PREFIX = "mapsforge/";
    private static final String OPENANDROMAPS_POI_SUFFIX = ".Poi.zip";

    private static final String SELECT_COLUMNS_V4 =
            "SELECT poi_index.id, (poi_index.minLat + poi_index.maxLat) / 2 lat, " +
                    "(poi_index.minLon + poi_index.maxLon) / 2 lon, poi_data.data, " +
                    "group_concat(poi_categories.name, '\r') categories ";

    // Q1: text match, driven from the FTS5 index. poi_data_fts must stay the first table in the
    // FROM clause so SQLite scans the FTS index and probes the R-Tree by rowid, instead of walking
    // every row in the bounding box and evaluating MATCH per row.
    static final String Q1_FTS_SQL = SELECT_COLUMNS_V4 +
            "FROM poi_data_fts " +
            "JOIN poi_index ON poi_index.id = poi_data_fts.rowid " +
            "JOIN poi_data ON poi_index.id = poi_data.id " +
            "LEFT JOIN poi_category_map ON poi_index.id = poi_category_map.id " +
            "LEFT JOIN poi_categories ON poi_category_map.category = poi_categories.id " +
            "WHERE poi_data_fts MATCH ? " +
            "AND poi_index.minLat <= ? AND poi_index.minLon <= ? AND poi_index.maxLat >= ? AND poi_index.maxLon >= ? " +
            "GROUP BY poi_index.id, poi_data.data " +
            "LIMIT ?";

    // Q1 for a trigram index: the files of the mapsforge POI writer create poi_data_fts with
    // tokenize='trigram' and detail='none', which rejects every MATCH on a word of more than three
    // characters ("phrase queries are not supported"). Such an index serves LIKE instead, infix
    // matches included, for patterns with at least three characters and scans otherwise.
    static final String Q1_TRIGRAM_SQL = SELECT_COLUMNS_V4 +
            "FROM poi_data_fts " +
            "JOIN poi_index ON poi_index.id = poi_data_fts.rowid " +
            "JOIN poi_data ON poi_index.id = poi_data.id " +
            "LEFT JOIN poi_category_map ON poi_index.id = poi_category_map.id " +
            "LEFT JOIN poi_categories ON poi_category_map.category = poi_categories.id " +
            "WHERE poi_data_fts.data LIKE ? " +
            "AND poi_index.minLat <= ? AND poi_index.minLon <= ? AND poi_index.maxLat >= ? AND poi_index.maxLon >= ? " +
            "GROUP BY poi_index.id, poi_data.data " +
            "LIMIT ?";

    // Q1 fallback: FTS5 only matches token prefixes, so an infix query (e.g. "stelle" in "Tankstelle")
    // needs a plain LIKE scan of poi_data.
    private static final String Q1_LIKE_SQL = SELECT_COLUMNS_V4 +
            "FROM poi_index " +
            "JOIN poi_data ON poi_index.id = poi_data.id " +
            "LEFT JOIN poi_category_map ON poi_index.id = poi_category_map.id " +
            "LEFT JOIN poi_categories ON poi_category_map.category = poi_categories.id " +
            "WHERE lower(poi_data.data) LIKE ? " +
            "AND poi_index.minLat <= ? AND poi_index.minLon <= ? AND poi_index.maxLat >= ? AND poi_index.maxLon >= ? " +
            "GROUP BY poi_index.id, poi_data.data " +
            "LIMIT ?";

    // Q2: category-name match. A separate query from Q1 because FTS5 MATCH cannot appear inside an
    // OR expression. The membership subquery (rather than filtering the join) keeps group_concat
    // returning each POI's complete category list, matching what Q1 returns for the same POI.
    private static final String Q2_CATEGORY_SQL = SELECT_COLUMNS_V4 +
            "FROM poi_index " +
            "JOIN poi_data ON poi_index.id = poi_data.id " +
            "LEFT JOIN poi_category_map ON poi_index.id = poi_category_map.id " +
            "LEFT JOIN poi_categories ON poi_category_map.category = poi_categories.id " +
            "WHERE poi_index.id IN (SELECT id FROM poi_category_map " +
            "WHERE category IN (SELECT id FROM poi_categories WHERE lower(name) LIKE ?)) " +
            "AND poi_index.minLat <= ? AND poi_index.minLon <= ? AND poi_index.maxLat >= ? AND poi_index.maxLon >= ? " +
            "GROUP BY poi_index.id, poi_data.data " +
            "LIMIT ?";

    // Q3: bounding-box only, used for reverse geocoding where no text/category query is required.
    private static final String Q3_BBOX_SQL = SELECT_COLUMNS_V4 +
            "FROM poi_index " +
            "JOIN poi_data ON poi_index.id = poi_data.id " +
            "LEFT JOIN poi_category_map ON poi_index.id = poi_category_map.id " +
            "LEFT JOIN poi_categories ON poi_category_map.category = poi_categories.id " +
            "WHERE poi_index.minLat <= ? AND poi_index.minLon <= ? AND poi_index.maxLat >= ? AND poi_index.maxLon >= ? " +
            "GROUP BY poi_index.id, poi_data.data " +
            "LIMIT ?";

    // Q4: category match for the POI overlay, nearest to the viewport center first. The category ids
    // are inlined (they are numbers read from the database itself) since a selected top-level
    // category can expand to hundreds of ids, more than SQLite allows as bind parameters in old
    // versions. The membership subquery keeps group_concat returning all categories, as in Q2.
    private static final String Q4_CATEGORY_IDS_SQL_V4 = SELECT_COLUMNS_V4 +
            "FROM poi_index " +
            "JOIN poi_data ON poi_index.id = poi_data.id " +
            "LEFT JOIN poi_category_map ON poi_index.id = poi_category_map.id " +
            "LEFT JOIN poi_categories ON poi_category_map.category = poi_categories.id " +
            "WHERE poi_index.id IN (SELECT id FROM poi_category_map WHERE category IN (%s)) " +
            "AND poi_index.minLat <= ? AND poi_index.minLon <= ? AND poi_index.maxLat >= ? AND poi_index.maxLon >= ? " +
            "GROUP BY poi_index.id, poi_data.data " +
            "ORDER BY ((poi_index.minLat + poi_index.maxLat) / 2 - ?) * ((poi_index.minLat + poi_index.maxLat) / 2 - ?) + " +
            "((poi_index.minLon + poi_index.maxLon) / 2 - ?) * ((poi_index.minLon + poi_index.maxLon) / 2 - ?) * ? " +
            "LIMIT ?";

    private static final String Q4_CATEGORY_IDS_SQL_V3 =
            "SELECT poi_index.id, poi_index.lat, poi_index.lon, poi_data.data, " +
                    "group_concat(poi_categories.name, '\r') categories " +
                    "FROM poi_index JOIN poi_data ON poi_index.id = poi_data.id " +
                    "LEFT JOIN poi_category_map ON poi_index.id = poi_category_map.id " +
                    "LEFT JOIN poi_categories ON poi_category_map.category = poi_categories.id " +
                    "WHERE poi_index.id IN (SELECT id FROM poi_category_map WHERE category IN (%s)) " +
                    "AND poi_index.lat <= ? AND poi_index.lon <= ? AND poi_index.lat >= ? AND poi_index.lon >= ? " +
                    "GROUP BY poi_index.id, poi_index.lat, poi_index.lon, poi_data.data " +
                    "ORDER BY (poi_index.lat - ?) * (poi_index.lat - ?) + (poi_index.lon - ?) * (poi_index.lon - ?) * ? " +
                    "LIMIT ?";

    // Datasource ids known to serve the v4 schema; every id not listed here defaults to version 3.
    private static final Map<String, Integer> DATASOURCE_SPEC_VERSIONS = Map.of("mapsforge-pois-4", 4);
    private static final int DEFAULT_SPEC_VERSION = 3;

    private final DataSourceManager dataSourceManager;
    private final Map<File, CachedBoundsAndVersion> boundsAndVersionCache = new ConcurrentHashMap<>();

    public MapsforgePoiLookup(DataSourceManager dataSourceManager) {
        this.dataSourceManager = dataSourceManager;
    }

    public long calculateRemainingDownloadSize(List<MapDescriptor> mapDescriptors) {
        long size = 0L;
        for (slash.navigation.datasources.File file : findRemotePoiFiles(mapDescriptors)) {
            Long contentLength = file.getLatestChecksum() != null ? file.getLatestChecksum().getContentLength() : null;
            if (contentLength != null)
                size += contentLength;
        }
        return size;
    }

    public void downloadPoiData(List<MapDescriptor> mapDescriptors) {
        for (slash.navigation.datasources.File file : findRemotePoiFiles(mapDescriptors))
            dataSourceManager.queueForDownload(file.getDataSource(), file);
    }

    // Bounding boxes of POI catalog entries already downloaded locally, for map-coverage display.
    // calculateRemainingDownloadSize() is not usable for this: it answers for maps, not for an area,
    // and 0 also means that nothing is published. Deliberately NOT collectLocalPoiDescriptors() either: that walks every POI directory
    // on disk and opens a SQLite connection per file to read its embedded bounds -- fine for a
    // one-off file lookup, far too expensive to run on every coverage refresh (it froze the EDT).
    // This scans the catalog (already loaded in memory) once and does a plain File#exists() check.
    public List<BoundingBox> findLocalPoiCoverage(BoundingBox viewport) {
        List<BoundingBox> result = new ArrayList<>();
        for (DataSource dataSource : dataSourceManager.getDataSourceService().getDataSources()) {
            for (slash.navigation.datasources.File file : dataSource.getFiles()) {
                if (isOpenandromapsPoiFile(file.getUri())) {
                    // the catalog knows no bounding boxes for them, those of the few extracted files are cached
                    for (File extracted : findExtractedPoiFiles(file)) {
                        BoundingBox extractedBounds = readBounds(extracted);
                        if (extractedBounds != null && viewport.intersect(extractedBounds) != null)
                            result.add(extractedBounds);
                    }
                    continue;
                }
                if (!DOT_POI.equals(getExtension(file.getUri())))
                    continue;
                BoundingBox fileBounds = file.getBoundingBox();
                if (fileBounds == null || viewport.intersect(fileBounds) == null)
                    continue;
                if (createFile(file).exists())
                    result.add(fileBounds);
            }
        }
        return result;
    }

    /**
     * Whether there is POI data to download; its size may be unknown and thus missing in
     * {@link #calculateRemainingDownloadSize(List)}.
     */
    public boolean hasRemainingDownload(List<MapDescriptor> mapDescriptors) {
        return !findRemotePoiFiles(mapDescriptors).isEmpty();
    }

    // one file per map: v3 and v4 files and those of different providers are interchangeable
    // sources for the same region
    private Set<slash.navigation.datasources.File> findRemotePoiFiles(List<MapDescriptor> mapDescriptors) {
        Set<slash.navigation.datasources.File> result = new LinkedHashSet<>();
        for (MapDescriptor mapDescriptor : mapDescriptors) {
            List<slash.navigation.datasources.File> alternatives = findRemotePoiFiles(mapDescriptor);
            if (!alternatives.isEmpty() && alternatives.stream().noneMatch(this::existsPoiFile))
                result.add(alternatives.get(0));
        }
        return result;
    }

    // a file for the region of the map wins over any file that merely covers the map, like the
    // one of Norway covers the Faroe Islands
    private List<slash.navigation.datasources.File> findRemotePoiFiles(MapDescriptor mapDescriptor) {
        List<slash.navigation.datasources.File> forRegion = new ArrayList<>();
        List<slash.navigation.datasources.File> covering = new ArrayList<>();
        for (DataSource dataSource : dataSourceManager.getDataSourceService().getDataSources()) {
            for (slash.navigation.datasources.File file : dataSource.getFiles()) {
                if (!isPoiFile(file.getUri()))
                    continue;
                if (isSameRegion(mapDescriptor, file.getUri(), file.getBoundingBox()))
                    forRegion.add(file);
                else if (isCovering(mapDescriptor, file.getBoundingBox()))
                    covering.add(file);
            }
        }

        Comparator<slash.navigation.datasources.File> latestSpecVersionFirst = Comparator.comparingInt(file -> -getSpecVersion(file.getDataSource()));
        if (!forRegion.isEmpty()) {
            // prefer the provider of the map, which cuts and spells the region like the map
            forRegion.sort(Comparator.comparing((slash.navigation.datasources.File file) -> !isSpelledLike(mapDescriptor, file))
                    .thenComparing(latestSpecVersionFirst));
            return forRegion;
        }

        int bestOverlap = covering.stream().mapToInt(file -> getOverlap(mapDescriptor, file.getBoundingBox())).max().orElse(0);
        return covering.stream()
                .filter(file -> getOverlap(mapDescriptor, file.getBoundingBox()) == bestOverlap)
                .sorted(latestSpecVersionFirst)
                .toList();
    }

    private static int getSpecVersion(DataSource dataSource) {
        return DATASOURCE_SPEC_VERSIONS.getOrDefault(dataSource.getId(), DEFAULT_SPEC_VERSION);
    }

    // Openandromaps zips its POI files; locus_only and mapsforge_old hold formats for other programs
    private static boolean isPoiFile(String uri) {
        return DOT_POI.equals(getExtension(uri)) || isOpenandromapsPoiFile(uri);
    }

    private static boolean isOpenandromapsPoiFile(String uri) {
        return uri.startsWith(OPENANDROMAPS_POI_PREFIX) && uri.endsWith(OPENANDROMAPS_POI_SUFFIX);
    }

    private static boolean isSpelledLike(MapDescriptor mapDescriptor, slash.navigation.datasources.File file) {
        return removeExtension(mapDescriptor.getIdentifier()).endsWith(getRegionName(file.getUri()));
    }

    // Iceland for mapsforge/europe/Iceland.Poi.zip
    private static String getRegionName(String uri) {
        String name = uri.substring(uri.lastIndexOf('/') + 1);
        return name.substring(0, name.indexOf('.'));
    }

    private boolean existsPoiFile(slash.navigation.datasources.File file) {
        return isOpenandromapsPoiFile(file.getUri()) ? !findExtractedPoiFiles(file).isEmpty() : createFile(file).exists();
    }

    // Iceland.Poi.zip is extracted to Iceland_oam.osm.poi in the same directory
    private List<File> findExtractedPoiFiles(slash.navigation.datasources.File file) {
        String prefix = getRegionName(file.getUri()) + "_";
        File[] extracted = createFile(file).getParentFile().listFiles((directory, name) -> name.startsWith(prefix) && name.endsWith(DOT_POI));
        return extracted != null ? List.of(extracted) : List.of();
    }

    PoiFile findPoiFile(BoundingBox mapBoundingBox) {
        List<PoiDescriptor> descriptors = findPoiDescriptors(mapBoundingBox);
        return descriptors.isEmpty() ? null : resolve(descriptors.get(0));
    }

    /**
     * Finds the POI file for a map viewport: unlike {@link #findPoiFile(BoundingBox)} for a whole
     * map, a file that only touches the edge of the viewport must not win over the one covering
     * its center just because it is smaller. Without {@code download} only local files are used:
     * the overlay calls this on every pan and must never start downloading regions on its own.
     */
    PoiFile findPoiFile(BoundingBox viewport, boolean download) {
        List<PoiDescriptor> descriptors = download ? findPoiDescriptors(viewport) : collectLocalPoiDescriptors(viewport);
        if (descriptors.isEmpty())
            return null;

        NavigationPosition center = viewport.getCenter();
        descriptors.sort(Comparator.comparing((PoiDescriptor d) -> d.boundingBox() == null || !d.boundingBox().contains(center))
                .thenComparing(descriptorPreference()));
        return resolve(descriptors.get(0));
    }

    private PoiFile resolve(PoiDescriptor descriptor) {
        if (descriptor.localFile() != null)
            return new PoiFile(descriptor.localFile(), descriptor.dataSourceName());

        if (descriptor.remoteFile() == null)
            return null;

        Download download = dataSourceManager.queueForDownload(descriptor.remoteFile().getDataSource(), descriptor.remoteFile());
        dataSourceManager.getDownloadManager().waitForCompletion(singletonList(download));
        File file = createFile(descriptor.remoteFile());
        return file.exists() ? new PoiFile(file, descriptor.dataSourceName()) : null;
    }

    private List<PoiDescriptor> findPoiDescriptors(BoundingBox bounds) {
        List<PoiDescriptor> descriptors = new ArrayList<>(collectLocalPoiDescriptors(bounds));
        for (DataSource dataSource : dataSourceManager.getDataSourceService().getDataSources()) {
            for (slash.navigation.datasources.File file : dataSource.getFiles()) {
                if (DOT_POI.equals(getExtension(file.getUri())) && matches(file.getBoundingBox(), bounds))
                    descriptors.add(new PoiDescriptor(null, file, file.getBoundingBox(),
                            getSpecVersion(dataSource), dataSource.getName()));
            }
        }
        descriptors.sort(descriptorPreference());
        return descriptors;
    }

    static Comparator<PoiDescriptor> descriptorPreference() {
        return (d1, d2) -> {
            if (d1.boundingBox() == null && d2.boundingBox() != null)
                return 1;
            if (d1.boundingBox() != null && d2.boundingBox() == null)
                return -1;
            if (d1.boundingBox() != null) {
                int bySize = Double.compare(d1.boundingBox().getSquareSize(), d2.boundingBox().getSquareSize());
                if (bySize != 0)
                    return bySize;
            }
            int byVersion = Integer.compare(d2.specVersion(), d1.specVersion());
            if (byVersion != 0)
                return byVersion;
            if (d1.localFile() != null && d2.localFile() == null)
                return -1;
            if (d1.localFile() == null && d2.localFile() != null)
                return 1;
            return 0;
        };
    }

    private List<PoiDescriptor> collectLocalPoiDescriptors(BoundingBox bounds) {
        List<PoiDescriptor> result = new ArrayList<>();
        Set<File> files = new LinkedHashSet<>();
        for (DataSource dataSource : dataSourceManager.getDataSourceService().getDataSources()) {
            for (File file : collectFiles(getApplicationDirectory(dataSource.getDirectory()), DOT_POI)) {
                BoundsAndVersion boundsAndVersion = readBoundsAndVersion(file);
                if (matches(boundsAndVersion.bounds(), bounds))
                    result.add(new PoiDescriptor(file, null, boundsAndVersion.bounds(), boundsAndVersion.specVersion(), dataSource.getName()));
                files.add(file);
            }
        }
        for (File file : collectFiles(getApplicationDirectory("maps"), DOT_POI)) {
            if (files.contains(file))
                continue;
            BoundsAndVersion boundsAndVersion = readBoundsAndVersion(file);
            if (matches(boundsAndVersion.bounds(), bounds))
                result.add(new PoiDescriptor(file, null, boundsAndVersion.bounds(), boundsAndVersion.specVersion(), file.getName()));
        }
        return new ArrayList<>(result);
    }


    private File createFile(Downloadable downloadable) {
        return new File(getApplicationDirectory(downloadable.getDataSource().getDirectory()), downloadable.getUri());
    }

    private boolean matches(BoundingBox fileBounds, BoundingBox queryBounds) {
        if (fileBounds == null)
            return false;
        if (queryBounds == null)
            return true;
        return fileBounds.intersect(queryBounds) != null || fileBounds.contains(queryBounds.getCenter()) || queryBounds.contains(fileBounds.getCenter());
    }

    BoundingBox readBounds(File file) {
        return readBoundsAndVersion(file).bounds();
    }

    // collectLocalPoiDescriptors() reads the bounds of every local POI file, and the POI overlay
    // runs it on every pan: cache them per file as long as the file is unchanged
    private BoundsAndVersion readBoundsAndVersion(File file) {
        CachedBoundsAndVersion cached = boundsAndVersionCache.get(file);
        if (cached != null && cached.lastModified() == file.lastModified() && cached.length() == file.length())
            return cached.boundsAndVersion();

        BoundsAndVersion boundsAndVersion = readBoundsAndVersionFromFile(file);
        boundsAndVersionCache.put(file, new CachedBoundsAndVersion(boundsAndVersion, file.lastModified(), file.length()));
        return boundsAndVersion;
    }

    private BoundsAndVersion readBoundsAndVersionFromFile(File file) {
        try (Connection connection = open(file)) {
            BoundingBox fromMetadata = readBoundsFromMetadata(connection);
            int specVersion = readVersion(connection);
            BoundingBox bounds = fromMetadata != null ? fromMetadata : readBoundsFromIndex(connection, specVersion);
            return new BoundsAndVersion(bounds, specVersion);
        } catch (SQLException e) {
            log.log(Level.FINE, "Cannot read POI bounds from " + file, e);
        }
        return new BoundsAndVersion(null, DEFAULT_SPEC_VERSION);
    }

    private BoundingBox readBoundsFromMetadata(Connection connection) {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT value FROM metadata WHERE name = 'bounds'")) {
            if (!resultSet.next())
                return null;
            String[] parts = resultSet.getString("value").split(",");
            if (parts.length != 4)
                return null;
            double minLat = Double.parseDouble(parts[0]);
            double minLon = Double.parseDouble(parts[1]);
            double maxLat = Double.parseDouble(parts[2]);
            double maxLon = Double.parseDouble(parts[3]);
            return new BoundingBox(maxLon, maxLat, minLon, minLat);
        } catch (SQLException | NumberFormatException e) {
            return null;
        }
    }

    private BoundingBox readBoundsFromIndex(Connection connection, int specVersion) throws SQLException {
        String sql = specVersion >= 4 ?
                "SELECT max(maxLon) east, max(maxLat) north, min(minLon) west, min(minLat) south FROM poi_index" :
                "SELECT max(lon) east, max(lat) north, min(lon) west, min(lat) south FROM poi_index";
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            if (resultSet.next())
                return new BoundingBox(resultSet.getDouble("east"), resultSet.getDouble("north"), resultSet.getDouble("west"), resultSet.getDouble("south"));
        }
        return null;
    }

    private int readVersion(Connection connection) {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT value FROM metadata WHERE name = 'version'")) {
            String value = resultSet.next() ? resultSet.getString("value") : null;
            if (value != null)
                return Integer.parseInt(value.trim());
        } catch (SQLException | NumberFormatException e) {
            log.log(Level.FINE, "Cannot read POI database version", e);
        }
        return 3;
    }

    private FullTextIndex readFullTextIndex(Connection connection) {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'poi_data_fts'")) {
            if (!resultSet.next())
                return FullTextIndex.NONE;
            String sql = resultSet.getString("sql");
            return sql != null && sql.toLowerCase(Locale.ROOT).contains("trigram") ? FullTextIndex.TRIGRAM : FullTextIndex.WORDS;
        } catch (SQLException e) {
            return FullTextIndex.NONE;
        }
    }

    /**
     * Splits an already-{@link MapsforgeGeocodingHelper#normalize normalized} query into FTS5 prefix
     * terms, e.g. {@code "st. peter-ording"} becomes {@code "st"* "peter"* "ording"*}. Quoting each
     * token neutralizes FTS5 operators (AND/OR/NOT/NEAR), so nothing in the query can be interpreted
     * as query syntax. Returns {@code null} if no token survives.
     */
    static String toFtsMatchExpression(String normalizedQuery) {
        if (normalizedQuery == null)
            return null;
        StringBuilder builder = new StringBuilder();
        for (String token : normalizedQuery.split("(?U)[^\\p{Alnum}]+")) {
            if (token.isEmpty())
                continue;
            if (builder.length() > 0)
                builder.append(' ');
            builder.append('"').append(token).append("\"*");
        }
        return builder.length() > 0 ? builder.toString() : null;
    }

    List<CategorizedNavigationPosition> search(File poiFile, String query, BoundingBox bounds, NavigationPosition center) throws IOException {
        if (bounds == null)
            return emptyList();

        List<PoiMatch> matches;
        try (Connection connection = open(poiFile)) {
            if (query != null && !isAscii(query))
                foldCaseOfAllLettersInLike(connection);

            // exact matches first, partial ones from the same rows next
            Map<Long, SqlRow> rows = searchRows(connection, bounds, query, true, false);
            matches = toPoiMatches(rows, query, center, true, true);
            if (matches.isEmpty())
                matches = toPoiMatches(rows, query, center, true, false);
            // only for a word index the LIKE fallback reads other rows
            if (matches.isEmpty() && readVersion(connection) >= 4 && readFullTextIndex(connection) == FullTextIndex.WORDS)
                matches = toPoiMatches(searchRows(connection, bounds, query, true, true), query, center, true, false);
        } catch (SQLException e) {
            throw new IOException("Cannot search Mapsforge POI database " + poiFile, e);
        }

        List<CategorizedNavigationPosition> result = new ArrayList<>(min(matches.size(), MAX_RESULTS));
        for (PoiMatch match : matches) {
            result.add(match.position());
            if (result.size() >= MAX_RESULTS)
                break;
        }
        return result;
    }

    String lookup(File poiFile, NavigationPosition position) throws IOException {
        BoundingBox searchBounds = createBoundsAround(position, REVERSE_LOOKUP_RADIUS_METERS);
        List<PoiMatch> matches;
        try (Connection connection = open(poiFile)) {
            matches = toPoiMatches(searchRows(connection, searchBounds, null, false, false), null, position, false, false);
        } catch (SQLException e) {
            throw new IOException("Cannot search Mapsforge POI database " + poiFile, e);
        }
        if (matches.isEmpty())
            return null;

        PoiMatch nearest = matches.get(0);
        return nearest.distanceMeters() <= REVERSE_LOOKUP_RADIUS_METERS ? nearest.description() : null;
    }

    /**
     * Reads the category tree of a POI database, sorted by label. The mapsforge POI writer puts a
     * single {@code root} category above the real top-level ones ({@code Amenities}, {@code Shop},
     * ...), which is skipped. Category names are unique within a database - writers pad duplicate
     * titles with spaces - so the untrimmed name is the key.
     */
    List<PoiCategory> readCategories(File poiFile) throws IOException {
        try (Connection connection = open(poiFile)) {
            return readCategoryNodes(connection).stream().map(CategoryNode::toPoiCategory).toList();
        } catch (SQLException e) {
            throw new IOException("Cannot read categories of Mapsforge POI database " + poiFile, e);
        }
    }

    /**
     * Finds the POIs of the selected categories and their subcategories within the bounds: at most
     * {@code limitPerGroup} per top-level category, those nearest to the center of the bounds first.
     */
    CategoryPoiResult searchCategories(File poiFile, BoundingBox bounds, Set<String> keys, int limitPerGroup) throws IOException {
        if (bounds == null || keys.isEmpty())
            return CategoryPoiResult.EMPTY;

        NavigationPosition center = bounds.getCenter();
        double longitudeScale = Math.cos(Math.toRadians(center.getLatitude()));
        try (Connection connection = open(poiFile)) {
            List<CategoryNode> groups = readCategoryNodes(connection);
            String sql = readVersion(connection) >= 4 ? Q4_CATEGORY_IDS_SQL_V4 : Q4_CATEGORY_IDS_SQL_V3;

            List<CategoryPoi> pois = new ArrayList<>();
            Set<Long> found = new HashSet<>();
            boolean truncated = false;
            for (int group = 0; group < groups.size(); group++) {
                Set<Long> categoryIds = new LinkedHashSet<>();
                groups.get(group).collectSelectedIds(keys, false, categoryIds);
                if (categoryIds.isEmpty())
                    continue;

                Map<Long, SqlRow> rows = runQuery(connection, format(sql, joinIds(categoryIds)),
                        bounds.northEast().getLatitude(), bounds.northEast().getLongitude(),
                        bounds.southWest().getLatitude(), bounds.southWest().getLongitude(),
                        center.getLatitude(), center.getLatitude(), center.getLongitude(), center.getLongitude(),
                        longitudeScale * longitudeScale, limitPerGroup + 1);
                if (rows.size() > limitPerGroup)
                    truncated = true;

                int count = 0;
                for (Map.Entry<Long, SqlRow> entry : rows.entrySet()) {
                    if (count++ == limitPerGroup)
                        break;
                    // a POI in the categories of two selected groups is shown once, for the first
                    if (found.add(entry.getKey()))
                        pois.add(new CategoryPoi(toCategorizedPosition(entry.getValue()), group));
                }
            }
            return new CategoryPoiResult(pois, truncated);
        } catch (SQLException e) {
            throw new IOException("Cannot search categories of Mapsforge POI database " + poiFile, e);
        }
    }

    private List<CategoryNode> readCategoryNodes(Connection connection) throws SQLException {
        Map<Long, CategoryNode> nodes = new LinkedHashMap<>();
        Map<Long, Long> parents = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT id, name, parent FROM poi_categories ORDER BY id")) {
            while (resultSet.next()) {
                long id = resultSet.getLong("id");
                String name = resultSet.getString("name");
                long parent = resultSet.getLong("parent");
                boolean hasParent = !resultSet.wasNull();
                if (name == null || name.isBlank())
                    continue;
                nodes.put(id, new CategoryNode(id, name, new ArrayList<>()));
                if (hasParent)
                    parents.put(id, parent);
            }
        }

        List<CategoryNode> roots = new ArrayList<>();
        for (CategoryNode node : nodes.values()) {
            Long parentId = parents.get(node.id());
            CategoryNode parent = parentId != null ? nodes.get(parentId) : null;
            if (parent != null && parent != node)
                parent.children().add(node);
            else
                roots.add(node);
        }

        List<CategoryNode> topLevel = roots.size() == 1 && !roots.get(0).children().isEmpty() ? roots.get(0).children() : roots;
        sortByLabel(topLevel);
        return topLevel;
    }

    private void sortByLabel(List<CategoryNode> nodes) {
        nodes.sort(Comparator.comparing(node -> node.label().toLowerCase(Locale.ROOT)));
        for (CategoryNode node : nodes)
            sortByLabel(node.children());
    }

    private static String joinIds(Set<Long> ids) {
        return ids.stream().map(String::valueOf).collect(joining(","));
    }

    private CategorizedNavigationPosition toCategorizedPosition(SqlRow row) {
        return buildDescriptionAndCategory(new LatLong(row.lat(), row.lon()), parseTags(row.data()),
                parseCategories(row.categories()), null, "Unnamed POI");
    }

    /**
     * @param useLikeFallback forces the text branch (v4 only) to use a plain {@code LIKE} scan instead
     *                         of the FTS5 index, catching infix matches that FTS5's prefix matching misses.
     */
    private Map<Long, SqlRow> searchRows(Connection connection, BoundingBox bounds, String query,
                                         boolean requireQueryMatch, boolean useLikeFallback) throws SQLException {
        return readVersion(connection) >= 4 ?
                searchV4(connection, bounds, query, requireQueryMatch, useLikeFallback) :
                searchV3(connection, bounds, query, requireQueryMatch);
    }

    private List<PoiMatch> toPoiMatches(Map<Long, SqlRow> rows, String query, NavigationPosition reference,
                                        boolean requireQueryMatch, boolean exactOnly) {
        List<PoiMatch> matches = new ArrayList<>();
        for (SqlRow row : rows.values()) {
            LatLong latLong = new LatLong(row.lat(), row.lon());
            List<Tag> tags = parseTags(row.data());
            List<String> categories = parseCategories(row.categories());
            Match tagMatch = findMatch(tags, categories, query, exactOnly);
            if (requireQueryMatch && tagMatch == null)
                continue;
            if (!requireQueryMatch && !MapsforgeTagMatcher.hasUsefulDescription(tags, categories))
                continue;

            CategorizedNavigationPosition position = buildDescriptionAndCategory(latLong, tags, categories, tagMatch, "Unnamed POI");
            matches.add(toPoiMatch(position, latLong, reference));
        }
        matches.sort(Comparator.comparingDouble(PoiMatch::distanceMeters).thenComparing(PoiMatch::description));
        return matches;
    }

    private LinkedHashMap<Long, SqlRow> searchV3(Connection connection, BoundingBox bounds, String query, boolean requireQueryMatch) throws SQLException {
        String sql = "SELECT poi_index.id, poi_index.lat, poi_index.lon, poi_data.data, " +
                "group_concat(poi_categories.name, '\r') categories " +
                "FROM poi_index JOIN poi_data ON poi_index.id = poi_data.id " +
                "LEFT JOIN poi_category_map ON poi_index.id = poi_category_map.id " +
                "LEFT JOIN poi_categories ON poi_category_map.category = poi_categories.id " +
                "WHERE poi_index.lat <= ? AND poi_index.lon <= ? AND poi_index.lat >= ? AND poi_index.lon >= ? " +
                (requireQueryMatch ? "AND (lower(poi_data.data) LIKE ? OR lower(poi_categories.name) LIKE ?) " : "") +
                "GROUP BY poi_index.id, poi_index.lat, poi_index.lon, poi_data.data " +
                "LIMIT ?";

        List<Object> params = new ArrayList<>();
        params.add(bounds.northEast().getLatitude());
        params.add(bounds.northEast().getLongitude());
        params.add(bounds.southWest().getLatitude());
        params.add(bounds.southWest().getLongitude());
        if (requireQueryMatch) {
            String pattern = "%" + query + "%";
            params.add(pattern);
            params.add(pattern);
        }
        params.add(MAX_DATABASE_ROWS);
        return runQuery(connection, sql, params.toArray());
    }

    private LinkedHashMap<Long, SqlRow> searchV4(Connection connection, BoundingBox bounds, String query,
                                                 boolean requireQueryMatch, boolean useLikeFallback) throws SQLException {
        double north = bounds.northEast().getLatitude();
        double east = bounds.northEast().getLongitude();
        double south = bounds.southWest().getLatitude();
        double west = bounds.southWest().getLongitude();

        if (!requireQueryMatch)
            return runQuery(connection, Q3_BBOX_SQL, north, east, south, west, MAX_DATABASE_ROWS);

        LinkedHashMap<Long, SqlRow> rows = new LinkedHashMap<>();
        mergeInto(rows, searchText(connection, query, useLikeFallback, north, east, south, west));
        mergeInto(rows, runQuery(connection, Q2_CATEGORY_SQL, "%" + query + "%", north, east, south, west, MAX_DATABASE_ROWS));
        return rows;
    }

    private LinkedHashMap<Long, SqlRow> searchText(Connection connection, String query, boolean useLikeFallback,
                                                   double north, double east, double south, double west) throws SQLException {
        String pattern = "%" + query + "%";
        FullTextIndex index = readFullTextIndex(connection);
        // a trigram index finds infix matches itself, so it serves the LIKE fallback, too
        if (index == FullTextIndex.TRIGRAM)
            return runQuery(connection, Q1_TRIGRAM_SQL, pattern, north, east, south, west, MAX_DATABASE_ROWS);

        String ftsExpression = useLikeFallback ? null : toFtsMatchExpression(query);
        if (ftsExpression != null && index == FullTextIndex.WORDS) {
            try {
                return runQuery(connection, Q1_FTS_SQL, ftsExpression, north, east, south, west, MAX_DATABASE_ROWS);
            } catch (SQLException e) {
                log.log(Level.FINE, "Cannot search full-text index, falling back to LIKE", e);
            }
        }
        return runQuery(connection, Q1_LIKE_SQL, pattern, north, east, south, west, MAX_DATABASE_ROWS);
    }

    private void mergeInto(LinkedHashMap<Long, SqlRow> target, Map<Long, SqlRow> source) {
        for (Map.Entry<Long, SqlRow> entry : source.entrySet())
            target.putIfAbsent(entry.getKey(), entry.getValue());
    }

    private LinkedHashMap<Long, SqlRow> runQuery(Connection connection, String sql, Object... params) throws SQLException {
        LinkedHashMap<Long, SqlRow> rows = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                Object param = params[i];
                if (param instanceof String string)
                    statement.setString(i + 1, string);
                else if (param instanceof Double number)
                    statement.setDouble(i + 1, number);
                else if (param instanceof Integer number)
                    statement.setInt(i + 1, number);
                else
                    throw new IllegalArgumentException("Unsupported parameter type " + param);
            }
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    long id = resultSet.getLong("id");
                    rows.putIfAbsent(id, new SqlRow(resultSet.getDouble("lat"), resultSet.getDouble("lon"),
                            resultSet.getString("data"), resultSet.getString("categories")));
                }
            }
        }
        return rows;
    }

    private Connection open(File file) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
    }

    private static boolean isAscii(String text) {
        return text.chars().allMatch(c -> c < 128);
    }

    // SQLite's built-in LIKE and lower() fold the case of ASCII letters only, so "überseering" missed
    // "Überseering". For a query with other characters, LIKE on this connection is replaced by a
    // function that folds the case of all letters; ASCII queries keep the faster built-in LIKE. The
    // FTS5 trigram index folds the case of all letters itself and still serves the replaced LIKE.
    private void foldCaseOfAllLettersInLike(Connection connection) throws SQLException {
        Function.create(connection, "like", new CaseInsensitiveLike(), 2, Function.FLAG_DETERMINISTIC);
    }

    static Pattern likeToRegex(String likePattern) {
        StringBuilder builder = new StringBuilder();
        for (int codePoint : likePattern.codePoints().toArray()) {
            if (codePoint == '%')
                builder.append(".*");
            else if (codePoint == '_')
                builder.append('.');
            else
                builder.append(Pattern.quote(new String(Character.toChars(codePoint))));
        }
        return Pattern.compile(builder.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL);
    }

    private static class CaseInsensitiveLike extends Function {
        private String likePattern;
        private Pattern regex;

        protected void xFunc() throws SQLException {
            // LIKE(pattern, text) is the function form of "text LIKE pattern"
            String pattern = value_text(0);
            String text = value_text(1);
            if (pattern == null || text == null) {
                result();
                return;
            }
            if (!pattern.equals(likePattern)) {
                likePattern = pattern;
                regex = likeToRegex(pattern);
            }
            result(regex.matcher(text).matches() ? 1 : 0);
        }
    }

    private PoiMatch toPoiMatch(CategorizedNavigationPosition position, LatLong point, NavigationPosition reference) {
        String description = buildDescription(position.getDescription(), position.getCategory());
        return new PoiMatch(position, description, distanceMeters(reference, point));
    }

    private List<Tag> parseTags(String data) {
        List<Tag> tags = new ArrayList<>();
        if (data == null)
            return tags;
        for (String entry : data.split("\\r")) {
            int index = entry.indexOf('=');
            if (index > 0 && index < entry.length() - 1)
                tags.add(new Tag(entry.substring(0, index), entry.substring(index + 1)));
        }
        return tags;
    }

    private List<String> parseCategories(String categories) {
        if (categories == null || categories.isBlank())
            return emptyList();
        return Arrays.stream(categories.split("\\r")).filter(category -> !category.isBlank()).distinct().toList();
    }

    record PoiFile(File file, String dataSourceName) {
    }

    record PoiDescriptor(File localFile, slash.navigation.datasources.File remoteFile, BoundingBox boundingBox, int specVersion, String dataSourceName) {
    }

    private record BoundsAndVersion(BoundingBox bounds, int specVersion) {
    }

    private record PoiMatch(CategorizedNavigationPosition position, String description, double distanceMeters) {
    }

    private enum FullTextIndex {NONE, WORDS, TRIGRAM}

    private record SqlRow(double lat, double lon, String data, String categories) {
    }

    private record CachedBoundsAndVersion(BoundsAndVersion boundsAndVersion, long lastModified, long length) {
    }

    private record CategoryNode(long id, String name, List<CategoryNode> children) {
        String label() {
            return name.trim();
        }

        PoiCategory toPoiCategory() {
            return new PoiCategory(name, label(), children.stream().map(CategoryNode::toPoiCategory).toList());
        }

        // a selected category selects its whole subtree
        void collectSelectedIds(Set<String> keys, boolean parentSelected, Set<Long> ids) {
            boolean selected = parentSelected || keys.contains(name);
            if (selected)
                ids.add(id);
            for (CategoryNode child : children)
                child.collectSelectedIds(keys, selected, ids);
        }
    }
}
