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
package slash.navigation.download.tools;

import jakarta.xml.bind.JAXBException;
import org.apache.commons.cli.*;
import org.apache.commons.cli.help.HelpFormatter;
import slash.navigation.common.BoundingBox;
import slash.navigation.datasources.*;
import slash.navigation.datasources.binding.*;
import slash.navigation.download.Checksum;
import slash.navigation.download.Download;
import slash.navigation.download.DownloadManager;
import slash.navigation.download.FileAndChecksum;
import slash.navigation.download.tools.helpers.HttpRangeReader;
import slash.navigation.download.tools.helpers.RangeReader;
import slash.navigation.download.tools.helpers.RemoteMapReader;
import slash.navigation.graphhopper.PbfUtil;
import slash.navigation.rest.Post;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static java.lang.String.format;
import static java.lang.System.exit;
import static java.util.Collections.singletonList;
import static java.util.Locale.ROOT;
import static slash.common.io.Directories.ensureDirectory;
import static slash.common.io.Files.extractFileName;
import static slash.navigation.datasources.DataSourceManager.*;
import static slash.navigation.datasources.helpers.DataSourcesUtil.*;
import static slash.navigation.download.Action.*;
import static slash.navigation.download.State.Failed;
import static slash.navigation.download.State.NotModified;
import static slash.navigation.download.tools.helpers.RemoteMapReader.readMapEntries;
import static slash.navigation.download.tools.helpers.RemoteMapReader.readMapHeader;
import static slash.navigation.graphhopper.PbfUtil.DOT_PBF;
import static slash.navigation.hgt.HgtFiles.DOT_HGT;
import static slash.navigation.maps.mapsforge.helpers.MapUtil.extractMBTilesBoundingBox;
import static slash.navigation.maps.mapsforge.helpers.MapUtil.extractMapBoundingBox;
import static slash.navigation.rest.HttpRequest.APPLICATION_JSON;

/**
 * Updates the resources from the DataSources catalog from websites
 *
 * @author Christian Pesch
 */

public class UpdateCatalog extends BaseDownloadTool {
    private static final Logger log = Logger.getLogger(ScanWebsite.class.getName());
    private static final String MIRROR_ARGUMENT = "mirror";

    private DataSourceManager dataSourceManager;
    private java.io.File mirror;
    private int updateCount;

    private void open() {
        dataSourceManager = new DataSourceManager(new DownloadManager(new java.io.File(getSnapshotDirectory(), "update-queue.xml")));
        dataSourceManager.getDownloadManager().loadQueue();
    }

    private void close() {
        dataSourceManager.getDownloadManager().saveQueue();
        dataSourceManager.dispose();
    }

    private void update() throws IOException, JAXBException {
        DataSource source = loadDataSource(getId());
        open();

        DatasourceType datasourceType = asDatasourceType(source);
        for (File file : source.getFiles()) {
            updateFile(datasourceType, file);
        }

        for (Map map : source.getMaps()) {
            updateMap(datasourceType, map);
        }

        for (Theme theme : source.getThemes()) {
            updateTheme(datasourceType, theme);
        }

        if (getDownloadableCount(datasourceType) > 0)
            updateUris(datasourceType);

        log.info(format("Updated %d URIs out of %d URIs", updateCount,
                source.getFiles().size() + source.getMaps().size() + source.getThemes().size()));
        close();
    }

    // Keep the newly-observed checksum plus a bounded history of previously-recorded ones, so a client
    // that downloaded any recent upstream build still validates (see GitHub #155). Upstreams that rebuild
    // a file on a schedule (e.g. BRouter segment tiles) change the content hash per build; a single
    // stored checksum would make every such download look "outdated".
    static final int MAX_CHECKSUMS_PER_FILE = 30;

    static List<Checksum> mergeChecksums(List<Checksum> existing, Checksum latest) {
        List<Checksum> result = new ArrayList<>();
        if (latest != null)
            result.add(latest);
        if (existing != null)
            for (Checksum checksum : existing)
                if (checksum != null && !result.contains(checksum))
                    result.add(checksum);
        return result.size() > MAX_CHECKSUMS_PER_FILE ? new ArrayList<>(result.subList(0, MAX_CHECKSUMS_PER_FILE)) : result;
    }

    // head() never yields a SHA-1 (see below), so for downloadables this tool only ever HEADs
    // (anything but .zip/.pbf, e.g. BRouter's nightly-rebuilt .rd5 segment tiles), a historical
    // checksum that still carries one can never be recomputed/refreshed here. Left in place, a
    // stale SHA-1 is authoritative in Validator.matches() and permanently fails validation for
    // freshly rebuilt content once nothing keeps re-adding a matching no-SHA-1 entry (see GitHub
    // #190). Drop it so validation falls back to size + last-modified + localLaterThanRemote.
    static List<Checksum> dropSha1(List<Checksum> checksums) {
        if (checksums == null)
            return null;
        List<Checksum> result = new ArrayList<>(checksums.size());
        for (Checksum checksum : checksums)
            result.add(checksum.getSHA1() != null ?
                    new Checksum(checksum.getLastModified(), checksum.getContentLength(), null) : checksum);
        return result;
    }

    /**
     * Describes the {@code .hgt} entries of a partially downloaded zip by their local headers.
     * A partial download holds only the first 16 KB, padded with zeros up to the full length, so the
     * entry data is never hashed (rc/RouteConverter#362): the fragments carry last modified and size, but no SHA-1.
     * Reading stops at the first entry whose data lies beyond the downloaded range; the fragments
     * found up to then are kept.
     */
    static List<FragmentType> extractHgtFragments(java.io.File zipFile) {
        List<FragmentType> result = new ArrayList<>();
        try (ZipInputStream zipInputStream = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry = zipInputStream.getNextEntry();
            while (entry != null) {
                String entryName = extractFileName(entry.getName());
                if (!entry.isDirectory() && entryName.endsWith(DOT_HGT)) {
                    log.info(format("Found elevation data %s in %s", entryName, zipFile));
                    long time = entry.getTime();
                    long size = entry.getSize();
                    result.add(createFragmentType(entryName, time != -1 ? Long.valueOf(time) : null,
                            size != -1 ? Long.valueOf(size) : null));
                }
                // skipping the entry data runs into the zero padding behind the downloaded range
                entry = zipInputStream.getNextEntry();
            }
        } catch (IOException e) {
            log.warning(format("Stopped reading ZIP file %s after %d fragments: %s", zipFile, result.size(), e));
        }
        return result;
    }

    private void updateFile(DatasourceType datasourceType, File file) throws IOException {
        String url = datasourceType.getBaseUrl() + file.getUri();

        // HEAD for last modified, content length, etag
        Download download = head(url);
        if (download.getState().equals(NotModified))
            return;

        if (download.getState().equals(Failed)) {
            log.severe(format("Failed to download %s as a file", file.getUri()));
            return;
        }

        Checksum checksum = download.getFile().getActualChecksum();
        // only .zip/.pbf get a header-parsing GET below; every other file (e.g. .rd5) is HEAD-only
        boolean headOnly = !hasExtension(file.getUri(), DOT_ZIP) && !hasExtension(file.getUri(), DOT_PBF);
        List<Checksum> existingChecksums = headOnly ? dropSha1(file.getChecksums()) : file.getChecksums();
        FileType fileType = createFileType(file.getUri(), mergeChecksums(existingChecksums, checksum), null);
        datasourceType.getFile().add(fileType);

        if (hasExtension(file.getUri(), DOT_ZIP)) {
            // GET with range for the .zip header; always refetched, since a mirror file left by an
            // earlier run holds the header of the previous build (HEAD never updates it)
            download = downloadPartial(url, checksum.getContentLength());
            if (download.getState().equals(Failed))
                log.severe(format("Failed to download %s partially as a zip", file.getUri()));
            else
                fileType.getFragment().addAll(extractHgtFragments(download.getFile().getFile()));

        } else if (hasExtension(file.getUri(), DOT_PBF)) {
            // GET with range for .pbf header
            if (!download.getFile().getFile().exists())
                download = downloadPartial(url, checksum.getContentLength());

            if (download.getState().equals(Failed)) {
                log.severe(format("Failed to download %s partially as a pbf", file.getUri()));
            } else {

                BoundingBox boundingBox = PbfUtil.extractBoundingBox(download.getFile().getFile());
                if (boundingBox != null)
                    fileType.setBoundingBox(asBoundingBoxType(boundingBox));
            }
        } else
            log.warning(format("Ignoring %s as a file", file.getUri()));

        updatePartially(datasourceType);
    }

    private void updateMap(DatasourceType datasourceType, Map map) throws IOException {
        String url = datasourceType.getBaseUrl() + map.getUri();

        // HEAD for last modified, content length, etag
        Download download = head(url);
        if (download.getState().equals(NotModified))
            return;

        if (download.getState().equals(Failed)) {
            log.severe(format("Failed to download %s as a map", map.getUri()));
            return;
        }

        Checksum checksum = download.getFile().getActualChecksum();
        MapType mapType = createMapType(map.getUri(), mergeChecksums(map.getChecksums(), checksum), null);
        datasourceType.getMap().add(mapType);

        // GET with range for .zip or .map header; always refetched, since a mirror file left by an
        // earlier run holds the header of the previous build: its fragments would fail the new one
        download = downloadPartial(url, checksum.getContentLength() != null ? checksum.getContentLength() : 0);

        if (download.getState().equals(Failed)) {
            log.severe(format("Failed to download %s partially as a map", map.getUri()));
            return;
        }

        if (hasExtension(map.getUri(), DOT_ZIP)) {
            try (ZipInputStream zipInputStream = new ZipInputStream(readStart(download.getFile().getFile()))) {
                ZipEntry entry = zipInputStream.getNextEntry();
                while (entry != null) {
                    if (!entry.isDirectory() && entry.getName().endsWith(DOT_MAP)) {
                        log.info(format("Found map %s in URI %s", entry.getName(), map.getUri()));
                        mapType.getFragment().add(createFragmentType(entry.getName(), entry.getTime(), entry.getSize()));

                        BoundingBox boundingBox = extractMapBoundingBox(zipInputStream, entry.getSize());
                        if (boundingBox != null)
                            mapType.setBoundingBox(asBoundingBoxType(boundingBox));

                        // do not close zip input stream and cope with partially copied zips
                        try {
                            zipInputStream.closeEntry();
                        } catch (EOFException e) {
                            // intentionally left empty
                        }
                    }

                    try {
                        entry = zipInputStream.getNextEntry();
                    } catch (EOFException e) {
                        entry = null;
                    }
                }
            }
            catch(Exception e) {
                log.warning(format("Error reading ZIP file %s: %s", download.getFile().getFile(), e));
            }

            // the .map is not the first entry or its header is larger than the first range
            if (mapType.getFragment().isEmpty() || mapType.getBoundingBox() == null)
                describeMapZip(mapType, map.getUri(), new HttpRangeReader(url), checksum.getContentLength());

        } else if (hasExtension(map.getUri(), DOT_MAP)) {
            log.info(format("Found Mapsforge map %s", map.getUri()));
            BoundingBox boundingBox = extractMapBoundingBox(download.getFile().getFile());
            // the header is larger than the first range
            if (boundingBox == null)
                boundingBox = extractRemoteMapBoundingBox(map.getUri(), new HttpRangeReader(url), checksum.getContentLength());
            if (boundingBox != null)
                mapType.setBoundingBox(asBoundingBoxType(boundingBox));
        } else if (hasExtension(map.getUri(), DOT_MBTILES)) {
            log.info(format("Found MBTiles map %s", map.getUri()));
            BoundingBox boundingBox = extractMBTilesBoundingBox(download.getFile().getFile());
            if (boundingBox != null)
                mapType.setBoundingBox(asBoundingBoxType(boundingBox));
        } else
            log.warning(format("Ignoring %s as a map", map.getUri()));

        updatePartially(datasourceType);
    }

    // the range is written to a file that is padded with zeros up to the full length: a map that is stored
    // in its zip without compression, such as those of OpenAndroMaps, would be read with all of them
    private static final int MAXIMUM_START_SIZE = 1024 * 1024;

    private static ByteArrayInputStream readStart(java.io.File file) throws IOException {
        try (FileInputStream inputStream = new FileInputStream(file)) {
            return new ByteArrayInputStream(inputStream.readNBytes(MAXIMUM_START_SIZE));
        }
    }

    /**
     * Describes the {@code .map} entries of a map zip by reading its central directory and the mapsforge
     * headers of the entries with range requests: the fragments replace those found in the first range.
     * Finds {@code .map} entries behind other entries, such as the readme files and the nested theme zip
     * of alternativaslibres.org, and mapsforge headers larger than the first range, such as those of paws.cz.
     */
    static void describeMapZip(MapType mapType, String uri, RangeReader reader, Long fileSize) {
        if (fileSize == null) {
            log.warning(format("Cannot read the central directory of %s without its size", uri));
            return;
        }

        List<RemoteMapReader.MapEntry> entries;
        try {
            entries = readMapEntries(reader, fileSize);
        } catch (IOException e) {
            log.warning(format("Cannot read the map entries of %s: %s", uri, e));
            return;
        }
        if (entries.isEmpty()) {
            log.warning(format("Found no map in URI %s", uri));
            return;
        }

        mapType.getFragment().clear();
        for (RemoteMapReader.MapEntry entry : entries) {
            log.info(format("Found map %s in URI %s with its central directory", entry.name(), uri));
            try {
                mapType.getFragment().add(createFragmentType(entry.name(), entry.time() != -1 ? entry.time() : null, entry.size()));
            } catch (IOException e) {
                log.warning(format("Cannot describe map %s in URI %s: %s", entry.name(), uri, e));
            }

            BoundingBox boundingBox = extractMapBoundingBox(new ByteArrayInputStream(entry.header()), entry.size());
            if (boundingBox != null)
                mapType.setBoundingBox(asBoundingBoxType(boundingBox));
        }
    }

    /**
     * Extracts the bounding box of a bare mapsforge map whose header is larger than the first range.
     */
    static BoundingBox extractRemoteMapBoundingBox(String uri, RangeReader reader, Long fileSize) {
        if (fileSize == null) {
            log.warning(format("Cannot read the map header of %s without its size", uri));
            return null;
        }

        try {
            byte[] header = readMapHeader(reader, fileSize);
            log.info(format("Read map header of %d bytes from %s", header.length, uri));
            return extractMapBoundingBox(new ByteArrayInputStream(header), fileSize);
        } catch (IOException e) {
            log.warning(format("Cannot read the map header of %s: %s", uri, e));
            return null;
        }
    }

    private void updateTheme(DatasourceType datasourceType, Theme theme) {
        String url = datasourceType.getBaseUrl() + theme.getUri();

        // GET for local mirror
        Download download = download(url);
        if (download.getState().equals(NotModified))
            return;

        if (download.getState().equals(Failed)) {
            log.severe(format("Failed to download %s as a theme", theme.getUri()));
            return;
        }

        Checksum checksum = download.getFile().getActualChecksum();
        ThemeType themeType = createThemeType(theme.getUri(), mergeChecksums(theme.getChecksums(), checksum), null);
        datasourceType.getTheme().add(themeType);

        describeTheme(themeType, theme.getUri(), download.getFile().getFile());
    }

    /**
     * Adds a fragment for every file in the theme archive, so that the client can validate the
     * extracted files and detect updates. Upstream release assets may be named with an upper-case
     * extension, such as {@code TOTM-2022-03-18.ZIP}, hence the extension check ignores case.
     */
    static void describeTheme(ThemeType themeType, String uri, java.io.File file) {
        if (hasExtension(uri, DOT_ZIP)) {
            List<FragmentType> fragmentTypes = new ArrayList<>();
            try (ZipInputStream zipInputStream = new ZipInputStream(new FileInputStream(file))) {
                ZipEntry entry = zipInputStream.getNextEntry();
                while (entry != null) {
                    if (!entry.isDirectory()) {
                        log.info(format("Found theme file %s in URI %s", entry.getName(), uri));
                        fragmentTypes.add(createFragmentType(entry.getName(), entry, zipInputStream));

                        // do not close zip input stream
                        zipInputStream.closeEntry();
                    }

                    entry = zipInputStream.getNextEntry();
                }
            }
            catch(Exception e) {
                log.warning(format("Error reading ZIP file %s: %s", file, e));
            }
            themeType.getFragment().addAll(fragmentTypes);
        } else
            log.warning(format("Ignoring %s as a theme", uri));
    }

    /**
     * @return whether the uri ends with the given lower-case extension, ignoring case
     */
    static boolean hasExtension(String uri, String extension) {
        return uri != null && uri.toLowerCase(ROOT).endsWith(extension);
    }

    private Download head(String url) {
        Download download = dataSourceManager.getDownloadManager().queueForDownload("HEAD for " + url, url, Head,
                new FileAndChecksum(createMirrorFile(url), null), null);
        dataSourceManager.getDownloadManager().waitForCompletion(singletonList(download));
        return download;
    }

    private Download download(String url) {
        Download download = dataSourceManager.getDownloadManager().queueForDownload("GET for " + url, url, Copy,
                new FileAndChecksum(createMirrorFile(url), null), null);
        dataSourceManager.getDownloadManager().waitForCompletion(singletonList(download));
        return download;
    }

    private Download downloadPartial(String url, long fileSize) {
        Download download = dataSourceManager.getDownloadManager().queueForDownload("GET 16k for " + url, url, GetRange,
                new FileAndChecksum(createMirrorFile(url), new Checksum(null, fileSize, null)), null);
        dataSourceManager.getDownloadManager().waitForCompletion(singletonList(download));
        return download;
    }

    private java.io.File createMirrorFile(String url) {
        // Windows does not allow the colon in front of a port in a path
        String filePath = url.substring(url.indexOf("//") + 2, url.lastIndexOf('/')).replace(":", "");
        String fileName = url.substring(url.lastIndexOf('/') + 1);
        java.io.File directory = new java.io.File(mirror, filePath);
        return new java.io.File(ensureDirectory(directory), fileName);
    }

    private void updatePartially(DatasourceType datasourceType) throws IOException {
        if (getDownloadableCount(datasourceType) >= MAXIMUM_UPDATE_COUNT) {
            updateUris(datasourceType);

            datasourceType.getFile().clear();
            datasourceType.getMap().clear();
            datasourceType.getTheme().clear();
        }
    }

    private int getDownloadableCount(DatasourceType datasourceType) {
        return datasourceType.getFile().size() + datasourceType.getMap().size() + datasourceType.getTheme().size();
    }

    private String updateUris(DatasourceType dataSourceType) throws IOException {
        String xml = toXml(dataSourceType);
        log.info(format("Updating URIs:%n%s", xml));
        String dataSourcesUrl = getDataSourcesUrl();
        Post request = new Post(dataSourcesUrl, getCredentials());
        request.addFile("file", xml.getBytes(StandardCharsets.UTF_8));
        request.setAccept(APPLICATION_JSON);

        String result = request.executeAsString();
        if (!request.isSuccessful())
            throw new IOException(format("Cannot update URIs, status %d: %s", request.getStatusCode(), result));
        log.info(format("Updated URIs with result:%n%s", result));
        updateCount += getDownloadableCount(dataSourceType);
        return result;
    }

    // visible for testing
    void run(String[] args) throws Exception {
        CommandLine line = parseCommandLine(args);
        setId(line.getOptionValue(ID_ARGUMENT));
        // Username/password fall back to DATASOURCES_USERNAME/PASSWORD env vars in
        // the setters (BaseDownloadTool); the password additionally supports
        // --password-file, so a scheduled runner (e.g. a systemd unit) never puts
        // the password on argv / in the journal command line (GitHub #161).
        setDataSourcesServer(line.getOptionValue(DATASOURCES_SERVER_ARGUMENT));
        setDataSourcesUserName(line.getOptionValue(DATASOURCES_USERNAME_ARGUMENT));

        String passwordFile = line.getOptionValue(DATASOURCES_PASSWORD_FILE_ARGUMENT);
        if (passwordFile != null)
            setDataSourcesPassword(readDataSourcesPasswordFile(new java.io.File(passwordFile)));
        else
            setDataSourcesPassword(line.getOptionValue(DATASOURCES_PASSWORD_ARGUMENT));

        mirror = new java.io.File(line.getOptionValue(MIRROR_ARGUMENT));
        update();
    }

    @SuppressWarnings("AccessStaticViaInstance")
    private CommandLine parseCommandLine(String[] args) throws ParseException {
        CommandLineParser parser = new DefaultParser();
        Options options = new Options();
        options.addOption(Option.builder().argName(ID_ARGUMENT).hasArgs().required().longOpt("id").
                desc("ID of the data source").get());
        options.addOption(Option.builder().argName(DATASOURCES_SERVER_ARGUMENT).numberOfArgs(1).longOpt("server").
                desc("Data sources server").get());
        options.addOption(Option.builder().argName(DATASOURCES_USERNAME_ARGUMENT).numberOfArgs(1).longOpt("username").
                desc("Data sources server user name; falls back to the DATASOURCES_USERNAME environment variable").get());
        options.addOption(Option.builder().argName(DATASOURCES_PASSWORD_ARGUMENT).numberOfArgs(1).longOpt("password").
                desc("Data sources server password; falls back to the DATASOURCES_PASSWORD environment variable").get());
        options.addOption(Option.builder().argName(DATASOURCES_PASSWORD_FILE_ARGUMENT).numberOfArgs(1).longOpt("password-file").
                desc("Path to a file containing the data sources server password, so it never appears on the command line").get());
        options.addOption(Option.builder().argName(MIRROR_ARGUMENT).numberOfArgs(1).required().longOpt("mirror").
                desc("Filesystem path to mirror resources").get());
        try {
            return parser.parse(options, args);
        } catch (ParseException e) {
            try {
                HelpFormatter.builder().get().printHelp(getClass().getSimpleName(), null, options, null, false);
            } catch (IOException ignored) {
                // help output is best-effort
            }
            throw e;
        }
    }

    public static void main(String[] args) throws Exception {
        // Server backward-compat (RouteConverter 3.3): include <source> in fetched XML.
        // See download-tools/SCAN_CLIENT.md → "Server backward-compat".
        System.setProperty(slash.navigation.datasources.DataSourceManager.INCLUDE_SOURCE_PROPERTY, "true");
        new UpdateCatalog().run(args);
        exit(0);
    }
}

