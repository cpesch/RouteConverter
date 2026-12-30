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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.common.type.CompactCalendar;
import slash.navigation.download.Action;
import slash.navigation.download.Checksum;
import slash.navigation.download.Download;
import slash.navigation.download.FileAndChecksum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.common.type.CompactCalendar.fromMillis;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.Arrays;

import static java.util.Collections.singletonList;
import static slash.navigation.download.Action.Copy;
import static slash.navigation.download.Action.Extract;
import static slash.navigation.download.Action.Flatten;
import static slash.navigation.download.State.Succeeded;

/**
 * Unit tests for {@link Validator}.
 *
 * @author Christian Pesch
 */
public class ValidatorTest {

    private File target;
    private File fragment1;
    private File fragment2;
    private File absent;

    @BeforeEach
    public void setUp() throws IOException {
        target = File.createTempFile("validator-target", ".bin");
        writeContent(target, "hello");

        fragment1 = File.createTempFile("validator-frag1", ".bin");
        writeContent(fragment1, "world");

        fragment2 = File.createTempFile("validator-frag2", ".bin");
        writeContent(fragment2, "!");

        absent = File.createTempFile("validator-absent", ".bin");
        assertTrue(absent.delete()); // make it absent
    }

    @AfterEach
    public void tearDown() {
        deleteIfExists(target);
        deleteIfExists(fragment1);
        deleteIfExists(fragment2);
        deleteIfExists(absent);
    }

    private static void writeContent(File f, String content) throws IOException {
        try (FileWriter fw = new FileWriter(f)) {
            fw.write(content);
        }
    }

    private static void deleteIfExists(File f) {
        if (f != null && f.exists())
            //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    private static Download downloadWithFile(File file) {
        return new Download("desc", "http://example.com/f", Copy,
                new FileAndChecksum(file, null), null);
    }

    private static Download downloadWithFragments(File file, File... fragments) {
        java.util.List<FileAndChecksum> frags = new java.util.ArrayList<>();
        for (File f : fragments)
            frags.add(new FileAndChecksum(f, null));
        return new Download("desc", "http://example.com/f", Copy,
                new FileAndChecksum(file, null), frags);
    }

    // --- isExistsTargets ---

    @Test
    public void existsTargetsIsTrueWhenFileExists() {
        Validator v = new Validator(downloadWithFile(target));
        assertTrue(v.isExistsTargets());
    }

    @Test
    public void existsTargetsIsFalseWhenFileAbsent() {
        Validator v = new Validator(downloadWithFile(absent));
        assertFalse(v.isExistsTargets());
    }

    @Test
    public void existsTargetsIsTrueWhenAllFragmentsExist() {
        Validator v = new Validator(downloadWithFragments(target, fragment1, fragment2));
        assertTrue(v.isExistsTargets());
    }

    @Test
    public void existsTargetsIsFalseWhenOneFragmentAbsent() {
        Validator v = new Validator(downloadWithFragments(target, fragment1, absent));
        assertFalse(v.isExistsTargets());
    }

    // --- isChecksumsValid with null expected ---

    @Test
    public void checksumsValidWhenExpectedChecksumIsNull() throws IOException {
        Validator v = new Validator(downloadWithFile(target));
        assertTrue(v.isChecksumsValid());
    }

    // --- isChecksumsValid with matching and non-matching checksums ---

    @Test
    public void checksumsValidWhenContentLengthMatches() throws IOException {
        long len = target.length();
        Checksum expected = new Checksum(null, len, null);
        FileAndChecksum fac = new FileAndChecksum(target, expected);
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        assertTrue(v.isChecksumsValid());
    }

    @Test
    public void checksumsInvalidWhenContentLengthMismatches() throws IOException {
        Checksum expected = new Checksum(null, target.length() + 999L, null);
        FileAndChecksum fac = new FileAndChecksum(target, expected);
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        assertFalse(v.isChecksumsValid());
    }

    @Test
    public void checksumsValidWhenSHA1Matches() throws IOException {
        // compute real SHA1 first
        Checksum real = Checksum.createChecksum(target, true);
        assertNotNull(real);
        assertNotNull(real.getSHA1());

        Checksum expected = new Checksum(null, null, real.getSHA1());
        FileAndChecksum fac = new FileAndChecksum(target, expected);
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        assertTrue(v.isChecksumsValid());
    }

    @Test
    public void checksumsInvalidWhenSHA1Mismatches() throws IOException {
        Checksum expected = new Checksum(null, null, "wrong-sha1");
        FileAndChecksum fac = new FileAndChecksum(target, expected);
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        assertFalse(v.isChecksumsValid());
    }

    // --- "locally later than remote" heuristic must not override an authoritative SHA-1 (spec 00054) ---

    @Test
    public void checksumsInvalidWhenSHA1MismatchesEvenIfLocalIsNewer() throws IOException {
        // expected carries a known (wrong) SHA-1 and an older last-modified time, so the local file
        // looks "later than remote". A corrupt-but-newer file must still be flagged invalid.
        CompactCalendar older = fromMillis(target.lastModified() - 100000L);
        Checksum expected = new Checksum(older, target.length(), "wrong-sha1");
        FileAndChecksum fac = new FileAndChecksum(target, expected);
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        assertFalse(v.isChecksumsValid());
    }

    @Test
    public void checksumsValidWhenLocalNewerAndNoSHA1() throws IOException {
        // no authoritative SHA-1 in expected: the "locally later than remote" heuristic still rescues
        // a content-length mismatch, preserving the loop-avoidance behavior for a legitimately newer file.
        CompactCalendar older = fromMillis(target.lastModified() - 100000L);
        Checksum expected = new Checksum(older, target.length() + 999L, null);
        FileAndChecksum fac = new FileAndChecksum(target, expected);
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        assertTrue(v.isChecksumsValid());
    }

    // --- zip entries carry a local time without a time zone ---

    private boolean isValidWithExpectedLaterBy(long milliseconds, long contentLength) throws IOException {
        assertTrue(target.setLastModified(1_790_000_000_000L));
        Checksum expected = new Checksum(fromMillis(target.lastModified() + milliseconds), contentLength, null);
        return new Validator(new Download("desc", "http://example.com/f", Copy,
                new FileAndChecksum(target, expected), null)).isChecksumsValid();
    }

    @Test
    public void checksumsValidWhenLastModifiedDiffersByTimeZone() throws IOException {
        // unpacked in India, three and a half hours east of the catalog, where the file looks older
        assertTrue(isValidWithExpectedLaterBy(12_600_000L, target.length()));
        assertTrue(isValidWithExpectedLaterBy(3_600_000L, target.length()));
    }

    @Test
    public void checksumsInvalidWhenLastModifiedDiffersByMoreThanTimeZone() throws IOException {
        assertFalse(isValidWithExpectedLaterBy(3_600_000L, target.length() + 1));
        assertFalse(isValidWithExpectedLaterBy(3_601_000L, target.length()));
        assertFalse(isValidWithExpectedLaterBy(27 * 3_600_000L, target.length()));
    }

    // --- match-any-known-good-checksum (GitHub #155) ---

    @Test
    public void checksumsValidWhenActualMatchesNonLatestChecksum() throws IOException {
        // the real file's checksum is present but is NOT the latest in the list; a decoy with a later
        // last-modified and a wrong SHA-1 would win getLatestChecksum(). Match-any must still validate.
        Checksum real = Checksum.createChecksum(target, true);
        assertNotNull(real);
        Checksum decoyLatest = new Checksum(fromMillis(target.lastModified() + 100000L), 9999L, "wrong-sha1");

        FileAndChecksum fac = FileAndChecksum.forChecksums(target, Arrays.asList(decoyLatest, real));
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        assertTrue(v.isChecksumsValid());
    }

    @Test
    public void checksumsInvalidWhenActualMatchesNoChecksum() throws IOException {
        Checksum wrong1 = new Checksum(null, target.length() + 1L, "wrong-sha1");
        Checksum wrong2 = new Checksum(null, target.length() + 2L, "another-wrong-sha1");

        FileAndChecksum fac = FileAndChecksum.forChecksums(target, Arrays.asList(wrong1, wrong2));
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        assertFalse(v.isChecksumsValid());
    }

    @Test
    public void checksumsValidWhenExpectedChecksumsListIsEmpty() throws IOException {
        FileAndChecksum fac = FileAndChecksum.forChecksums(target, java.util.Collections.<Checksum>emptyList());
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        assertTrue(v.isChecksumsValid());
    }

    // --- expectedChecksumIsCurrentChecksum ---

    @Test
    public void expectedChecksumIsCurrentChecksumUpdatesExpected() throws IOException {
        FileAndChecksum fac = new FileAndChecksum(target, null);
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        v.expectedChecksumIsCurrentChecksum();

        Checksum updated = d.getFile().getExpectedChecksum();
        assertNotNull(updated);
        assertEquals(target.length(), updated.getContentLength().longValue());
        assertNotNull(updated.getSHA1());
    }

    @Test
    public void expectedChecksumIsCurrentChecksumReplacesPreviousExpected() throws IOException {
        Checksum oldExpected = new Checksum(null, 9999L, "old-sha");
        FileAndChecksum fac = new FileAndChecksum(target, oldExpected);
        Download d = new Download("desc", "http://example.com/f", Copy, fac, null);

        Validator v = new Validator(d);
        v.expectedChecksumIsCurrentChecksum();

        Checksum updated = d.getFile().getExpectedChecksum();
        // the actual checksum is based on the real file, not the old expected value
        assertEquals(target.length(), updated.getContentLength().longValue());
        assertNotEquals("old-sha", updated.getSHA1());
    }

    @Test
    public void expectedChecksumOfUnpackedDownloadIsKept() throws IOException {
        // the zip has been deleted after unpacking it, there is only the directory it was unpacked into
        for (Action action : Arrays.asList(Extract, Flatten)) {
            CompactCalendar lastModified = fromMillis(1590296159000L);
            Checksum expected = new Checksum(lastModified, 191808L, "zip-sha");
            FileAndChecksum directory = new FileAndChecksum(target.getParentFile(), expected);
            Download d = new Download("desc", "http://example.com/f.zip", action, directory,
                    singletonList(new FileAndChecksum(fragment1, null)));
            d.setState(Succeeded);

            Validator v = new Validator(d);
            assertTrue(v.isChecksumsValid());
            v.expectedChecksumIsCurrentChecksum();

            assertEquals(expected, d.getFile().getExpectedChecksum(), action.name());
            assertEquals(191808L, d.getSize().longValue(), action.name());
            assertEquals(lastModified, d.getLastModified(), action.name());
        }
    }
}
