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

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.logging.Formatter;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static java.util.Locale.ROOT;

/**
 * Formats a log record as a single line with a sortable timestamp, the first letter of the level and the
 * simple name of the logger, for example
 * <pre>2026-12-30 15:23:41.123 I GetPerformer: 304 https://...</pre>
 * Unlike {@link java.util.logging.SimpleFormatter} the output does not depend on the locale. Only messages that
 * contain line breaks and stack traces take more than one line.
 *
 * @author Christian Pesch
 */

public class OneLineFormatter extends Formatter {
    private final DateTimeFormatter timestamp;

    public OneLineFormatter() {
        this(ZoneId.systemDefault());
    }

    // visible for testing
    OneLineFormatter(ZoneId zone) {
        this.timestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", ROOT).withZone(zone);
    }

    private static char levelLetter(Level level) {
        return level.getName().charAt(0);
    }

    private static String simpleName(String loggerName) {
        return loggerName == null ? "" : loggerName.substring(loggerName.lastIndexOf('.') + 1);
    }

    public String format(LogRecord record) {
        StringBuilder builder = new StringBuilder();
        timestamp.formatTo(record.getInstant(), builder);
        builder.append(' ').append(levelLetter(record.getLevel()));
        builder.append(' ').append(simpleName(record.getLoggerName())).append(": ");
        // redirected output ends with a line break of its own
        builder.append(String.valueOf(formatMessage(record)).stripTrailing());
        builder.append(System.lineSeparator());
        if (record.getThrown() != null) {
            StringWriter stackTrace = new StringWriter();
            record.getThrown().printStackTrace(new PrintWriter(stackTrace, true));
            builder.append(stackTrace);
        }
        return builder.toString();
    }
}
