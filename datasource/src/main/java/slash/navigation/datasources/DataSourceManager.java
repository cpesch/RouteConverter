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

package slash.navigation.datasources;

import slash.navigation.datasources.helpers.DataSourceService;
import slash.navigation.download.Action;
import slash.navigation.download.Download;
import slash.navigation.download.DownloadManager;
import slash.navigation.download.FileAndChecksum;

import jakarta.xml.bind.JAXBException;
import java.io.File;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static java.util.Collections.singletonList;
import static slash.common.io.Directories.ensureDirectory;
import static slash.common.io.Directories.getApplicationDirectory;
import static slash.common.io.Files.asLogString;
import static slash.common.io.Files.collectFiles;
import static slash.navigation.download.Action.*;

/**
 * Encapsulates access to the download of the DataSource XMLs.
 *
 * @author Christian Pesch
 */

public class DataSourceManager {
    private static final Logger log = Logger.getLogger(DataSourceManager.class.getName());
    private static final String EDITIONS = "editions";
    public static final String V1 = "v1/";
    private static final String EDITIONS_URI = V1 + EDITIONS + "/";
    public static final String DATASOURCES_URI = V1 + "datasources/";
    public static final String FORMAT_XML = "?format=xml";
    /**
     * Server backward-compat (RouteConverter 3.3): the server strips {@code <source>}
     * from {@code /v1/datasources/<id>.xml} by default to keep older JAXB bindings happy.
     * Server-side tools (SnapshotCatalog, UpdateCatalog, MigrateCatalogSources) set
     * the system property {@code rc.includeSource=true} so the URL builder appends
     * {@code &includeSource=true} and the server returns the full document.
     * See {@code download-tools/SCAN_CLIENT.md} → "Server backward-compat".
     */
    public static final String INCLUDE_SOURCE_PROPERTY = "rc.includeSource";

    private static String formatXmlWithSource() {
        return Boolean.getBoolean(INCLUDE_SOURCE_PROPERTY) ? FORMAT_XML + "&includeSource=true" : FORMAT_XML;
    }
    public static final String DOT_MAP = ".map";
    public static final String DOT_MBTILES = ".mbtiles";
    public static final String DOT_XML = ".xml";
    public static final String DOT_ZIP = ".zip";

    private final DownloadManager downloadManager;
    private DataSourceService dataSourceService = new DataSourceService();

    public DataSourceManager(DownloadManager downloadManager) {
        this.downloadManager = downloadManager;
    }

    public DataSourceService getDataSourceService() {
        return dataSourceService;
    }

    public DownloadManager getDownloadManager() {
        return downloadManager;
    }

    public void dispose() {
        dataSourceService.clear();
        getDownloadManager().dispose();
    }

    public void initialize(String editionId, java.io.File directory) throws IOException, JAXBException {
        java.io.File file = new File(directory, editionId + DOT_XML);
        log.info(format("Initializing edition '%s' from %s", editionId, file));
        Edition anEdition = loadEdition(file);
        if(anEdition == null)
            return;

        loadDataSources(anEdition.getDataSources(), directory);
    }

    private Edition loadEdition(java.io.File file) throws IOException, JAXBException {
        if (!file.exists()) {
            log.warning(format("Cannot find edition file %s", file));
            return null;
        }

        DataSourceService service = loadDataSource(file);
        List<Edition> editions = service.getEditions();
        return !editions.isEmpty() ? editions.get(0) : null;
    }

    private void loadDataSources(List<DataSource> dataSources, java.io.File dataSourceDirectory) throws IOException, JAXBException {
        long start = currentTimeMillis();

        List<File> dataSourceFiles = new ArrayList<>();
        DataSourceService dataSourceService = new DataSourceService();
        for (DataSource dataSource : new ArrayList<>(dataSources)) {
            java.io.File file = new java.io.File(dataSourceDirectory, dataSource.getId() + DOT_XML);
            log.fine(format("Initializing data source from %s", file));
            if (!file.exists()) {
                log.warning(format("Cannot find data source file %s", file));
                continue;
            }

            dataSourceFiles.add(file);

            try (InputStream inputStream = new FileInputStream(file)) {
                dataSourceService.load(inputStream);
            }
        }
        this.dataSourceService = dataSourceService;

        long end = currentTimeMillis();
        log.info(format("Initialized %d data source files %s from %s in %d milliseconds",
                dataSourceFiles.size(), asLogString(dataSourceFiles), dataSourceDirectory, (end - start)));
    }

    public void update(String editionId, String url, java.io.File directory) throws IOException, JAXBException {
        java.io.File file = new java.io.File(directory, editionId + DOT_XML);
        log.info(format("Updating edition %s from %s to %s", editionId, url, file));
        downloadEdition(editionId, url, file);
        Edition anEdition = loadEdition(file);
        if(anEdition == null)
            return;

        downloadDataSources(anEdition.getDataSources(), directory);
        loadDataSources(anEdition.getDataSources(), directory);

        updateQueueFromDataSources();
    }

    public void downloadRoot(String url, java.io.File directory) {
        String editionsUrl = url + EDITIONS_URI + FORMAT_XML;
        java.io.File file = new java.io.File(directory, EDITIONS + DOT_XML);
        Download download = downloadManager.queueForDownload("RouteConverter Editions", editionsUrl, Copy,
                new FileAndChecksum(file, null), null);
        downloadManager.waitForCompletion(singletonList(download));
    }

    private void downloadEdition(String editionId, String url, java.io.File file) {
        String editionUrl = url + EDITIONS_URI + editionId + "/" + FORMAT_XML;
        Download download = downloadManager.queueForDownload("RouteConverter Edition: " + editionId, editionUrl, Copy,
                new FileAndChecksum(file, null), null);
        downloadManager.waitForCompletion(singletonList(download));
    }

    // for {@link SnapshotCatalog}
    public void downloadEditions(List<Edition> editions, java.io.File directory) {
        List<Download> downloads = new ArrayList<>();
        for (Edition edition : editions) {
            String editionUrl = edition.getHref() + FORMAT_XML;
            java.io.File file = new java.io.File(directory, edition.getId() + DOT_XML);
            Download download = downloadManager.queueForDownload("RouteConverter Edition: " + edition.getId(),
                    editionUrl, Copy, new FileAndChecksum(file, null), null);
            downloads.add(download);
        }
        downloadManager.waitForCompletion(downloads);
    }

    public void downloadDataSources(List<DataSource> dataSources, java.io.File directory) {
        List<Download> downloads = new ArrayList<>();
        for (DataSource dataSource : dataSources) {
            String datasourceUrl = dataSource.getHref() + formatXmlWithSource();
            java.io.File file = new java.io.File(directory, dataSource.getId() + DOT_XML);
            Download download = downloadManager.queueForDownload("Datasource: " + dataSource.getId(),
                    datasourceUrl, Copy, new FileAndChecksum(file, null), null);
            downloads.add(download);
        }
        downloadManager.waitForCompletion(downloads);
    }

    private static DataSourceService loadDataSource(java.io.File file) throws IOException, JAXBException {
        DataSourceService result = new DataSourceService();
        try (InputStream inputStream = new FileInputStream(file)) {
            result.load(inputStream);
        }
        return result;
    }

    // for {@link SnapshotCatalog}
    public static DataSourceService loadAllDataSources(java.io.File directory) throws IOException, JAXBException {
        DataSourceService result = new DataSourceService();
        List<File> files = collectFiles(directory, DOT_XML);
        for (java.io.File file : files) {
            try (InputStream inputStream = new FileInputStream(file)) {
                result.load(inputStream);
            }
        }
        return result;
    }

    private void scanForFilesMissingInQueue(File directory) throws IOException {
        java.io.File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isFile()) {
                    Downloadable downloadable = dataSourceService.getDownloadable(file);
                    if(downloadable != null) {
                        DataSource dataSource = downloadable.getDataSource();
                        try {
                            addOrUpdateInQueue(dataSource, downloadable);
                        } catch (IllegalArgumentException e) {
                            // one file that cannot be queued must not stop the scan of all others
                            log.warning(format("Cannot add %s to queue: %s", file, e.getMessage()));
                        }
                    } else
                        log.fine("Cannot find downloadable for " + file);
                } else if (file.isDirectory())
                    scanForFilesMissingInQueue(file);
            }
        }
    }

    public void scanForFilesMissingInQueue() throws IOException {
        scanForFilesMissingInQueue(getApplicationDirectory());
    }

    private void addOrUpdateInQueue(DataSource dataSource, Downloadable downloadable)  {
        Action action = Action.valueOf(dataSource.getAction());
        File directory = getApplicationDirectory(dataSource.getDirectory());

        downloadManager.addOrUpdateInQueue(dataSource.getName() + ": " + downloadable.getUri(),
                dataSource.getBaseUrl() + downloadable.getUri(), action,
                FileAndChecksum.forChecksums(queueTarget(action, directory, downloadable.getUri()), downloadable.getChecksums()),
                queueFragments(action, directory, downloadable));
    }

    // visible for testing: where a download rebuilt from the catalog expects its file
    static File queueTarget(Action action, File directory, String uri) {
        if (action.equals(Copy))
            return new File(directory, uri);
        return unpackDirectory(action, directory, uri); // matching queueForDownload
    }

    // visible for testing: where a download rebuilt from the catalog expects its fragments; for Extract
    // and Flatten the directory they are unpacked into, so they are validated where they were written
    static List<FileAndChecksum> queueFragments(Action action, File directory, Downloadable downloadable) {
        return asFragments(unpackDirectory(action, directory, downloadable.getUri()), downloadable.getFragments());
    }

    /**
     * The directory a downloadable is unpacked into, fragment keys are relative to it. Extract adds the
     * directory part of the uri to the data source directory. Flatten doesn't: the elevation tiles, the
     * only Flatten data sources, are written to and read from the data source directory itself, although
     * their uris have a directory part like Region_04/N33W118.hgt.zip.
     */
    static File unpackDirectory(Action action, File directory, String uri) {
        return action.equals(Extract) ? extractDirectory(directory, uri) : directory;
    }

    /**
     * The directory a downloadable of an Extract data source is unpacked into:
     * the data source directory plus the directory part of its uri.
     */
    static File extractDirectory(File directory, String uri) {
        return new File(directory, uri).getParentFile();
    }

    public Download queueForDownload(DataSource dataSource, Downloadable downloadable) {
        Action action = Action.valueOf(dataSource.getAction());
        File directory = getApplicationDirectory(dataSource.getDirectory());
        File target = new File(directory, downloadable.getUri());
        if (action.equals(Extract) || action.equals(Flatten))
            target = ensureDirectory(unpackDirectory(action, directory, downloadable.getUri()));

        return downloadManager.queueForDownload(dataSource.getName() + ": " + downloadable.getUri(),
                dataSource.getBaseUrl() + downloadable.getUri(), action,
                FileAndChecksum.forChecksums(target, downloadable.getChecksums()),
                asFragments(target, downloadable.getFragments()));
    }

    static List<FileAndChecksum> asFragments(File directory, List<Fragment<Downloadable>> fragments) {
        if(fragments == null)
            return null;

        List<FileAndChecksum> result = new ArrayList<>();
        for (Fragment<Downloadable> fragment : fragments) {
            String key = fragment.getKey();
            File target = new File(directory, key);
            result.add(FileAndChecksum.forChecksums(target, fragment.getChecksums()));
        }
        return result;
    }

    private void updateQueueFromDataSources() {
        for(Download download : downloadManager.getModel().getDownloads()) {
            Downloadable downloadable = dataSourceService.getDownloadable(download.getUrl());
            if(downloadable != null) {
                DataSource dataSource = downloadable.getDataSource();
                addOrUpdateInQueue(dataSource, downloadable);
            } else
                log.fine("Cannot find downloadable for " + download.getUrl());
        }
    }
}
