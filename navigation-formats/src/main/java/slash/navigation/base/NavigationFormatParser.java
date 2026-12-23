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

package slash.navigation.base;

import slash.common.io.NotClosingUnderlyingInputStream;
import slash.common.type.CompactCalendar;
import slash.navigation.bcr.BcrFormat;
import slash.navigation.copilot.CoPilotFormat;
import slash.navigation.excel.MicrosoftExcel2008Format;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gpx.GpxFormat;
import slash.navigation.itn.TomTomRouteFormat;
import slash.navigation.kml.Kml22Format;
import slash.navigation.kml.KmzFormat;
import slash.navigation.nmn.NmnFormat;
import slash.navigation.photo.PhotoFormat;
import slash.navigation.tcx.TcxFormat;
import slash.navigation.zip.ZipFormat;

import java.io.*;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;

import static java.io.File.createTempFile;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.String.format;
import static slash.common.io.Directories.getTemporaryDirectory;
import static slash.common.io.Files.getExtension;
import static slash.common.io.Files.toUrl;
import static slash.common.io.Transfer.UTF8_ENCODING;
import static slash.common.io.Transfer.ceiling;
import static slash.common.io.Transfer.trim;
import static slash.common.type.CompactCalendar.UTC;
import static slash.common.type.CompactCalendar.fromCalendar;
import static slash.navigation.base.NavigationFormatConverter.asFormat;
import static slash.navigation.base.NavigationFormatConverter.convertRoute;
import static slash.navigation.base.RouteComments.*;
import static slash.navigation.url.GoogleMapsUrlFormat.isGoogleMapsProfileUrl;
import static slash.navigation.url.UrlFormat.isFollowedUrl;

/**
 * Parses byte streams with navigation information via {@link NavigationFormat} classes.
 *
 * @author Christian Pesch
 */

public class NavigationFormatParser {
    private static final Logger log = Logger.getLogger(NavigationFormatParser.class.getName());
    public static final int TOTAL_BUFFER_SIZE = 1024 * 1024;
    private static final int CHUNK_BUFFER_SIZE = 8 * 1024;

    /** Limits for URLs followed while reading, i.e. Internet Shortcuts and KML network links. */
    public static final int FOLLOWED_URL_CONNECT_TIMEOUT_MILLIS = 10 * 1000;
    public static final int FOLLOWED_URL_READ_TIMEOUT_MILLIS = 30 * 1000;
    public static final int FOLLOWED_URL_MAXIMUM_SIZE = 64 * 1024 * 1024;
    /** A followed URL may lead to further URLs; deeper chains and loops are declined. */
    public static final int FOLLOWED_URL_MAXIMUM_DEPTH = 3;

    private final NavigationFormatRegistry navigationFormatRegistry;
    private final int followedUrlConnectTimeoutMillis;
    private final int followedUrlReadTimeoutMillis;
    private final int followedUrlMaximumSize;
    private final List<NavigationFormatParserListener> listeners = new CopyOnWriteArrayList<>();

    public NavigationFormatParser(NavigationFormatRegistry navigationFormatRegistry) {
        this(navigationFormatRegistry, FOLLOWED_URL_CONNECT_TIMEOUT_MILLIS, FOLLOWED_URL_READ_TIMEOUT_MILLIS, FOLLOWED_URL_MAXIMUM_SIZE);
    }

    public NavigationFormatParser(NavigationFormatRegistry navigationFormatRegistry,
                                  int followedUrlConnectTimeoutMillis, int followedUrlReadTimeoutMillis,
                                  int followedUrlMaximumSize) {
        this.navigationFormatRegistry = navigationFormatRegistry;
        this.followedUrlConnectTimeoutMillis = followedUrlConnectTimeoutMillis;
        this.followedUrlReadTimeoutMillis = followedUrlReadTimeoutMillis;
        // readNBytes(limit + 1) below must not overflow
        this.followedUrlMaximumSize = min(followedUrlMaximumSize, Integer.MAX_VALUE - 1);
    }

    public NavigationFormatRegistry getNavigationFormatRegistry() {
        return navigationFormatRegistry;
    }

    public void addNavigationFileParserListener(NavigationFormatParserListener listener) {
        listeners.add(listener);
    }

    public void removeNavigationFileParserListener(NavigationFormatParserListener listener) {
        listeners.remove(listener);
    }

    // The probing loop below shares one ParserContext across every candidate format, so all
    // candidates need a single common route ceiling for the duration of the probe - each
    // format's own narrower R is exactly a BaseRoute<?, ?>, so the widening is sound even
    // though javac cannot verify it across independently-typed NavigationFormat<?> instances.
    // NavigationFormatRegistry.widen() owns that single unchecked cast for formats it hands out;
    // the loop below reuses it to widen the public read(..., List<? extends NavigationFormat<?>>) API's
    // caller-supplied lists (e.g. from tests), which are not necessarily registry instances, so
    // no additional unchecked cast is introduced here.
    private static List<NavigationFormat<BaseRoute<?, ?>>> widen(List<? extends NavigationFormat<?>> formats) {
        List<NavigationFormat<BaseRoute<?, ?>>> result = new ArrayList<>(formats.size());
        for (NavigationFormat<?> format : formats)
            result.add(NavigationFormatRegistry.widen(format));
        return result;
    }

    // MultipleRoutesFormat<?> is a distinct interface from NavigationFormat<?> (adds write(List<R>, ...)),
    // so NavigationFormatRegistry.widen() cannot be reused for it; this single remaining cast widens a
    // write()-only format argument supplied by the caller, unrelated to the registry's read-path lists.
    @SuppressWarnings("unchecked")
    private static MultipleRoutesFormat<BaseRoute<?, ?>> widen(MultipleRoutesFormat<?> format) {
        return (MultipleRoutesFormat<BaseRoute<?, ?>>) format;
    }

    private void notifyReading(NavigationFormat<BaseRoute<?, ?>> format) {
        for (NavigationFormatParserListener listener : listeners) {
            listener.reading(format);
        }
    }

    private List<Integer> getPositionCounts(List<BaseRoute<?, ?>> routes) {
        List<Integer> positionCounts = new ArrayList<>();
        for (BaseRoute<?, ?> route : routes)
            // guard against strange effects in tests only
            if (route != null)
                positionCounts.add(route.getPositionCount());
        return positionCounts;
    }

    // outcome of trying a single candidate format against the shared buffer, shared by both
    // probe loops below (internalRead and bufferedInternalRead) since only what happens after
    // a MATCHED/DECLINED-with-reset-failure result differs between them (rc/RouteConverter#194)
    // EMPTY_CONTAINER: a container format such as ZIP recognized the file, but no entry had routes
    // UNREADABLE: the format recognized the file as its own but cannot read it, see UnreadableFileException
    private enum ProbeOutcome { MATCHED, READ, DECLINED, EMPTY_CONTAINER, UNREADABLE }

    private ProbeOutcome probeFormat(NavigationFormat<BaseRoute<?, ?>> format, InputStream buffer,
                                     ParserContext<BaseRoute<?, ?>> context, int routeCountBefore,
                                     Consumer<UnreadableFileException> unreadable) {
        notifyReading(format);

        log.fine(format("Trying to read with %s", format));
        boolean declined = false;
        UnreadableFileException failure = null;
        long startNanos = System.nanoTime();
        try {
            format.read(buffer, context);
        } catch (ContainerWithoutRoutesException e) {
            log.fine(format("Container without routes for %s: %s", format, e.getMessage()));
            return ProbeOutcome.EMPTY_CONTAINER;
        } catch (UnreadableFileException e) {
            // unlike a decline this is worth a line in the log: the file was recognized but is damaged
            log.info(format("Recognized by %s but cannot read: %s", format, e.getMessage()));
            failure = e;
        } catch (Exception e) {
            // probing tries every candidate format in turn, so a format declining a file it does
            // not handle (e.g. Gpx11Format on a GPX 1.0 file, before Gpx10Format reads it) is normal
            // control flow, not an error - keep it at fine so it does not raise a false alarm
            log.fine(format("Cannot read with %s, trying next format: %s", format, e));
            declined = true;
        } finally {
            ProbeTimings.recordProbe(format, System.nanoTime() - startNanos);
        }

        // routes a format salvaged before it gave up still count as read
        if (context.getRoutes().size() > routeCountBefore) {
            context.addFormat(format);
            return ProbeOutcome.MATCHED;
        }
        if (failure != null) {
            unreadable.accept(failure);
            return ProbeOutcome.UNREADABLE;
        }
        return declined ? ProbeOutcome.DECLINED : ProbeOutcome.READ;
    }

    // reads an entry of a container such as a ZIP archive: unlike a file of its own, an entry no
    // format reads routes from names no format, so the settings and README files of a Google
    // Takeout archive do not turn the archive's format into a mix reported as GPX 1.1
    private void internalRead(InputStream buffer, List<NavigationFormat<BaseRoute<?, ?>>> formats, ParserContext<BaseRoute<?, ?>> context) throws IOException {
        int routeCountBefore = context.getRoutes().size();

        try {
            for (NavigationFormat<BaseRoute<?, ?>> format : formats) {
                // an entry no format can read is skipped like an entry no format recognizes
                ProbeOutcome outcome = probeFormat(format, buffer, context, routeCountBefore, failure -> { });
                if (outcome == ProbeOutcome.MATCHED || outcome == ProbeOutcome.EMPTY_CONTAINER)
                    break;

                try {
                    buffer.reset();
                } catch (IOException e) {
                    log.severe("Cannot reset() stream to mark() (probe cap " + TOTAL_BUFFER_SIZE + " bytes): " + e.getLocalizedMessage());
                    break;
                }
            }
        } finally {
            buffer.close();
        }
    }

    public ParserResult read(File source, List<? extends NavigationFormat<?>> formats) throws IOException {
        log.info("Reading '" + source.getAbsolutePath() + "' by " + formats.size() + " formats");
        return read(() -> openFileInputStream(source), markSizeFor(source.length()), extractStartDate(source), source, widen(formats));
    }

    private static InputStream openFileInputStream(File source) {
        try {
            return new FileInputStream(source);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public ParserResult read(File source) throws IOException {
        return read(source, getNavigationFormatRegistry().getReadFormatsForExtension(getExtension(source)));
    }

    private NavigationFormat<BaseRoute<?, ?>> determineFormat(List<BaseRoute<?, ?>> routes, NavigationFormat<BaseRoute<?, ?>> preferredFormat) {
        NavigationFormat<BaseRoute<?, ?>> result = preferredFormat;
        for (BaseRoute<?, ?> route : routes) {
            // more than one route: the same result
            if (result.equals(route.getFormat()))
                continue;

            // result is capable of storing multiple routes
            if (result.isSupportsMultipleRoutes())
                continue;

            // result from GPSBabel-based format which allows only one route but is represented by GPX 1.0
            if (((NavigationFormat<?>) result) instanceof GpxBackedFormat)
                continue;

            // default for multiple routes is GPX 1.1
            result = NavigationFormatRegistry.widen(new Gpx11Format());
        }
        return result;
    }

    /**
     * The format to report for what was read: normally the format that read the source. A ZIP
     * archive is only a container - its entries were read by other formats, which the nested
     * parse recorded after it - so when every entry was read by the same format, that format is
     * reported instead of falling back to GPX 1.1 for the container; a garble-tolerant variant
     * counts as the format it extends. Mixed entries keep the container, which {@link #determineFormat} turns into GPX 1.1 as before.
     * So do entries whose format cannot store what was read: several position lists in a format for one
     * list would lose all but the selected one when saved, and a photo can only be written to its own file.
     */
    static NavigationFormat<BaseRoute<?, ?>> preferredFormat(List<NavigationFormat<BaseRoute<?, ?>>> formats, int routeCount) {
        NavigationFormat<BaseRoute<?, ?>> first = formats.get(0);
        if (!(((NavigationFormat<?>) first) instanceof ZipFormat))
            return first;

        NavigationFormat<BaseRoute<?, ?>> entryFormat = null;
        Set<Class<?>> entryFormatClasses = new HashSet<>();
        for (NavigationFormat<BaseRoute<?, ?>> format : formats) {
            if (((NavigationFormat<?>) format) instanceof ZipFormat)
                continue;
            // a garble-tolerant variant reads the same format as the class it extends
            boolean garble = format instanceof GarbleNavigationFormat;
            entryFormatClasses.add(garble ? format.getClass().getSuperclass() : format.getClass());
            if (entryFormat == null || (entryFormat instanceof GarbleNavigationFormat && !garble))
                entryFormat = format;
        }
        if (entryFormatClasses.size() != 1 || ((NavigationFormat<?>) entryFormat) instanceof PhotoFormat ||
                routeCount > 1 && !entryFormat.isSupportsMultipleRoutes())
            return first;
        return entryFormat;
    }

    private void commentRoutes(List<BaseRoute<?, ?>> routes) {
        commentRoutePositions(routes);
        for (BaseRoute<?, ?> route : routes) {
            commentRouteName(route);
        }
    }

    private void commentRoute(BaseRoute<?, ?> route) {
        commentPositions(route.getPositions());
        commentRouteName(route);
    }

    private ParserResult createResult(ParserContext<BaseRoute<?, ?>> context, UnreadableFileException failure) throws IOException {
        List<BaseRoute<?, ?>> source = context.getRoutes();
        // if (source != null && source.size() > 0) {
        if (source != null && !context.getFormats().isEmpty()) {
            NavigationFormat<BaseRoute<?, ?>> format = determineFormat(source, preferredFormat(context.getFormats(), source.size()));
            List<BaseRoute<?, ?>> destination = convertRoute(source, format);
            log.info("Detected '" + format.getName() + "' with " + destination.size() + " route(s) and " +
                    getPositionCounts(destination) + " positions");
            if (destination.isEmpty())
                destination.add(format.createRoute(RouteCharacteristics.Route, null, new ArrayList<>()));
            commentRoutes(destination);
            return new ParserResult(FormatAndRoutes.of(format, destination), context.getWarnings());
        } else if (failure != null) {
            log.info("Cannot read: " + failure.getMessage());
            return ParserResult.failed(failure);
        } else
            return new ParserResult(null);
    }

    private class InternalParserContext extends ParserContextImpl<BaseRoute<?, ?>> {
        // the URLs currently being followed, outermost first: nested parse(String) calls run on this context
        private final Deque<String> followedUrls = new ArrayDeque<>();
        // several links often lead to the same server: wait only once for one that does not answer
        private final Set<String> silentServers = new HashSet<>();

        InternalParserContext(File file, CompactCalendar startDate) {
            super(file, startDate);
        }

        public boolean isKnownExtension(String extension) {
            return getNavigationFormatRegistry().getExtensions().contains(extension);
        }

        public void parse(InputStream inputStream, CompactCalendar startDate, String preferredExtension) throws IOException {
            internalSetStartDate(startDate);
            internalRead(inputStream, getNavigationFormatRegistry().getReadFormatsForExtension(preferredExtension), this);
        }

        public void parse(String urlString) throws IOException {
            String trimmed = trim(urlString);
            if (!isFollowedUrl(trimmed))
                throw new IOException(format("Cannot follow '%s': only http and https addresses are followed", urlString));
            // not toUrl(): it turns an address with invalid characters into a local file
            URL url = URI.create(trimmed).toURL();

            // a server can answer with a shortcut or KML network link that leads back to itself
            String key = url.toExternalForm();
            if (followedUrls.contains(key))
                throw new IOException(format("Cannot follow '%s': it leads back to itself", url));
            if (followedUrls.size() >= FOLLOWED_URL_MAXIMUM_DEPTH)
                throw new IOException(format("Cannot follow '%s': more than %d URLs in a row", url, FOLLOWED_URL_MAXIMUM_DEPTH));
            if (silentServers.contains(url.getAuthority()))
                throw new IOException(format("Cannot follow '%s': the server did not answer before", url));

            followedUrls.push(key);
            try {
                byte[] bytes = readFollowedUrl(url);
                log.info("Reading '" + url + "' with " + bytes.length + " bytes");
                internalSetStartDate(extractStartDate(url));
                bufferedInternalRead(() -> new ByteArrayInputStream(bytes), markSizeFor(bytes.length), getNavigationFormatRegistry().getReadFormats(), this);
            } catch (SocketTimeoutException e) {
                silentServers.add(url.getAuthority());
                throw e;
            } finally {
                followedUrls.pop();
            }
        }
    }

    // a followed URL is not chosen by the user, so it must neither hang nor fill the memory
    private byte[] readFollowedUrl(URL url) throws IOException {
        URLConnection connection = url.openConnection();
        connection.setConnectTimeout(followedUrlConnectTimeoutMillis);
        connection.setReadTimeout(followedUrlReadTimeoutMillis);
        try (InputStream inputStream = connection.getInputStream()) {
            long declared = connection.getContentLengthLong();
            if (declared > followedUrlMaximumSize)
                throw new IOException(format("Cannot read '%s': %d bytes exceed the limit of %d bytes", url, declared, followedUrlMaximumSize));
            byte[] bytes = inputStream.readNBytes(followedUrlMaximumSize + 1);
            if (bytes.length > followedUrlMaximumSize)
                throw new IOException(format("Cannot read '%s': more than %d bytes", url, followedUrlMaximumSize));
            return bytes;
        }
    }

    private ParserResult read(Supplier<InputStream> source, int readBufferSize, CompactCalendar startDate, File file,
                              List<NavigationFormat<BaseRoute<?, ?>>> formats) throws IOException {
        log.fine("Reading with a buffer of " + readBufferSize + " bytes by " + formats.size() + " formats");
        ParserContext<BaseRoute<?, ?>> context = new InternalParserContext(file, startDate);
        UnreadableFileException failure = bufferedInternalRead(source, readBufferSize, formats, context);
        return createResult(context, failure);
    }

    /**
     * Returns the mark() size for probing a source of the given length: the
     * length itself for sources up to {@link #TOTAL_BUFFER_SIZE} - so their end
     * stays inside the mark and reset() between all format attempts succeeds -
     * and the cap for larger ones, so opening a big file does not buffer it
     * completely into the heap and a length above 2 GiB cannot overflow the
     * int mark size into a negative value.
     */
    static int markSizeFor(long length) {
        return (int) min(max(length, 0L), (long) TOTAL_BUFFER_SIZE);
    }

    /**
     * Opens the source and marks past its end, capped at {@link #TOTAL_BUFFER_SIZE}, so
     * reset() between format attempts succeeds unless a format reads past the cap - in which
     * case the candidate that overran the cap is skipped and probing re-opens a fresh stream
     * from {@code source} to continue with the remaining candidates (rc/RouteConverter#188).
     * A {@code source} that cannot be re-opened (e.g. a one-shot {@link InputStream}) returns
     * {@code null} on its second call, which stops probing exactly as a failed reset() used to.
     *
     * @return if no format read a route: why the first format that recognized the source could
     * not read it, or {@code null} if none recognized it
     */
    private UnreadableFileException bufferedInternalRead(Supplier<InputStream> source, int markSize, List<NavigationFormat<BaseRoute<?, ?>>> formats,
                                      ParserContext<BaseRoute<?, ?>> context) throws IOException {
        int routeCountBefore = context.getRoutes().size();
        NavigationFormat<BaseRoute<?, ?>> firstSuccessfulFormat = null;
        // the formats are in the order of preference, so the first that recognized the source explains best
        List<UnreadableFileException> failures = new ArrayList<>();

        NotClosingUnderlyingInputStream buffer = openAndMark(getStream(source), markSize);
        try {
            for (NavigationFormat<BaseRoute<?, ?>> format : formats) {
                ProbeOutcome outcome = probeFormat(format, buffer, context, routeCountBefore, failures::add);
                if (outcome == ProbeOutcome.MATCHED)
                    break;
                // a ZIP archive without routes is no file of another format: report it as unrecognized,
                // unless it is an empty position list of a format that is a ZIP archive itself
                if (outcome == ProbeOutcome.EMPTY_CONTAINER) {
                    if (!isZipBasedFormat(firstSuccessfulFormat))
                        firstSuccessfulFormat = null;
                    break;
                }
                // nor is one whose entries could not be read, the reason is reported below
                if (outcome == ProbeOutcome.UNREADABLE && ((NavigationFormat<?>) format) instanceof ZipFormat)
                    break;
                // if no route has been read, take the first that didn't throw an exception - but
                // never ZipFormat: it is a container, not a route format, and createRoute() always
                // throws, so falling back to an empty-result ZIP would crash createResult() instead
                // of correctly reporting "nothing detected"
                if (outcome == ProbeOutcome.READ && firstSuccessfulFormat == null && !(((NavigationFormat<?>) format) instanceof ZipFormat))
                    firstSuccessfulFormat = format;

                try {
                    buffer.reset();
                } catch (IOException e) {
                    // the candidate above read past the mark cap, so this buffer's mark is gone - that
                    // only invalidates the candidate that overran it, not the remaining candidates, so
                    // re-open a fresh stream and keep probing instead of aborting the whole loop
                    log.warning("Cannot reset() stream to mark() (probe cap " + TOTAL_BUFFER_SIZE +
                            " bytes), reopening for the next candidate: " + e.getLocalizedMessage());

                    InputStream reopened;
                    try {
                        reopened = source.get();
                    } catch (RuntimeException reopenFailure) {
                        log.severe("Cannot reopen stream after failed reset(): " + reopenFailure.getLocalizedMessage());
                        break;
                    }
                    if (reopened == null) {
                        log.severe("Cannot reopen stream after failed reset(): no source left to reopen from");
                        break;
                    }

                    buffer.closeUnderlyingInputStream();
                    buffer = openAndMark(reopened, markSize);
                }
            }
        } finally {
            buffer.closeUnderlyingInputStream();
        }

        if (!context.getRoutes().isEmpty() || !context.getFormats().isEmpty())
            return null;
        // a format that recognized the source but cannot read it is a better answer than an empty
        // route from the first format that merely did not throw
        if (!failures.isEmpty())
            return failures.get(0);
        if (firstSuccessfulFormat != null)
            context.addFormat(firstSuccessfulFormat);
        return null;
    }

    private static boolean isZipBasedFormat(NavigationFormat<?> format) {
        return format instanceof KmzFormat || format instanceof MicrosoftExcel2008Format;
    }

    private static InputStream getStream(Supplier<InputStream> source) throws IOException {
        try {
            return source.get();
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private static NotClosingUnderlyingInputStream openAndMark(InputStream raw, int markSize) {
        NotClosingUnderlyingInputStream buffer = new NotClosingUnderlyingInputStream(new BufferedInputStream(raw, CHUNK_BUFFER_SIZE));
        buffer.mark(markSize + CHUNK_BUFFER_SIZE * 2);
        return buffer;
    }

    /**
     * A {@link Supplier} for a source that can only be read once, e.g. a caller-supplied
     * {@link InputStream} that cannot be re-opened: returns {@code source} on the first call
     * and {@code null} on every call after, signalling "cannot recover" to the probe loop.
     */
    private static Supplier<InputStream> oneShot(InputStream source) {
        InputStream[] holder = {source};
        return () -> {
            InputStream result = holder[0];
            holder[0] = null;
            return result;
        };
    }

    public ParserResult read(String source) throws IOException {
        return read(new ByteArrayInputStream(source.getBytes(UTF8_ENCODING)));
    }

    public ParserResult read(InputStream source) throws IOException {
        return read(source, getNavigationFormatRegistry().getReadFormats());
    }

    public ParserResult read(InputStream source, List<? extends NavigationFormat<?>> formats) throws IOException {
        return read(oneShot(source), TOTAL_BUFFER_SIZE, null, null, widen(formats));
    }

    private CompactCalendar extractStartDate(File file) {
        Calendar startDate = Calendar.getInstance(UTC);
        startDate.setTimeInMillis(file.lastModified());
        return fromCalendar(startDate);
    }

    private File extractFile(URL url) throws IOException {
        try {
            if (url.getProtocol().equals("file")) {
                return new File(url.toURI());
            } else
                return null;
        } catch (URISyntaxException e) {
            throw new IOException("Cannot determine file from URL: " + e);
        }
    }

    private CompactCalendar extractStartDate(URL url) throws IOException {
        File file = extractFile(url);
        if (file != null) {
            return extractStartDate(file);
        } else
            return null;
    }

    private BaseUrlParsingFormat getUrlParsingFormat(String url) {
        for(BaseUrlParsingFormat format : getNavigationFormatRegistry().getUrlParsingFormats()) {
            if(format.findURL(url) != null)
                return format;
        }
        return null;
    }

    public ParserResult read(URL url, List<? extends NavigationFormat<?>> formats) throws IOException {
        BaseUrlParsingFormat urlParsingFormat = getUrlParsingFormat(url.toExternalForm());
        if(urlParsingFormat != null) {
            List<NavigationFormat<?>> readFormats = new ArrayList<>(formats);
            readFormats.add(0, urlParsingFormat);
            byte[] bytes = url.toExternalForm().getBytes();
            return read(() -> new ByteArrayInputStream(bytes), bytes.length, null, null, widen(readFormats));
        }

        if (isGoogleMapsProfileUrl(url)) {
            url = toUrl(url.toExternalForm() + "&output=kml");
            List<NavigationFormat<?>> withKml = new ArrayList<>(formats);
            withKml.add(0, new Kml22Format());
            formats = withKml;
        }

        // read the whole response into memory so the exact size drives the mark()
        // read limit; a fixed guess smaller than the content broke reset() between
        // format attempts for catalog files larger than the default buffer
        try (InputStream inputStream = url.openStream()) {
            byte[] bytes = inputStream.readAllBytes();
            log.info("Reading '" + url + "' with " + bytes.length + " bytes");
            return read(() -> new ByteArrayInputStream(bytes), bytes.length, extractStartDate(url), extractFile(url), widen(formats));
        }
    }

    public ParserResult read(URL url) throws IOException {
        return read(url, getNavigationFormatRegistry().getReadFormatsForExtension(getExtension(url)));
    }


    public static int getNumberOfFilesToWriteFor(BaseRoute<?, ?> route, NavigationFormat<?> format, boolean duplicateFirstPosition) {
        return ceiling(route.getPositionCount() + (duplicateFirstPosition ? 1 : 0), format.getMaximumPositionCount(), true);
    }

    private void write(BaseRoute<?, ?> route, NavigationFormat<BaseRoute<?, ?>> format,
                       boolean duplicateFirstPosition,
                       boolean ignoreMaximumPositionCount,
                       ParserCallback parserCallback,
                       OutputStream... targets) throws IOException {
        log.info("Writing '" + format.getName() + "' position lists with 1 route and " + route.getPositionCount() + " positions");

        BaseRoute<?, ?> routeToWrite = asFormat(route, format);
        commentRoute(routeToWrite);
        preprocessRoute(routeToWrite, format, duplicateFirstPosition, parserCallback);

        int positionsToWrite = routeToWrite.getPositionCount();
        int writeInOneChunk = format.getMaximumPositionCount();

        // check if the positions to write fit within the given files
        if (positionsToWrite > targets.length * writeInOneChunk) {
            if (ignoreMaximumPositionCount)
                writeInOneChunk = positionsToWrite;
            else
                throw new IOException("Found " + positionsToWrite + " positions, " + format.getName() +
                        " format may only contain " + writeInOneChunk + " positions in one position list.");
        }

        int startIndex = 0;
        for (int i = 0; i < targets.length; i++) {
            OutputStream target = targets[i];
            int endIndex = min(startIndex + writeInOneChunk, positionsToWrite);
            renameRoute(route, routeToWrite, startIndex, endIndex, i, targets);
            format.write(routeToWrite, target, startIndex, endIndex);
            log.info("Wrote position list from " + startIndex + " to " + endIndex);
            startIndex += writeInOneChunk;
        }

        postProcessRoute(routeToWrite, format, duplicateFirstPosition);
    }

    public void write(BaseRoute<?, ?> route, NavigationFormat<?> format, File target) throws IOException {
        write(route, format, false, false, null, target);
    }

    public void write(BaseRoute<?, ?> route, NavigationFormat<?> format,
                      boolean duplicateFirstPosition,
                      boolean ignoreMaximumPositionCount,
                      ParserCallback parserCallback,
                      File... targets) throws IOException {
        NavigationFormat<BaseRoute<?, ?>> anyFormat = NavigationFormatRegistry.widen(format);
        // PhotoFormat modifies target in place since it needs the image date
        if (format instanceof PhotoFormat)
            write(route, anyFormat, duplicateFirstPosition, ignoreMaximumPositionCount, parserCallback, new OutputStream[targets.length]);
        else
            writeToFiles(targets, streams ->
                    write(route, anyFormat, duplicateFirstPosition, ignoreMaximumPositionCount, parserCallback, streams));
        for (File target : targets)
            log.info("Wrote '" + target.getAbsolutePath() + "'");
    }


    private <P extends BaseNavigationPosition> void preprocessRoute(BaseRoute<P, ?> routeToWrite, NavigationFormat<BaseRoute<?, ?>> format,
                                 boolean duplicateFirstPosition,
                                 ParserCallback parserCallback) {
        NavigationFormat<?> anyFormat = format;
        if (anyFormat instanceof NmnFormat)
            routeToWrite.removeDuplicates();
        if (anyFormat instanceof NmnFormat nmnFormat && duplicateFirstPosition) {
            P position = nmnFormat.getDuplicateFirstPosition(routeToWrite);
            if (position != null)
                routeToWrite.add(0, position);
        }
        if (anyFormat instanceof CoPilotFormat coPilotFormat && duplicateFirstPosition) {
            P position = coPilotFormat.getDuplicateFirstPosition(routeToWrite);
            if (position != null)
                routeToWrite.add(0, position);
        }
        if (anyFormat instanceof TcxFormat)
            routeToWrite.ensureIncreasingTime();
        if (parserCallback != null)
            parserCallback.process(routeToWrite, format);
    }

    private void renameRoute(BaseRoute<?, ?> route, BaseRoute<?, ?> routeToWrite, int startIndex, int endIndex, int trackIndex, OutputStream... targets) {
        // gives splitted TomTomRoute and SimpleRoute routes a more useful name for the fragment
        if (route.getFormat() instanceof TomTomRouteFormat || route.getFormat() instanceof SimpleFormat ||
                route.getFormat() instanceof GpxFormat && routeToWrite.getFormat() instanceof BcrFormat) {
            String name = createRouteName(routeToWrite.getPositions().subList(startIndex, endIndex));
            if (targets.length > 1)
                name = "Track" + (trackIndex + 1) + ": " + name;
            routeToWrite.setName(name);
        }
    }

    private void postProcessRoute(BaseRoute<?, ?> routeToWrite, NavigationFormat<BaseRoute<?, ?>> format, boolean duplicateFirstPosition) {
        NavigationFormat<?> anyFormat = format;
        if ((anyFormat instanceof NmnFormat || anyFormat instanceof CoPilotFormat) && duplicateFirstPosition)
            routeToWrite.remove(0);
    }


    public void write(List<BaseRoute<?, ?>> routes, MultipleRoutesFormat<?> format, File target) throws IOException {
        log.info("Writing '" + format.getName() + "' with " + routes.size() + " routes and " +
                getPositionCounts(routes) + " positions");

        MultipleRoutesFormat<BaseRoute<?, ?>> anyFormat = widen(format);
        List<BaseRoute<?, ?>> routesToWrite = new ArrayList<>(routes.size());
        for (BaseRoute<?, ?> route : routes) {
            BaseRoute<?, ?> routeToWrite = asFormat(route, anyFormat);
            commentRoute(routeToWrite);
            preprocessRoute(routeToWrite, anyFormat, false, null);
            routesToWrite.add(routeToWrite);
            postProcessRoute(routeToWrite, anyFormat, false);
        }

        writeToFiles(new File[]{target}, streams -> anyFormat.write(routesToWrite, streams[0]));
        log.info("Wrote '" + target.getAbsolutePath() + "'");
    }

    private interface StreamsWriter {
        void write(OutputStream[] streams) throws IOException;
    }

    /**
     * Writes to temporary files first and copies them to the targets only after everything has been
     * written: a format that fails halfway must not leave an existing target empty. Copying instead of
     * moving keeps the permissions of the targets and follows symbolic links.
     */
    private static void writeToFiles(File[] targets, StreamsWriter writer) throws IOException {
        File[] temporaryFiles = new File[targets.length];
        OutputStream[] streams = new OutputStream[targets.length];
        try {
            try {
                for (int i = 0; i < targets.length; i++) {
                    temporaryFiles[i] = createTempFile("write", ".tmp", getTemporaryDirectory());
                    streams[i] = new FileOutputStream(temporaryFiles[i]);
                }
                writer.write(streams);
            } finally {
                for (OutputStream stream : streams)
                    if (stream != null)
                        stream.close();
            }
            for (int i = 0; i < targets.length; i++) {
                try (OutputStream outputStream = new FileOutputStream(targets[i])) {
                    Files.copy(temporaryFiles[i].toPath(), outputStream);
                }
            }
        } finally {
            for (File temporaryFile : temporaryFiles)
                if (temporaryFile != null && !temporaryFile.delete())
                    log.warning("Cannot delete temporary file " + temporaryFile);
        }
    }
}
