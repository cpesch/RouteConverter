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

package slash.common.log;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static java.lang.System.lineSeparator;
import static java.util.logging.Level.INFO;
import static java.util.logging.Level.SEVERE;
import static java.util.logging.Level.WARNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class OneLineFormatterTest {
    private final OneLineFormatter formatter = new OneLineFormatter(ZoneOffset.UTC);

    private static LogRecord createRecord(Level level, String loggerName, String message) {
        LogRecord record = new LogRecord(level, message);
        record.setLoggerName(loggerName);
        record.setInstant(Instant.parse("2026-12-30T15:23:41.123456Z"));
        return record;
    }

    @Test
    public void testFormatsRecordAsOneLine() {
        assertEquals("2026-12-30 15:23:41.123 I GetPerformer: 304 https://host/file" + lineSeparator(),
                formatter.format(createRecord(INFO, "slash.navigation.GetPerformer", "304 https://host/file")));
    }

    @Test
    public void testDoesNotDependOnLocale() {
        Locale locale = Locale.getDefault();
        try {
            for (String tag : new String[]{"de-DE", "ar-EG", "th-TH-u-ca-buddhist-nu-thai"}) {
                Locale.setDefault(Locale.forLanguageTag(tag));
                assertEquals("2026-12-30 15:23:41.123 W Foo: message" + lineSeparator(),
                        new OneLineFormatter(ZoneOffset.UTC).format(createRecord(WARNING, "a.Foo", "message")), tag);
            }
        } finally {
            Locale.setDefault(locale);
        }
    }

    @Test
    public void testKeepsPercentAndBracesOfMessageWithoutParameters() {
        assertEquals("2026-12-30 15:23:41.123 I Foo: 100%s {0}" + lineSeparator(),
                formatter.format(createRecord(INFO, "Foo", "100%s {0}")));
    }

    @Test
    public void testFormatsParameters() {
        LogRecord record = createRecord(INFO, "Foo", "value {0}");
        record.setParameters(new Object[]{"bar"});
        assertEquals("2026-12-30 15:23:41.123 I Foo: value bar" + lineSeparator(), formatter.format(record));
    }

    @Test
    public void testRemovesTrailingLineBreakOfMessage() {
        assertEquals("2026-12-30 15:23:41.123 I stdout: printed" + lineSeparator(),
                formatter.format(createRecord(INFO, "stdout", "printed" + lineSeparator())));
    }

    @Test
    public void testFormatsMissingLoggerNameAndMessage() {
        assertEquals("2026-12-30 15:23:41.123 I : null" + lineSeparator(), formatter.format(createRecord(INFO, null, null)));
    }

    @Test
    public void testAppendsStackTrace() {
        LogRecord record = createRecord(SEVERE, "a.Foo", "failed");
        record.setThrown(new IllegalStateException("reason", new RuntimeException("cause")));

        String formatted = formatter.format(record);
        assertTrue(formatted.startsWith("2026-12-30 15:23:41.123 S Foo: failed" + lineSeparator() +
                "java.lang.IllegalStateException: reason" + lineSeparator() + "\tat "), formatted);
        assertTrue(formatted.contains("Caused by: java.lang.RuntimeException: cause"), formatted);
        assertTrue(formatted.endsWith(lineSeparator()), formatted);
    }
}
