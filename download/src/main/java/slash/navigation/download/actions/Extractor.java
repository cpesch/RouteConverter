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
package slash.navigation.download.actions;

import slash.navigation.download.Download;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static java.lang.Integer.MAX_VALUE;
import static java.lang.String.format;
import static java.util.logging.Logger.getLogger;
import static slash.common.io.Directories.ensureDirectory;
import static slash.common.io.Files.lastPathFragment;
import static slash.common.io.Files.setLastModified;
import static slash.common.type.CompactCalendar.fromMillis;

/**
 * Extracts a {@link Download} to a target directory.
 *
 * @author Christian Pesch
 */
public class Extractor {
    private static final Logger log = getLogger(Extractor.class.getName());
    // bookkeeping file written at the root of an extract destination: the zip entry paths this
    // class wrote there on the last extract, so a later update can remove files the new zip
    // dropped or renamed (GitHub #483) without ever touching a file no download wrote
    static final String MANIFEST_FILE_NAME = ".rc-extracted-files";

    private final CopierListener listener;

    public Extractor(CopierListener listener) {
        this.listener = listener;
    }

    private void doExtract(File tempFile, File destination, boolean flatten) throws IOException {
        File canonicalDestination = destination.getCanonicalFile();
        Set<String> extractedPaths = flatten ? null : new LinkedHashSet<>();
        try (ZipInputStream zipInputStream = new ZipInputStream(new FileInputStream(tempFile))) {
            ZipEntry entry = zipInputStream.getNextEntry();
            while (entry != null) {
                if (entry.isDirectory()) {
                    if (!flatten) {
                        File directory = new File(canonicalDestination, entry.getName());
                        if (!directory.toPath().normalize().startsWith(canonicalDestination.toPath()))
                            throw new IOException(format("Bad zip entry outside destination directory: %s", entry.getName()));
                        handleDirectory(directory, entry);
                    }

                } else {
                    File extracted;
                    if(flatten)
                        extracted = new File(canonicalDestination, lastPathFragment(entry.getName(), MAX_VALUE));
                    else {
                        extracted = new File(canonicalDestination, entry.getName());
                    }
                    if (!extracted.toPath().normalize().startsWith(canonicalDestination.toPath()))
                        throw new IOException(format("Bad zip entry outside destination directory: %s", entry.getName()));
                    File directory = extracted.getParentFile();
                    handleDirectory(directory, entry);

                    log.info(format("Extracting from %s to %s", tempFile, extracted));
                    // do not close zip input stream
                    try (FileOutputStream output = new FileOutputStream(extracted)) {
                        new Copier(listener).copy(zipInputStream, output, 0, entry.getSize());
                    }
                    setLastModified(extracted, fromMillis(entry.getTime()));

                    if (extractedPaths != null)
                        extractedPaths.add(entry.getName());

                    zipInputStream.closeEntry();
                }

                entry = zipInputStream.getNextEntry();
            }
        }

        if (extractedPaths != null)
            removeFilesDroppedByUpdate(canonicalDestination, extractedPaths);
    }

    private void handleDirectory(File directory, ZipEntry entry) throws IOException {
        ensureDirectory(directory.getPath());
        setLastModified(directory, fromMillis(entry.getTime()));
    }

    /**
     * Removes files that an earlier extract into {@code destination} wrote but the zip just
     * extracted there no longer contains, then records {@code extractedPaths} for next time.
     * Only ever acts on paths this class itself previously wrote into this destination.
     * <p>
     * {@code destination} is not necessarily exclusive to one logical download: a data source
     * directory is shared by every uri that resolves to the same parent folder (several theme
     * zips in one themes directory, several map zips in one region folder). A manifest entry is
     * therefore only a deletion candidate when its top-level path is one the current zip itself
     * writes to -- entries under a top-level path the current zip does not touch belong to a
     * different logical download sharing this destination and are kept untouched in the manifest.
     */
    private void removeFilesDroppedByUpdate(File destination, Set<String> extractedPaths) throws IOException {
        File manifestFile = new File(destination, MANIFEST_FILE_NAME);
        Set<String> previouslyExtracted = loadManifest(manifestFile);
        Set<String> currentTopLevelPaths = topLevelPathsOf(extractedPaths);

        Set<String> manifestToKeep = new LinkedHashSet<>();
        for (String previous : previouslyExtracted) {
            if (!currentTopLevelPaths.contains(topLevelPathOf(previous))) {
                manifestToKeep.add(previous);
                continue;
            }

            if (extractedPaths.contains(previous))
                continue;

            File previousFile = new File(destination, previous);
            String renamedTo = findCaseInsensitiveMatch(extractedPaths, previous);
            if (renamedTo == null) {
                deleteStaleFile(previousFile);
            } else if (!isSameFile(previousFile, new File(destination, renamedTo))) {
                // same name except for case: a case-insensitive file system already overwrote
                // this file in place when the new entry was written; a case-sensitive one left
                // it behind as a distinct, now-stale file (GitHub #483)
                deleteStaleFile(previousFile);
            }
        }

        removeCaseCollisionsOnDisk(destination, extractedPaths);

        manifestToKeep.addAll(extractedPaths);
        saveManifest(manifestFile, manifestToKeep);
    }

    private static String topLevelPathOf(String path) {
        int separator = path.indexOf('/');
        return separator < 0 ? path : path.substring(0, separator);
    }

    private static Set<String> topLevelPathsOf(Set<String> paths) {
        Set<String> result = new LinkedHashSet<>();
        for (String path : paths)
            result.add(topLevelPathOf(path));
        return result;
    }

    /**
     * Catches a case-renamed stale file (e.g. Totm.xml next to a just-written TOTM.xml) that the
     * manifest-based check above cannot see because it predates this class ever writing a
     * manifest, so an upgrade self-heals the exact GitHub #483 scenario on its very next extract
     * instead of only preventing new occurrences. Scoped to a literal case-insensitive name
     * collision with a file the current zip just wrote, which is why this is safe without a
     * manifest: a pre-existing file does not by chance share a name with a freshly extracted one
     * unless it is a leftover from an earlier extract of the same logical download.
     */
    private void removeCaseCollisionsOnDisk(File destination, Set<String> extractedPaths) {
        for (String path : extractedPaths) {
            File extractedFile = new File(destination, path);
            File parent = extractedFile.getParentFile();
            File[] siblings = parent != null ? parent.listFiles() : null;
            if (siblings == null)
                continue;

            String directory = directoryOf(path);
            for (File sibling : siblings) {
                if (!sibling.getName().equalsIgnoreCase(extractedFile.getName()))
                    continue;
                if (sibling.getName().equals(extractedFile.getName()))
                    continue;
                // the current zip itself may contain two entries differing only by case
                // (e.g. Foo.xml and FOO.xml): that sibling was just written by this extract,
                // not left over from an earlier one, so it must not be treated as stale
                String siblingPath = directory.isEmpty() ? sibling.getName() : directory + "/" + sibling.getName();
                if (extractedPaths.contains(siblingPath))
                    continue;
                if (!isSameFile(sibling, extractedFile))
                    deleteStaleFile(sibling);
            }
        }
    }

    private static String directoryOf(String path) {
        int separator = path.lastIndexOf('/');
        return separator < 0 ? "" : path.substring(0, separator);
    }

    private static Set<String> loadManifest(File manifestFile) throws IOException {
        if (!manifestFile.exists())
            return new LinkedHashSet<>();
        return new LinkedHashSet<>(Files.readAllLines(manifestFile.toPath(), StandardCharsets.UTF_8));
    }

    private static void saveManifest(File manifestFile, Set<String> extractedPaths) throws IOException {
        Files.write(manifestFile.toPath(), extractedPaths, StandardCharsets.UTF_8);
    }

    private static String findCaseInsensitiveMatch(Set<String> paths, String path) {
        String lowerCasePath = path.toLowerCase(Locale.ROOT);
        for (String candidate : paths)
            if (candidate.toLowerCase(Locale.ROOT).equals(lowerCasePath))
                return candidate;
        return null;
    }

    private static boolean isSameFile(File a, File b) {
        if (!a.exists())
            return false;
        try {
            return Files.isSameFile(a.toPath(), b.toPath());
        } catch (IOException e) {
            // cannot tell -- leave the file in place rather than risk deleting the wrong one
            log.warning(format("Cannot determine if %s and %s are the same file, leaving %s in place: %s", a, b, a, e));
            return true;
        }
    }

    private void deleteStaleFile(File file) {
        if (!file.exists())
            return;
        log.info(format("Removing %s left over from an earlier extract that the current zip no longer contains", file));
        if (!file.delete())
            log.warning(format("Cannot remove stale file %s left over from an earlier extract; it may be locked", file));
    }

    public void flatten(File tempFile, File destination) throws IOException {
        doExtract(tempFile, destination, true);
    }

    public void extract(File tempFile, File destination) throws IOException {
        doExtract(tempFile, destination, false);
    }
}
