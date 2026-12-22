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
package slash.navigation.maps.mapsforge.helpers;

import slash.navigation.maps.mapsforge.LocalTheme;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

import static java.lang.String.format;
import static javax.xml.stream.XMLStreamConstants.START_ELEMENT;
import static slash.common.io.Files.collectFiles;

/**
 * Determines which files belong to a {@link LocalTheme} alone. The folder of a theme provider is
 * shared by several downloads, and one download may contain several themes with common graphics.
 *
 * @author Christian Pesch
 */

public class ThemeFiles {
    private static final Logger log = Logger.getLogger(ThemeFiles.class.getName());
    private static final String DOT_XML = ".xml";
    private static final String PARENT_DIRECTORY = "..";
    private static final List<String> SOURCE_PREFIXES = List.of("file:", "assets:", "jar:");

    /**
     * Collects what to delete to remove a theme without damaging the remaining ones.
     * When in doubt, files are kept.
     *
     * @param themesDirectory the directory below which the themes are stored
     * @param themeFile       the XML file of the theme
     * @return the XML file first, then the folders that no remaining theme needs
     * @throws IOException if the theme is not stored below the themes directory
     */
    public static List<File> collectFilesToDelete(File themesDirectory, File themeFile) throws IOException {
        Path root = themesDirectory.toPath().toRealPath();
        Path theme = themeFile.toPath().toRealPath();
        if (theme.equals(root) || !theme.startsWith(root))
            throw new IOException(format("Theme %s is not stored below %s", themeFile, themesDirectory));

        List<File> result = new ArrayList<>();
        result.add(themeFile);

        // a theme directly in the themes directory has no provider folder
        Path relative = root.relativize(theme);
        Path provider = relative.getNameCount() > 1 ? root.resolve(relative.getName(0)) : root;

        Set<Path> remainingThemes = new LinkedHashSet<>();
        Set<Path> neededFolders = new LinkedHashSet<>();
        for (File file : collectFiles(provider.toFile(), DOT_XML)) {
            Path remaining = file.toPath().toRealPath();
            if (remaining.equals(theme))
                continue;

            remainingThemes.add(remaining);
            try {
                neededFolders.addAll(collectNeededFolders(file));
            } catch (XMLStreamException e) {
                log.warning(format("Cannot parse %s, keeping all graphics when deleting %s: %s", file, themeFile, e));
                return result;
            }
        }

        List<Path> deleted = new ArrayList<>();
        for (Path candidate : collectCandidates(provider, theme, remainingThemes)) {
            // a symbolic link may lead to a folder that other themes need
            Path folder = candidate.toRealPath();
            if (folder.equals(provider) || !folder.startsWith(provider) ||
                    deleted.stream().anyMatch(folder::startsWith) ||
                    containsAny(folder, remainingThemes) || containsAny(folder, neededFolders) ||
                    neededFolders.stream().anyMatch(folder::startsWith))
                continue;

            deleted.add(folder);
            result.add(candidate.toFile());
        }
        return result;
    }

    private static Collection<Path> collectCandidates(Path provider, Path theme, Set<Path> remainingThemes) throws IOException {
        Set<Path> result = new LinkedHashSet<>();

        Path ownFolder = null;
        for (Path folder = theme.getParent(); folder != null && !folder.equals(provider); folder = folder.getParent()) {
            if (containsAny(folder, remainingThemes))
                break;
            ownFolder = folder;
        }
        if (ownFolder != null)
            result.add(ownFolder);

        try {
            for (Path source : readSources(theme.toFile())) {
                if (source.getNameCount() < 2 || source.startsWith(PARENT_DIRECTORY))
                    continue;

                Path folder = theme.resolveSibling(source.getName(0));
                if (folder.toFile().isDirectory())
                    result.add(folder);
            }
        } catch (XMLStreamException e) {
            log.warning(format("Cannot parse %s, keeping the graphics it refers to: %s", theme, e));
        }
        return result;
    }

    private static boolean containsAny(Path folder, Collection<Path> paths) {
        return paths.stream().anyMatch(path -> path.startsWith(folder));
    }

    private static Collection<Path> collectNeededFolders(File themeFile) throws IOException, XMLStreamException {
        Set<Path> result = new LinkedHashSet<>();
        Path directory = themeFile.toPath().toRealPath().getParent();
        for (Path source : readSources(themeFile)) {
            Path folder;
            if (source.startsWith(PARENT_DIRECTORY))
                folder = directory.resolve(source).normalize().getParent();
            else if (source.getNameCount() > 1)
                folder = directory.resolve(source.getName(0));
            else
                continue;

            if (folder != null && folder.toFile().exists())
                result.add(folder.toRealPath());
        }
        return result;
    }

    private static Collection<Path> readSources(File themeFile) throws IOException, XMLStreamException {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);

        Set<Path> result = new LinkedHashSet<>();
        try (InputStream inputStream = new FileInputStream(themeFile)) {
            XMLStreamReader reader = factory.createXMLStreamReader(inputStream);
            try {
                while (reader.hasNext()) {
                    if (reader.next() != START_ELEMENT)
                        continue;

                    String source = reader.getAttributeValue(null, "src");
                    if (source != null)
                        addSource(result, source);
                }
            } finally {
                reader.close();
            }
        }
        return result;
    }

    private static void addSource(Collection<Path> sources, String source) {
        String path = source.trim().replace('\\', '/');
        for (String prefix : SOURCE_PREFIXES) {
            if (path.startsWith(prefix))
                path = path.substring(prefix.length());
        }
        // mapsforge resolves /folder/file relative to the folder of the theme, too
        while (path.startsWith("/"))
            path = path.substring(1);

        try {
            sources.add(Path.of(path).normalize());
        } catch (InvalidPathException e) {
            log.fine(format("Ignoring source %s: %s", source, e));
        }
    }
}
