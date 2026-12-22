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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static slash.common.io.Files.recursiveDelete;
import static slash.navigation.maps.mapsforge.helpers.ThemeFiles.collectFilesToDelete;

public class ThemeFilesTest {
    @TempDir
    private Path temporaryDirectory;
    private Path themes;

    @BeforeEach
    public void setUp() throws IOException {
        // the real path, since temporary directories are often below a symbolic link
        themes = Files.createDirectory(temporaryDirectory.toRealPath().resolve("themes"));
    }

    private void write(String path, String content) throws IOException {
        Path file = themes.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private void theme(String path, String... sources) throws IOException {
        StringBuilder buffer = new StringBuilder("<?xml version=\"1.0\"?>\n<rendertheme xmlns=\"http://mapsforge.org/renderTheme\">\n");
        for (String source : sources)
            buffer.append("<rule e=\"node\" k=\"*\" v=\"*\"><symbol src=\"").append(source).append("\"/></rule>\n");
        write(path, buffer.append("</rendertheme>").toString());
    }

    private void graphics(String... paths) throws IOException {
        for (String path : paths)
            write(path, "graphics");
    }

    private List<String> collect(String theme) throws IOException {
        List<String> result = new ArrayList<>();
        for (File file : collectFilesToDelete(themes.toFile(), themes.resolve(theme).toFile()))
            result.add(themes.relativize(file.toPath()).toString().replace(File.separatorChar, '/'));
        return result;
    }

    private void delete(String theme) throws IOException {
        for (File file : collectFilesToDelete(themes.toFile(), themes.resolve(theme).toFile()))
            recursiveDelete(file);
    }

    @Test
    public void testThemeWithOwnGraphicsNextToOtherTheme() throws IOException {
        theme("provider/One.xml", "file:/one_res/a.svg", "file:one_res/b.svg", "assets:more/c.svg", "plain/d.svg");
        theme("provider/Two.xml", "file:/two_res/a.svg");
        graphics("provider/one_res/a.svg", "provider/more/c.svg", "provider/plain/d.svg", "provider/two_res/a.svg", "provider/readme.txt");

        assertEquals(List.of("provider/One.xml", "provider/one_res", "provider/more", "provider/plain"), collect("provider/One.xml"));
    }

    @Test
    public void testSharedGraphicsAreDeletedWithTheLastTheme() throws IOException {
        theme("provider/One.xml", "file:/res/a.svg");
        theme("provider/Two.xml", "file:/res/b.svg");
        graphics("provider/res/a.svg", "provider/res/b.svg");

        assertEquals(List.of("provider/One.xml"), collect("provider/One.xml"));
        delete("provider/One.xml");
        assertEquals(List.of("provider/Two.xml", "provider/res"), collect("provider/Two.xml"));
    }

    @Test
    public void testThemeInOwnFolder() throws IOException {
        theme("provider/theme/One.xml", "file:/res/a.svg");
        graphics("provider/theme/res/a.svg", "provider/theme/readme.txt", "provider/theme/preview.png");

        assertEquals(List.of("provider/theme/One.xml", "provider/theme"), collect("provider/theme/One.xml"));
    }

    @Test
    public void testHighestOwnFolderIsDeleted() throws IOException {
        theme("provider/outer/inner/One.xml");
        theme("provider/Two.xml");

        assertEquals(List.of("provider/outer/inner/One.xml", "provider/outer"), collect("provider/outer/inner/One.xml"));
    }

    @Test
    public void testFolderWithTwoThemesStaysUntilTheLastOne() throws IOException {
        theme("provider/theme/One.xml", "file:/one_res/a.svg");
        theme("provider/theme/Two.xml", "file:/two_res/a.svg");
        graphics("provider/theme/one_res/a.svg", "provider/theme/two_res/a.svg");

        assertEquals(List.of("provider/theme/One.xml", "provider/theme/one_res"), collect("provider/theme/One.xml"));
        delete("provider/theme/One.xml");
        assertEquals(List.of("provider/theme/Two.xml", "provider/theme"), collect("provider/theme/Two.xml"));
    }

    @Test
    public void testFolderUsedByThemeInProviderFolderIsKept() throws IOException {
        theme("provider/One.xml", "file:/theme/a.svg");
        theme("provider/theme/Two.xml", "file:/res/a.svg");
        graphics("provider/theme/a.svg", "provider/theme/res/a.svg");

        assertEquals(List.of("provider/theme/Two.xml"), collect("provider/theme/Two.xml"));
    }

    @Test
    public void testFolderWithRemainingThemeIsKept() throws IOException {
        theme("provider/One.xml", "file:/res/a.svg");
        theme("provider/res/Two.xml");
        graphics("provider/res/a.svg");

        assertEquals(List.of("provider/One.xml"), collect("provider/One.xml"));
    }

    @Test
    public void testSourcesThatAreNoFolderNextToTheTheme() throws IOException {
        theme("provider/One.xml", "file:/a.svg", "./a.svg", "file:/./a.svg", "file:/missing/a.svg", "../other/a.svg",
                "res/../../other/a.svg", "http://example.com/a.svg", "", "/");
        graphics("provider/a.svg", "provider/res/a.svg", "other/a.svg");

        assertEquals(List.of("provider/One.xml"), collect("provider/One.xml"));
    }

    @Test
    public void testParentReferenceOfRemainingThemeIsKept() throws IOException {
        theme("provider/One.xml", "file:/common/a.svg", "file:/one_res/a.svg");
        theme("provider/theme/Two.xml", "file:../common/a.svg");
        graphics("provider/common/a.svg", "provider/one_res/a.svg");

        assertEquals(List.of("provider/One.xml", "provider/one_res"), collect("provider/One.xml"));
    }

    @Test
    public void testUnparseableThemeKeepsItsGraphics() throws IOException {
        write("provider/One.xml", "<rendertheme><symbol src=\"file:/res/a.svg\"/>");
        graphics("provider/res/a.svg");

        assertEquals(List.of("provider/One.xml"), collect("provider/One.xml"));
    }

    @Test
    public void testUnparseableRemainingThemeKeepsAllGraphics() throws IOException {
        theme("provider/theme/One.xml", "file:/res/a.svg");
        write("provider/Two.xml", "no theme");
        graphics("provider/theme/res/a.svg");

        assertEquals(List.of("provider/theme/One.xml"), collect("provider/theme/One.xml"));
    }

    @Test
    public void testThemeDirectlyInThemesDirectory() throws IOException {
        theme("One.xml", "file:/res/a.svg", "file:/provider/a.svg");
        theme("provider/Two.xml");
        graphics("res/a.svg", "provider/a.svg");

        assertEquals(List.of("One.xml", "res"), collect("One.xml"));
    }

    @Test
    public void testThemeOutsideThemesDirectory() throws IOException {
        theme("../outside/One.xml");

        assertThrows(IOException.class, () -> collect("../outside/One.xml"));
    }

    @Test
    public void testOnlyThemeLeavesProviderFolder() throws IOException {
        theme("provider/One.xml", "file:/res/a.svg");
        graphics("provider/res/a.svg", "provider/.rc-extracted-files");

        delete("provider/One.xml");
        assertEquals(List.of(".rc-extracted-files"), List.of(themes.resolve("provider").toFile().list()));
    }
}
