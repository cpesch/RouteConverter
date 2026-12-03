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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that {@link Extractor} removes files a newer zip dropped or renamed from an earlier
 * extract into the same destination (GitHub #483), without ever touching a file no extract wrote.
 *
 * @author Christian Pesch
 */
public class ExtractorTest {
    private static final CopierListener NOOP_LISTENER = new CopierListener() {
        public void expectingBytes(long byteCount) {
        }
        public void processedBytes(long byteCount) {
        }
    };

    @TempDir
    public File tmp;

    private File zipOf(String... nameAndContentPairs) throws IOException {
        File zip = new File(tmp, "upload-" + System.nanoTime() + ".zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            for (int i = 0; i < nameAndContentPairs.length; i += 2) {
                String name = nameAndContentPairs[i];
                String content = nameAndContentPairs[i + 1];
                out.putNextEntry(new ZipEntry(name));
                out.write(content.getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return zip;
    }

    private String readFile(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    // true if this file system treats "probe.tmp" and "PROBE.tmp" as the same file
    private boolean isCaseInsensitiveFileSystem(File directory) throws IOException {
        File lowerCase = new File(directory, "case-probe.tmp");
        File upperCase = new File(directory, "CASE-PROBE.TMP");
        if (!lowerCase.createNewFile())
            throw new IOException("Cannot create " + lowerCase);
        boolean caseInsensitive = upperCase.exists();
        assertTrue(lowerCase.delete());
        return caseInsensitive;
    }

    @Test
    public void extractRemovesFileDroppedByNewerZip() throws IOException {
        File v1 = zipOf("T/theme.xml", "v1", "T/p/a.svg", "a");
        File v2 = zipOf("T/theme.xml", "v2", "T/p/b.svg", "b");

        new Extractor(NOOP_LISTENER).extract(v1, tmp);
        new Extractor(NOOP_LISTENER).extract(v2, tmp);

        assertEquals("v2", readFile(new File(tmp, "T/theme.xml")));
        assertFalse(new File(tmp, "T/p/a.svg").exists());
        assertTrue(new File(tmp, "T/p/b.svg").exists());
    }

    @Test
    public void extractReplacesFileRenamedOnlyByCase() throws IOException {
        File v1 = zipOf("T/Old.xml", "v1", "T/p/a.svg", "a");
        File v2 = zipOf("T/OLD.xml", "v2", "T/p/b.svg", "b");

        new Extractor(NOOP_LISTENER).extract(v1, tmp);
        new Extractor(NOOP_LISTENER).extract(v2, tmp);

        File themeDirectory = new File(tmp, "T");
        File[] xmlFiles = themeDirectory.listFiles((dir, name) -> name.toLowerCase().endsWith(".xml"));
        assertEquals(1, xmlFiles.length);
        assertEquals("v2", readFile(xmlFiles[0]));
        assertFalse(new File(tmp, "T/p/a.svg").exists());
        assertTrue(new File(tmp, "T/p/b.svg").exists());

        // the case-sensitive-rename leg only applies where the file system actually
        // keeps "Old.xml" and "OLD.xml" apart; skip it on a case-insensitive one
        if (!isCaseInsensitiveFileSystem(tmp)) {
            assertEquals("OLD.xml", xmlFiles[0].getName());
            assertFalse(new File(tmp, "T/Old.xml").exists());
        }
    }

    @Test
    public void extractNeverTouchesAFileNoDownloadWrote() throws IOException {
        File v1 = zipOf("T/theme.xml", "v1");
        File v2 = zipOf("T/theme.xml", "v2");

        new Extractor(NOOP_LISTENER).extract(v1, tmp);
        File userAdded = new File(tmp, "T/user-added.xml");
        try (FileOutputStream out = new FileOutputStream(userAdded)) {
            out.write("user".getBytes(StandardCharsets.UTF_8));
        }

        new Extractor(NOOP_LISTENER).extract(v2, tmp);

        assertTrue(userAdded.exists());
        assertEquals("user", readFile(userAdded));
    }
}
