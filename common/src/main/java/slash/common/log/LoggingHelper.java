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

import java.io.*;
import java.util.logging.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.logging.Level.*;
import static slash.common.io.Directories.getTemporaryDirectory;

/**
 * Allows to control log output
 *
 * @author Christian Pesch
 */

public class LoggingHelper {
    private static final PrintStream stdout = System.out, stderr = System.err;
    private static final int LOG_SIZE = 5 * 1024 * 1024;
    private static final String ROUTE_CONVERTER_LOG_FILE = "RouteConverter.log";
    // the loggers standard output and error are redirected to
    private static final String STDOUT_LOGGER = "stdout";
    private static final String STDERR_LOGGER = "stderr";

    private LoggingHelper() {
    }

    private static class InstanceHolder {
        private static final LoggingHelper INSTANCE = new LoggingHelper();
    }

    public static LoggingHelper getInstance() {
        return InstanceHolder.INSTANCE;
    }

    private FileHandler createFileHandler() throws IOException {
        FileHandler fileHandler = new FileHandler(getLogFile().getAbsolutePath(), LOG_SIZE, 1, true);
        fileHandler.setLevel(ALL);
        fileHandler.setFilter(FILTER);
        fileHandler.setFormatter(new OneLineFormatter());
        return fileHandler;
    }

    private Handler createConsoleHandler() {
        Handler consoleHandler = new ConsoleHandler();
        consoleHandler.setLevel(ALL);
        consoleHandler.setFilter(FILTER);
        consoleHandler.setFormatter(new OneLineFormatter());
        return consoleHandler;
    }

    private void addFileHandler(Logger logger) {
        try {
            FileHandler fileHandler = createFileHandler();
            logger.addHandler(fileHandler);
        } catch (IOException e) {
            // last resort: this is the logging infrastructure itself failing to set up,
            // so there is no logger to report to; stderr is all that is left
            System.err.println("Cannot configure file logging: " + e.getMessage());
            e.printStackTrace(System.err);
        }
    }

    private void addConsoleHandler(Logger logger) {
        Handler consoleHandler = createConsoleHandler();
        logger.addHandler(consoleHandler);
    }

    public void logToFileAndConsole() {
        System.out.println("Logging to console and " + getLogFile().getAbsolutePath());
        logAsDefault();

        Logger logger = Logger.getLogger("");
        addFileHandler(logger);
        addConsoleHandler(logger);
    }

    public void logToFile() {
        System.out.println("Logging to " + getLogFile().getAbsolutePath());
        logAsDefault();

        Logger logger = Logger.getLogger("");
        addFileHandler(logger);
        // using ALL brings up a colored JavaFX WebView
        // logger.setLevel(ALL);
        redirectStdOutAndErrToLog();
    }

    public void logToConsole() {
        // to avoid cycles between logging and stdout
        resetStdOutAndErr();
        logAsDefault();

        Logger logger = Logger.getLogger("");
        addConsoleHandler(logger);
    }

    public void logAsDefault() {
        LogManager.getLogManager().reset();
    }

    public String getLogFileAsString() {
        logAsDefault();

        File logFile = getLogFile();
        String logAsString;
        try {
            logAsString = readFile(logFile);
        } catch (IOException e) {
            logAsString = "Cannot read log file " + logFile + " to string:" + e;
        }

        logToFile();
        return logAsString;
    }

    /**
     * Truncates the log file to zero length and resumes logging into it. Called
     * after an error report has been sent to the server so the next report does
     * not re-send log lines that were already submitted (a single appended log
     * otherwise accumulates several sessions across program updates).
     */
    @SuppressWarnings("try") // the resource is opened only for its file-truncating side effect
    public void clearLogFile() {
        logAsDefault();

        File logFile = getLogFile();
        try (FileWriter ignored = new FileWriter(logFile, false)) {
            // opening in non-append mode truncates the file to zero length
        } catch (IOException e) {
            System.err.println("Cannot clear log file " + logFile + ": " + e);
        }

        logToFile();
    }

    // visible for testing
    static final Filter FILTER = record -> isLogged(record.getLoggerName());

    private static boolean isLogged(String loggerName) {
        // anonymous loggers have no name
        return loggerName != null &&
                (loggerName.startsWith("slash") ||
                        loggerName.startsWith("com.graphhopper") ||
                        loggerName.startsWith("com.kitfox") ||
                        loggerName.startsWith("org.mapsforge") ||
                        loggerName.equals(STDOUT_LOGGER) ||
                        loggerName.equals(STDERR_LOGGER));
    }

    private File getLogFile() {
        return new File(getTemporaryDirectory(), ROUTE_CONVERTER_LOG_FILE);
    }

    private String readFile(File file) throws IOException {
        StringBuilder buffer = new StringBuilder();

        try (BufferedReader reader = new BufferedReader(new FileReader(file, UTF_8))) {
            while (buffer.length() < LOG_SIZE) {
                String line = reader.readLine();
                if (line == null)
                    break;
                buffer.append(line).append("\n");
            }
        }

        return buffer.toString();
    }

    private void redirectStdOutAndErrToLog() {
        Logger logger = Logger.getLogger(STDOUT_LOGGER);
        LoggingOutputStream los = new LoggingOutputStream(logger, INFO);
        System.setOut(new PrintStream(los, true));

        logger = Logger.getLogger(STDERR_LOGGER);
        los = new LoggingOutputStream(logger, SEVERE);
        System.setErr(new PrintStream(los, true));
    }

    private void resetStdOutAndErr() {
        System.setOut(stdout);
        System.setErr(stderr);
    }
}
