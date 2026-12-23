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

package slash.navigation.zip;

import com.fasterxml.jackson.databind.JsonNode;
import slash.common.io.Files;
import slash.navigation.base.BaseNavigationFormat;
import slash.navigation.base.BaseRoute;
import slash.navigation.base.ContainerWithoutRoutesException;
import slash.navigation.base.ParserContext;
import slash.navigation.base.ProbeTimings;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.base.UnreadableFileException;
import slash.navigation.base.Wgs84Position;
import slash.navigation.common.NavigationPosition;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import static java.lang.Math.max;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static slash.navigation.base.RouteComments.createRouteName;

/**
 * Reads routes from ZIP Archive (.zip) files.
 *
 * @author Christian Pesch
 */

public class ZipFormat extends BaseNavigationFormat<BaseRoute<?, ?>> {
    private static final Logger log = Logger.getLogger(ZipFormat.class.getName());
    private static final int MEGABYTE = 1024 * 1024;
    // readNBytes() needs about twice the entry size while it collects the bytes
    static final int MAXIMUM_ENTRY_SIZE = 64 * MEGABYTE;
    // tests lower it to check the cap without allocating 64 MB
    static volatile int maximumEntrySize = MAXIMUM_ENTRY_SIZE;
    // every archive in an archive takes stack and memory until its entries are read
    static final int MAXIMUM_DEPTH = 10;
    // zeros inflate to 1000 times their size and trying all formats on 60 MB takes about 10 seconds. Photos
    // hardly inflate, the text of real exports 10 to 30 times: the larger of these two limits is out of reach
    static final long MAXIMUM_UNPACKED_SIZE = 2048L * MEGABYTE;
    static final int MAXIMUM_UNPACKED_RATIO = 50;
    // tests lower it to check the limit without unpacking 2 GB
    static volatile long maximumUnpackedSize = MAXIMUM_UNPACKED_SIZE;
    private static final Charset DOS_CHARSET = findDosCharset();
    // the archive being read, shared with the archives in it
    private static final ThreadLocal<ArchiveState> currentArchive = new ThreadLocal<>();
    static {
        System.setProperty("sun.zip.encoding", "default");
    }

    /**
     * @param entryName the only entry that has not been read or null if the ones after it are missing, too
     * @param reason    why not everything has been read
     */
    private record Problem(String entryName, String reason) {
    }

    private static class ArchiveState {
        private final long maximumUnpackedSize;
        private int depth;
        private long unpackedSize;
        private final List<Problem> problems = new ArrayList<>();

        private ArchiveState(long maximumUnpackedSize) {
            this.maximumUnpackedSize = maximumUnpackedSize;
        }

        private boolean isExhausted() {
            return unpackedSize > maximumUnpackedSize;
        }

        private void unpacked(String entryName, long size) {
            if (isExhausted())
                return;
            unpackedSize += size;
            if (isExhausted())
                skipped(null, entryName + " and what follows exceed the limit of " + maximumUnpackedSize / MEGABYTE + " MB for all unpacked entries");
        }

        private void skipped(String entryName, String reason) {
            log.warning("Skipping zip entry " + reason);
            problems.add(new Problem(entryName, reason));
        }
    }

    private static Charset findDosCharset() {
        for (String name : List.of("IBM850", "IBM437")) {
            if (Charset.isSupported(name))
                return Charset.forName(name);
        }
        // garbles umlauts, but reads the entries
        return ISO_8859_1;
    }

    public String getName() {
        return "ZIP Archive (" + getExtension() + ")";
    }

    public String getExtension() {
        return ".zip";
    }

    public int getMaximumPositionCount() {
        throw new UnsupportedOperationException();
    }

    public boolean isSupportsWriting() {
        return false;
    }

    public boolean isSupportsMultipleRoutes() {
       return false;
    }

    public boolean isWritingRouteCharacteristics() {
        throw new UnsupportedOperationException();
    }

    public <P extends NavigationPosition> BaseRoute<?, ?> createRoute(RouteCharacteristics characteristics, String name, List<P> positions) {
        throw new UnsupportedOperationException();
    }

    public void read(InputStream source, ParserContext<BaseRoute<?, ?>> context) throws IOException {
        ArchiveState outerArchive = currentArchive.get();
        File file = context.getFile();
        ArchiveState state = outerArchive != null ? outerArchive :
                new ArchiveState(max(maximumUnpackedSize, file != null ? file.length() * MAXIMUM_UNPACKED_RATIO : 0));
        currentArchive.set(state);
        state.depth++;
        int archiveRouteCountBefore = context.getRoutes().size();
        boolean measuring = ProbeTimings.start(file != null ? file.getName() : "ZIP archive");
        try {
            // a ZIP file of its own is read through its central directory: entry sizes are known
            // even for streamed archives, and a corrupt entry does not end reading the others;
            // nested archives and other sources are read as a stream
            PhotoSidecars photoSidecars = new PhotoSidecars();
            boolean archive;
            if (outerArchive == null && file != null && file.isFile() && getExtension().equals(Files.getExtension(file)))
                archive = readFile(file, state, photoSidecars, context) || readStream(source, state, photoSidecars, context);
            else
                archive = readStream(source, state, photoSidecars, context);
            photoSidecars.removePhotosWithoutCoordinates(context);

            if (context.getRoutes().size() == archiveRouteCountBefore) {
                // archives in an archive leave the reason to the outermost one
                if (archive && outerArchive == null && !state.problems.isEmpty())
                    throw new UnreadableFileException("ZIP archive cannot be read: " + state.problems.get(0).reason());
                // a ZIP archive without routes is reported as unrecognized instead of an empty list
                if (archive)
                    throw new ContainerWithoutRoutesException("No routes in ZIP archive " + source);
                throw new IllegalArgumentException("Not a ZIP archive " + source);
            }
            if (outerArchive == null)
                addWarnings(state, context);
        } finally {
            if (measuring)
                ProbeTimings.finish();
            state.depth--;
            if (outerArchive == null)
                currentArchive.remove();
        }
    }

    // the videos between the photos of an archive are too large as well, but nobody misses them
    private static void addWarnings(ArchiveState state, ParserContext<BaseRoute<?, ?>> context) {
        for (Problem problem : state.problems) {
            if (problem.entryName() == null || context.isKnownExtension(Files.getExtension(problem.entryName())))
                context.addWarning(problem.reason());
        }
    }

    // @return false if the file has no readable central directory, e.g. a partial download
    private boolean readFile(File file, ArchiveState state, PhotoSidecars photoSidecars, ParserContext<BaseRoute<?, ?>> context) throws IOException {
        ZipFile opened;
        try {
            opened = openZipFile(file);
        } catch (ZipException e) {
            log.info("Reading " + file + " as a stream, it has no readable central directory: " + e);
            return false;
        }
        try (ZipFile zipFile = opened) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements() && !state.isExhausted()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory())
                    continue;
                try (InputStream inputStream = zipFile.getInputStream(entry)) {
                    readEntry(asUnicodeName(entry.getName()), inputStream, state, photoSidecars, context);
                } catch (IOException e) {
                    log.warning("Cannot read zip entry " + entry.getName() + " from " + file + ": " + e);
                }
            }
        }
        return true;
    }

    // Windows Explorer writes names with umlauts in a DOS code page, which are not valid as UTF-8
    private static ZipFile openZipFile(File file) throws IOException {
        try {
            return new ZipFile(file);
        } catch (ZipException e) {
            log.info("Cannot open " + file + " with file names in UTF-8, trying " + DOS_CHARSET + ": " + e);
            return new ZipFile(file, DOS_CHARSET);
        }
    }

    /**
     * An archive does not say whether its names are in a DOS code page or in UTF-8 without the UTF-8 flag.
     * Read in the DOS code page none fails, and those that turn out to be valid UTF-8 are UTF-8.
     */
    static String asUnicodeName(String name) {
        try {
            return UTF_8.newDecoder().decode(DOS_CHARSET.newEncoder().encode(CharBuffer.wrap(name))).toString();
        } catch (CharacterCodingException e) {
            return name;
        }
    }

    // @return true if the stream had at least one ZIP entry
    private boolean readStream(InputStream source, ArchiveState state, PhotoSidecars photoSidecars, ParserContext<BaseRoute<?, ?>> context) {
        boolean entries = false;
        try (ZipInputStream zip = new ZipInputStream(source, DOS_CHARSET)) {
            ZipEntry entry;
            while (!state.isExhausted() && (entry = zip.getNextEntry()) != null) {
                entries = true;
                String entryName = asUnicodeName(entry.getName());
                if (state.depth > MAXIMUM_DEPTH) {
                    state.skipped(null, entryName + " is in more than " + MAXIMUM_DEPTH + " archives inside each other");
                    break;
                }
                if (entry.isDirectory())
                    continue;
                try {
                    readEntry(entryName, zip, state, photoSidecars, context);
                    skipRemainder(entryName, zip, state);
                } catch (IOException e) {
                    // log the damaged entry; after invalid DEFLATE data the stream usually cannot find
                    // the next entry either, which the catch below reports
                    log.warning("Cannot read zip entry " + entry.getName() + " from " + source + ": " + e);
                }
            }
        } catch (IOException e) {
            // a stream cannot skip a corrupt entry: the entries after it are lost
            log.warning("Cannot read further zip entries from " + source + ": " + e);
        }
        return entries;
    }

    // unlike closeEntry() this counts what an entry larger than the cap unpacks to
    private static void skipRemainder(String entryName, ZipInputStream zip, ArchiveState state) throws IOException {
        byte[] buffer = new byte[8 * 1024];
        int count;
        while (!state.isExhausted() && (count = zip.read(buffer)) != -1)
            state.unpacked(entryName, count);
    }

    // reads the whole entry so that every format probe can reset() to its start: streamed archives
    // like Google Takeout carry the size in a data descriptor after the data, so ZipInputStream
    // reports -1 and a mark() derived from it broke reset() after 8 KB
    private void readEntry(String entryName, InputStream inputStream, ArchiveState state, PhotoSidecars photoSidecars,
                           ParserContext<BaseRoute<?, ?>> context) throws IOException {
        byte[] bytes;
        try {
            bytes = inputStream.readNBytes(maximumEntrySize + 1);
        } catch (OutOfMemoryError e) {
            state.skipped(entryName, entryName + " needs more memory than available");
            return;
        }
        state.unpacked(entryName, bytes.length);
        if (state.isExhausted())
            return;
        if (bytes.length > maximumEntrySize) {
            state.skipped(entryName, entryName + " is larger than the limit of " + maximumEntrySize / MEGABYTE + " MB");
            return;
        }

        // photo sidecars are recognized by their content and never probed as navigation files
        JsonNode sidecar = PhotoSidecars.parseSidecar(entryName, bytes);
        if (sidecar != null) {
            photoSidecars.addSidecar(entryName, sidecar);
            return;
        }

        ProbeTimings.startEntry(entryName);
        long entryStartNanos = System.nanoTime();
        try {
            int routeCountBefore = context.getRoutes().size();
            context.parse(new ByteArrayInputStream(bytes), context.getStartDate(), Files.getExtension(entryName));
            List<BaseRoute<?, ?>> routes = context.getRoutes();
            List<BaseRoute<?, ?>> entryRoutes = routes.subList(routeCountBefore, routes.size());
            nameAfterEntry(entryRoutes, entryName, context);
            removeArchiveAsOrigin(entryRoutes, context.getFile());
            if (PhotoSidecars.isPhoto(entryName))
                photoSidecars.addPhotoRoutes(entryName, entryRoutes);
        } catch (Exception | OutOfMemoryError e) {
            // one entry that no format can read must not end reading the archive
            log.info("Cannot read zip entry " + entryName + ": " + e);
        } finally {
            ProbeTimings.endEntry(System.nanoTime() - entryStartNanos);
        }
    }

    /**
     * Names the position lists of an entry after the entry when the format found no name or,
     * reading from the archive's file, took the archive's name: the daily GPS files of a Google
     * Takeout archive become gps_location_2024-01-09 instead of an unnamed list
     */
    static void nameAfterEntry(List<BaseRoute<?, ?>> routes, String entryName, ParserContext<BaseRoute<?, ?>> context) {
        String archiveName = context.getFile() != null ? removeExtension(context.getFile().getName()) : null;
        String name = removeExtension(entryName.substring(Math.max(entryName.lastIndexOf('/'), entryName.lastIndexOf('\\')) + 1));
        for (BaseRoute<?, ?> route : routes) {
            String routeName = route.getName();
            // CSV and other formats derive "first to last" from the descriptions when they have no name
            if (routeName == null || routeName.isBlank() || routeName.equals(archiveName) ||
                    routeName.equals(createRouteName(route.getPositions())))
                route.setName(name);
        }
    }

    /**
     * A photo keeps the file it was read from as its origin, which is rewritten when the photo is saved or
     * tagged. For a photo in an archive that file is the archive itself, which must never be rewritten.
     */
    private static void removeArchiveAsOrigin(List<BaseRoute<?, ?>> routes, File archive) {
        if (archive == null)
            return;
        for (BaseRoute<?, ?> route : routes) {
            for (NavigationPosition position : route.getPositions()) {
                if (position instanceof Wgs84Position wgs84Position && archive.equals(wgs84Position.getOrigin(File.class)))
                    wgs84Position.setOrigin(null);
            }
        }
    }

    private static String removeExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    public void write(BaseRoute<?, ?> route, OutputStream target, int startIndex, int endIndex) throws IOException {
        throw new UnsupportedOperationException();
    }
}
