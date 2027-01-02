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

import com.sun.net.httpserver.HttpServer;
import slash.common.TestCase;
import slash.common.helpers.JAXBHelper;
import slash.common.type.CompactCalendar;
import slash.navigation.alan.AlanTrackLogFormat;
import slash.navigation.alan.AlanWaypointsAndRoutesFormat;
import slash.navigation.ozi.*;
import slash.navigation.compegps.*;
import slash.navigation.garmin.GarminMapSource5Format;
import slash.navigation.garmin.GarminMapSource6Format;
import slash.navigation.garmin.GarminPoiDbFormat;
import slash.navigation.garmin.GarminPoiFormat;
import slash.navigation.loc.GeoCachingFormat;
import slash.navigation.bcr.BcrFormat;
import slash.navigation.bcr.BcrPosition;
import slash.navigation.columbus.ColumbusFusionFormat;
import slash.navigation.columbus.ColumbusGpsBinaryFormat;
import slash.navigation.columbus.ColumbusGpsFormat;
import slash.navigation.columbus.ColumbusGpsType1Format;
import slash.navigation.common.NavigationPosition;
import slash.navigation.copilot.CoPilotFormat;
import slash.navigation.csv.CsvFormat;
import slash.navigation.csv.Flightradar24Format;
import slash.navigation.excel.ExcelFormat;
import slash.navigation.fit.FitFormat;
import slash.navigation.fpl.GarminFlightPlanFormat;
import slash.navigation.garmin.GarminPcx5Format;
import slash.navigation.garmin.GarminTxtFormat;
import slash.navigation.geojson.GeoJsonFormat;
import slash.navigation.gopal.GoPal3RouteFormat;
import slash.navigation.gopal.GoPalTrackFormat;
import slash.navigation.gtm.GpsTrackMakerFormat;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gpx.GpxFormat;
import slash.navigation.gpx.GpxRoute;
import slash.navigation.igc.FlightRecorderDataFormat;
import slash.navigation.itn.TomTom5RouteFormat;
import slash.navigation.itn.TomTomPosition;
import slash.navigation.itn.TomTomRoute;
import slash.navigation.itn.TomTomRouteFormat;
import slash.navigation.kml.*;
import slash.navigation.magellan.MagellanMapSendFormat;
import slash.navigation.mm.MagicMapsIktFormat;
import slash.navigation.mm.MagicMapsPthFormat;
import slash.navigation.lnm.LittleNavmapFlightPlanFormat;
import slash.navigation.msfs.MSFSFlightPlanFormat;
import slash.navigation.nmea.*;
import slash.navigation.nmn.*;
import slash.navigation.ovl.OvlFormat;
import slash.navigation.seeyou.SeeYouWaypointFormat;
import slash.navigation.simple.*;
import slash.navigation.tcx.TcxFormat;
import slash.navigation.tomtom.TomTomPoiFormat;
import slash.navigation.tef.TourExchangeFormat;
import slash.navigation.tour.TourFormat;
import slash.navigation.url.GoogleMapsUrlFormat;
import slash.navigation.xplane.XPlaneFlightPlanFormat;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.io.File.separator;
import static java.lang.Integer.MAX_VALUE;
import static java.lang.Math.min;
import static java.util.Collections.singletonList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static slash.common.io.Files.collectFiles;
import static slash.common.io.Transfer.*;
import static slash.common.type.CompactCalendar.*;
import static slash.navigation.base.BaseNavigationFormat.GENERATED_BY;
import static slash.navigation.base.RouteCharacteristics.*;
import static slash.navigation.base.RouteComments.isDefaultDescription;

public abstract class NavigationTestCase extends TestCase {
    private static final Pattern LOCAL_ROUTE_SAMPLE_REFERENCE = Pattern.compile("file:///CWD/\\.\\./rc-samples/trunk/(test|samples)/([^\\r\\n\"<]+)");

    public static final String ROUTE_PATH = resolveRoutePath();
    public static final String TEST_PATH = ROUTE_PATH + "test" + separator;
    public static final String SAMPLE_PATH = ROUTE_PATH + "samples" + separator;

    static {
        JAXBHelper.setCacheContexts(true);
    }

    private static String resolveRoutePath() {
        String configuredSamples = System.getProperty("samples");
        if (configuredSamples != null && !configuredSamples.trim().isEmpty())
            return appendSeparator(configuredSamples);

        String[] sampleDirectories = {
                "navigation-formats-samples",
                ".." + separator + "navigation-formats-samples"
        };

        for (String sampleDirectory : sampleDirectories) {
            String routePath = findRoutePath(new File(sampleDirectory));
            if (routePath != null)
                return routePath;
        }

        return appendSeparator("navigation-formats-samples" + separator + "src");
    }

    private static String findRoutePath(File directory) {
        if (hasTestAndSampleDirectories(directory))
            return appendSeparator(directory.getPath());

        File[] children = directory.listFiles();
        if (children == null)
            return null;

        File fallback = null;
        for (File child : children) {
            if (hasTestAndSampleDirectories(child)) {
                // prefer "src-rc*" directories (private full sample set) over "src" (public subset)
                if (child.getName().startsWith("src-rc"))
                    return appendSeparator(child.getPath());
                if (fallback == null)
                    fallback = child;
            }
        }

        return fallback != null ? appendSeparator(fallback.getPath()) : null;
    }

    private static boolean hasTestAndSampleDirectories(File directory) {
        return directory.isDirectory() &&
                new File(directory, "test").isDirectory() &&
                new File(directory, "samples").isDirectory();
    }

    private static String appendSeparator(String path) {
        return path.endsWith(separator) ? path : path + separator;
    }

    private static HttpServer sampleServer;
    private static final Map<String, Path> servedSamples = new ConcurrentHashMap<>();

    /**
     * Serves a file from this machine, since KML network links are followed for http and https only.
     *
     * @return the address of the file
     */
    public static synchronized String serveSample(File file) throws IOException {
        if (sampleServer == null) {
            sampleServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            sampleServer.createContext("/", exchange -> {
                Path path = servedSamples.get(exchange.getRequestURI().getPath());
                byte[] bytes = path != null ? Files.readAllBytes(path) : new byte[0];
                exchange.sendResponseHeaders(path != null ? 200 : 404, bytes.length > 0 ? bytes.length : -1);
                if (bytes.length > 0)
                    exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            // its thread is no daemon, but surefire and failsafe end the JVM after the tests
            sampleServer.start();
        }
        String path = "/" + servedSamples.size() + "/" + file.getName();
        servedSamples.put(path, file.toPath());
        InetSocketAddress address = sampleServer.getAddress();
        try {
            return new URI("http", null, address.getAddress().getHostAddress(), address.getPort(), path, null, null).toASCIIString();
        } catch (URISyntaxException e) {
            throw new IOException(e);
        }
    }

    public static File createHermeticSampleFile(File file) throws IOException {
        String name = file.getName();
        if (!name.endsWith(".kml") && !name.endsWith(".url"))
            return file;

        String content;
        try {
            content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        } catch (MalformedInputException e) {
            return file;
        }

        Matcher matcher = LOCAL_ROUTE_SAMPLE_REFERENCE.matcher(content);
        if (!matcher.find())
            return file;

        StringBuffer buffer = new StringBuffer();
        do {
            File referenced = new File(ROUTE_PATH + matcher.group(1) + separator + matcher.group(2)).getCanonicalFile();
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(name.endsWith(".kml") ? serveSample(referenced) : referenced.toURI().toString()));
        } while (matcher.find());
        matcher.appendTail(buffer);

        Path temporaryDirectory = Files.createTempDirectory("navigation-test-sample-");
        temporaryDirectory.toFile().deleteOnExit();
        Path target = temporaryDirectory.resolve(name);
        Files.writeString(target, buffer.toString(), StandardCharsets.UTF_8);
        target.toFile().deleteOnExit();
        return target.toFile();
    }

    public static void assertDescriptionEquals(List<String> expected, List<String> was) {
        List<String> wasFiltered = new ArrayList<>();
        if (was != null)
            for (String w : was) {
                if (!w.equals(GENERATED_BY))
                    wasFiltered.add(w);
            }
        if (expected.isEmpty())
            expected = null;
        if (wasFiltered.isEmpty())
            wasFiltered = null;
        assertEquals(expected, wasFiltered);
    }

    public static void assertRouteNameEquals(String expected, String was) {
        assertEquals(trim(expected, 64), trim(was, 64));
    }

    public static void assertException(Class exceptionClass, NavigationTestCaseThrowsException runner) {
        try {
            runner.run();
            fail("Worked?");
        } catch (Throwable throwable) {
            assertTrue(exceptionClass.isInstance(throwable), "Wrong exception: " + throwable.getClass().getName());
        }
    }

    static boolean isReallyUnpreciseCoordinates(NavigationFormat format) {
        return format instanceof BaseNmeaFormat || format instanceof TomTomPoiFormat;
    }

    static boolean isSlightlyUnpreciseCoordinates(NavigationFormat format) {
        return isReallyUnpreciseCoordinates(format) || format instanceof CoPilotFormat ||
                format instanceof GarminPoiFormat || format instanceof GarminMapSource6Format ||
                format instanceof GeoCachingFormat || format instanceof GarminMapSource5Format ||
                format instanceof GarminPcx5Format || format instanceof GoogleMapsUrlFormat ||
                format instanceof GpsTunerFormat || format instanceof SeeYouWaypointFormat;
    }

    static boolean mayNotTransformBidirectionally(NavigationFormat first, NavigationFormat second) {
        return (isSlightlyUnpreciseCoordinates(first) || isSlightlyUnpreciseCoordinates(second)) ||
                ((first instanceof GpxFormat) &&
                        (second instanceof AlanTrackLogFormat || second instanceof AlanWaypointsAndRoutesFormat)) ||
                ((first instanceof KmlFormat) &&
                        (second instanceof BcrFormat)) ||
                ((first instanceof ColumbusGpsFormat) &&
                        (second instanceof CoPilotFormat)) ||
                ((first instanceof MagicMapsIktFormat) &&
                        (second instanceof CoPilotFormat));
    }

    static boolean isSlightlyUnpreciseCoordinates(NavigationFormat first, NavigationFormat second) {
        return mayNotTransformBidirectionally(first, second) || mayNotTransformBidirectionally(second, first);
    }

    static boolean isBidirectionalCoordinates(NavigationFormat sourceFormat,
                                              NavigationFormat targetFormat,
                                              NavigationPosition sourcePosition,
                                              NavigationPosition targetPosition) {
        if (sourceFormat.getClass().equals(targetFormat.getClass()))
            return !(isSlightlyUnpreciseCoordinates(sourceFormat) || isSlightlyUnpreciseCoordinates(targetFormat));
        return sourcePosition.getClass().equals(targetPosition.getClass()) &&
                !isSlightlyUnpreciseCoordinates(sourceFormat, targetFormat);
    }

    private static String getKmlRouteName(BaseRoute route) {
        String name = route.getName();
        if (name.startsWith("/"))
            name = name.substring(1);
        int index = name.indexOf('/');
        if (index != -1)
            return name.substring(0, index);
        else
            return name;
    }

    private static String getAlanWaypointsAndRoutesName(BaseRoute route) {
        String name = route.getName();
        int index = name.indexOf(';');
        if (index != -1)
            return name.substring(0, index);
        else
            return name;
    }

    private static String getTrainingCenterRouteName(BaseRoute route) {
        String name = route.getName();
        // remove RouteConverter course folder name prefix
        int index = name.indexOf('/');
        if (index != -1)
            name = name.substring(index + 1);
        name = name.replaceAll("\\d+: ", "");
        return name.substring(0, min(15 - "RouteConverter".length() /* Prefix length */, name.length()));
    }

    private static String getFlightPlaneRouteName(BaseRoute route) {
        String name = route.getName();
        name = name.replaceAll(";", "");
        name = name.toUpperCase();
        return trim(name, 25);
    }

    @SuppressWarnings("unchecked")
    public static void compareRouteMetaData(BaseRoute sourceRoute, BaseRoute targetRoute) {
        if (sourceRoute.getName() != null && targetRoute.getName() != null &&
                sourceRoute.getName().contains(" to ") && sourceRoute.getName().endsWith("/") &&
                targetRoute.getName().endsWith("/")) {
            String sourcePrefix = getKmlRouteName(sourceRoute);
            String targetPrefix = getKmlRouteName(targetRoute);
            assertRouteNameEquals(sourcePrefix, targetPrefix);
        } else if (sourceRoute.getName() != null && targetRoute.getName() != null &&
                sourceRoute.getName().contains(" to ") && sourceRoute.getName().contains("/;") &&
                targetRoute.getName().endsWith("/")) {
            // if AlanWaypointsAndRoutesFormat is converted to AlanWaypointsAndRoutesFormat "EARTH_RADIUS/; Orte to B/; Orte" becomes "EARTH_RADIUS/"
            String sourcePrefix = getAlanWaypointsAndRoutesName(sourceRoute);
            String targetPrefix = getAlanWaypointsAndRoutesName(targetRoute);
            assertRouteNameEquals(sourcePrefix, targetPrefix);
        } else if (sourceRoute.getName() != null && targetRoute.getName() != null &&
                sourceRoute.getName().contains(" to ") && !targetRoute.getName().contains(" to ")) {
            // Garmin 6 to KML
            assertNotNull(sourceRoute.getName());
            assertNotNull(targetRoute.getName());
        } else if (targetRoute.getFormat() instanceof TcxFormat) {
            // TcxFormat makes route names unique by prefixing "Name" with "1: "
            String sourceName = getTrainingCenterRouteName(sourceRoute);
            String targetName = getTrainingCenterRouteName(targetRoute);
            assertRouteNameEquals(sourceName, targetName);
        } else if (targetRoute.getFormat() instanceof GarminFlightPlanFormat) {
            // GarminFlightPlanFormat strips spaces and special characters and makes everything UPPERCASE
            String sourceName = getFlightPlaneRouteName(sourceRoute);
            String targetName = getFlightPlaneRouteName(targetRoute);
            assertRouteNameEquals(sourceName, targetName);
        } else if (sourceRoute.getFormat() instanceof GeoJsonFormat) {
            assertRouteNameEquals("FeatureCollection", sourceRoute.getName());
        } else if (targetRoute.getFormat() instanceof GeoJsonFormat) {
            assertRouteNameEquals("FeatureCollection", targetRoute.getName());
        } else if (sourceRoute.getName() != null && targetRoute.getName() != null &&
                !targetRoute.getName().contains(" to ") && !targetRoute.getName().contains("Route: ") &&
                !targetRoute.getName().startsWith("/Route") &&
                !targetRoute.getName().endsWith("/Route") &&
                !targetRoute.getName().equals("MapLage") && !targetRoute.getName().contains("Track: ") &&
                !targetRoute.getName().endsWith("/Track") &&
                !targetRoute.getName().startsWith("Waypoints") &&
                !targetRoute.getName().startsWith("/Waypoints") &&
                !targetRoute.getName().endsWith("/Waypoints"))
            // Test only if this is not the multiple routes per file case & the route has not been named by us
            assertRouteNameEquals(sourceRoute.getName(), targetRoute.getName());

        // Test only if this is not the multiple routes per file case
        if (sourceRoute.getDescription() != null && targetRoute.getDescription() != null &&
                !(targetRoute.getFormat() instanceof MagicMapsIktFormat))
            assertDescriptionEquals(sourceRoute.getDescription(), targetRoute.getDescription());
    }

    private static void comparePosition(NavigationFormat sourceFormat,
                                        NavigationFormat targetFormat,
                                        int index,
                                        NavigationPosition sourcePosition,
                                        NavigationPosition targetPosition,
                                        boolean descriptionPositionNames,
                                        RouteCharacteristics sourceCharacteristics,
                                        RouteCharacteristics targetCharacteristics) {
        if (sourceFormat instanceof GoogleMapsUrlFormat &&
                sourcePosition.getLongitude() == null && sourcePosition.getLatitude() == null) {
            assertNull(sourcePosition.getLongitude());
            assertNull(sourcePosition.getLatitude());
            assertNull(targetPosition.getLongitude());
            assertNull(targetPosition.getLatitude());
        } else {
            assertNotNull(sourcePosition.getLongitude(), "Source longitude " + index + " does not exist");
            assertNotNull(sourcePosition.getLatitude(), "Source latitude " + index + " does not exist");
            assertNotNull(targetPosition.getLongitude(), "Target longitude " + index + " does not exist");
            assertNotNull(targetPosition.getLatitude(), "Target latitude " + index + " does not exist");
            compareLongitudeAndLatitude(sourceFormat, targetFormat, index, sourcePosition, targetPosition);
        }
        compareElevation(sourceFormat, targetFormat, sourcePosition, targetPosition, targetCharacteristics);
        compareHeading(sourceFormat, targetFormat, index, sourcePosition, targetPosition, sourceCharacteristics, targetCharacteristics);
        compareSpeed(sourceFormat, targetFormat, index, sourcePosition, targetPosition, sourceCharacteristics, targetCharacteristics);
        compareTime(sourceFormat, targetFormat, index, sourcePosition, targetPosition, targetCharacteristics);
        compareDescription(sourceFormat, targetFormat, index, sourcePosition, targetPosition, descriptionPositionNames, sourceCharacteristics, targetCharacteristics);
        compareHdop(sourceFormat, targetFormat, index, sourcePosition, targetPosition);
        comparePdop(sourceFormat, targetFormat, index, sourcePosition, targetPosition);
        compareVdop(sourceFormat, targetFormat, index, sourcePosition, targetPosition);
        compareSatellites(sourceFormat, targetFormat, index, sourcePosition, targetPosition);
    }

    private static void compareLongitudeAndLatitude(NavigationFormat sourceFormat, NavigationFormat targetFormat, int index, NavigationPosition sourcePosition, NavigationPosition targetPosition) {
        if (isBidirectionalCoordinates(sourceFormat, targetFormat, sourcePosition, targetPosition)) {
            assertEquals(roundFraction(sourcePosition.getLongitude(), 7), roundFraction(targetPosition.getLongitude(), 7), "Longitude " + index + " does not match");
            assertEquals(roundFraction(sourcePosition.getLatitude(), 7), roundFraction(targetPosition.getLatitude(), 7), "Latitude " + index + " does not match");
        } else if (isReallyUnpreciseCoordinates(sourceFormat) || isReallyUnpreciseCoordinates(targetFormat)) {
            // skip silly from.ov2 in tt poi coordinate
            if (targetPosition.getLongitude() != 10.032 && targetPosition.getLongitude() != 11.0206) {
                assertNearBy(sourcePosition.getLongitude(), targetPosition.getLongitude(), 0.0005);
                assertNearBy(sourcePosition.getLatitude(), targetPosition.getLatitude(), 0.0005);
            }
        } else {
            assertNearBy(sourcePosition.getLongitude(), targetPosition.getLongitude());
            assertNearBy(sourcePosition.getLatitude(), targetPosition.getLatitude());
        }
    }

    private static void compareElevation(NavigationFormat sourceFormat, NavigationFormat targetFormat, NavigationPosition sourcePosition, NavigationPosition targetPosition, RouteCharacteristics targetCharacteristics) {
        if (sourcePosition.getElevation() != null && targetPosition.getElevation() != null) {
            if (targetFormat instanceof AlanWaypointsAndRoutesFormat ||
                    targetFormat instanceof TomTomPoiFormat ||
                    (targetFormat instanceof MagellanMapSendFormat && targetCharacteristics.equals(Route)))
                assertEquals(0.0, targetPosition.getElevation());
            else if (targetFormat instanceof BcrFormat) {
                // skip silly from20.ovl in bcr coordinate
                if (targetPosition.getElevation() != -0.09)
                    assertNearBy(sourcePosition.getElevation(), targetPosition.getElevation(), 0.1);
            } else if (targetFormat instanceof GarminPcx5Format || targetFormat instanceof GarminTxtFormat) {
                // both write whole meters
                assertEquals(sourcePosition.getElevation(), targetPosition.getElevation(), 1.0);
            } else if (targetFormat instanceof OziExplorerFormat || targetFormat instanceof NmeaFormat ||
                    targetFormat instanceof CompeGPSDataFormat) {
                assertNearBy(sourcePosition.getElevation(), targetPosition.getElevation(), 0.1);
            } else if (targetFormat instanceof ColumbusGpsFormat) {
                assertEquals(sourcePosition.getElevation().intValue(), targetPosition.getElevation().intValue());
            } else
                assertNearBy(roundFraction(sourcePosition.getElevation(), 1), roundFraction(targetPosition.getElevation(), 1), 0.1);

        } else if (sourceFormat instanceof OziExplorerFormat) {
            assertNull(targetPosition.getElevation());
        } else if (sourceFormat instanceof CoPilotFormat || sourceFormat instanceof TourFormat)
            assertNull(sourcePosition.getElevation());
        else if (targetFormat instanceof CoPilotFormat || targetFormat instanceof GoPal3RouteFormat ||
                targetFormat instanceof GoPalTrackFormat ||
                targetFormat instanceof NavigatingPoiWarnerFormat || targetFormat instanceof NmnFormat ||
                targetFormat instanceof Route66Format || targetFormat instanceof TourFormat)
            assertNull(targetPosition.getElevation());
        else if (sourcePosition.getElevation() == null &&
                (targetFormat instanceof KmlFormat || targetFormat instanceof KmzFormat))
            assertEquals(0.0, targetPosition.getElevation());
        else if (sourcePosition.getElevation() == null &&
                targetFormat instanceof MagellanMapSendFormat)
            assertTrue(isEmpty(targetPosition.getElevation()));
    }

    private static void compareHeading(NavigationFormat sourceFormat, NavigationFormat targetFormat, int index, NavigationPosition sourcePosition, NavigationPosition targetPosition, RouteCharacteristics sourceCharacteristics, RouteCharacteristics targetCharacteristics) {
        Double sourceHeading = null;
        if (sourcePosition instanceof ExtendedSensorNavigationPosition extendedPosition) {
            sourceHeading = extendedPosition.getHeading();
        }
        if (sourcePosition instanceof TomTomPosition tomTomPosition) {
            sourceHeading = tomTomPosition.getHeading();
        }
        if (sourcePosition instanceof NmeaPosition nmeaPosition) {
            sourceHeading = nmeaPosition.getHeading();
        }

        Double targetHeading = null;
        if (targetPosition instanceof ExtendedSensorNavigationPosition extendedPosition) {
            targetHeading = extendedPosition.getHeading();
        }
        if (targetPosition instanceof TomTomPosition tomTomPosition) {
            targetHeading = tomTomPosition.getHeading();
        }
        if (targetPosition instanceof NmeaPosition nmeaPosition) {
            targetHeading = nmeaPosition.getHeading();
        }

        if (targetFormat instanceof ColumbusGpsFormat || targetFormat instanceof GpsTunerFormat) {
            if (sourceFormat instanceof GoPalTrackFormat || sourceFormat instanceof ColumbusGpsFormat ||
                    sourceFormat instanceof Gpx10Format && sourceCharacteristics.equals(Track) ||
                    sourceFormat instanceof Gpx11Format || sourceFormat instanceof NmeaFormat ||
                    sourceFormat instanceof GpsTunerFormat || sourceFormat instanceof TomTomRouteFormat ||
                    sourceFormat instanceof Iblue747Format) {
                assertNotNull(sourceHeading);
                assertNotNull(targetHeading);
                assertEquals(targetHeading.intValue(), sourceHeading.intValue(), "Heading " + index + " does not match");
            } else {
                assertNull(sourceHeading);
                assertNotNull(targetHeading);
            }

            // both formats support heading with 0 fraction digits
        } else if ((sourceHeading != null && targetHeading != null) &&
                ((sourceFormat instanceof GoPalTrackFormat && targetFormat instanceof NmeaFormat) ||
                (sourceFormat instanceof GpsTunerFormat && targetFormat instanceof NmeaFormat) ||
                (sourceFormat instanceof GpxFormat && targetFormat instanceof NmeaFormat) ||
                (sourceFormat instanceof GpsTunerFormat && targetFormat instanceof GoPalTrackFormat))) {
            assertEquals(roundFraction(sourceHeading, 0), roundFraction(targetHeading, 0), "Heading " + index + " does not match");

            // both formats support heading with 1 fraction digit
        } else if ((sourceHeading != null && targetHeading != null) &&
                (sourceFormat instanceof ColumbusGpsBinaryFormat || sourceFormat instanceof ColumbusGpsFormat ||
                        sourceFormat instanceof CsvFormat || sourceFormat instanceof GoPalTrackFormat ||
                        sourceFormat instanceof GpsTunerFormat || sourceFormat instanceof GpxFormat || sourceFormat instanceof HaicomLoggerFormat ||
                        sourceFormat instanceof GarminTxtFormat ||
                        sourceFormat instanceof Iblue747Format || sourceFormat instanceof NmeaFormat ||
                        sourceFormat instanceof TomTomRouteFormat) &&
                (targetFormat instanceof CsvFormat || targetFormat instanceof GoPalTrackFormat ||
                        targetFormat instanceof GpxFormat || sourceFormat instanceof HaicomLoggerFormat ||
                        targetFormat instanceof Iblue747Format || targetFormat instanceof NmeaFormat ||
                        targetFormat instanceof TomTomRouteFormat)) {
            assertEquals(roundFraction(targetHeading, 1), roundFraction(sourceHeading, 1), "Heading " + index + " does not match");
        } else if (targetFormat instanceof GoPalTrackFormat || targetFormat instanceof  HaicomLoggerFormat ||
                (sourceFormat instanceof GpxFormat && targetFormat instanceof CsvFormat) ||
                (sourceFormat instanceof GpxFormat && targetFormat instanceof ExcelFormat) ||
                (sourceFormat instanceof QstarzQ1000Format && targetFormat instanceof Iblue747Format)) {
            assertNull(sourceHeading);
            assertNotNull(targetHeading);
        } else if (!(targetFormat instanceof GarminTxtFormat))
            // Garmin text files hold the course of each leg, computed from the positions when written
            assertNull(targetHeading, "Heading " + index + " is not null: " + targetHeading);
    }

    private static void compareHdop(NavigationFormat sourceFormat, NavigationFormat targetFormat, int index, NavigationPosition sourcePosition, NavigationPosition targetPosition) {
        Double sourceHdop = null;
        if (sourcePosition instanceof Wgs84Position wgs84Position) {
            sourceHdop = wgs84Position.getHdop();
        }
        if (sourcePosition instanceof NmeaPosition nmeaPosition) {
            sourceHdop = nmeaPosition.getHdop();
        }

        Double targetHdop = null;
        if (targetPosition instanceof Wgs84Position wgs84TargetPosition) {
            targetHdop = wgs84TargetPosition.getHdop();
        }
        if (targetPosition instanceof NmeaPosition nmeaPosition) {
            targetHdop = nmeaPosition.getHdop();
        }

        if ((sourceFormat instanceof ColumbusFusionFormat || sourceFormat instanceof ColumbusGpsType1Format ||
                sourceFormat instanceof GoPalTrackFormat ||
                sourceFormat instanceof GpxFormat || sourceFormat instanceof NmeaFormat ||
                sourceFormat instanceof QstarzQ1000Format) &&
                (targetFormat instanceof ColumbusFusionFormat || targetFormat instanceof ColumbusGpsType1Format ||
                        targetFormat instanceof GoPalTrackFormat ||
                        targetFormat instanceof Gpx10Format || targetFormat instanceof Gpx11Format ||
                        targetFormat instanceof NmeaFormat || targetFormat instanceof QstarzQ1000Format)) {
            assertEquals(targetHdop, sourceHdop, "Hdop " + index + " does not match");
        } else if (targetFormat instanceof GoPalTrackFormat ||
                (sourceFormat instanceof Iblue747Format && targetFormat instanceof QstarzQ1000Format)) {
            assertNotNull(targetHdop, "Hdop " + index + " is not null: " + targetHdop);
        } else
            assertNull(targetHdop, "Hdop " + index + " is not null: " + targetHdop);
    }

    private static void comparePdop(NavigationFormat sourceFormat, NavigationFormat targetFormat, int index, NavigationPosition sourcePosition, NavigationPosition targetPosition) {
        Double sourcePdop = null;
        if (sourcePosition instanceof Wgs84Position wgs84Position) {
            sourcePdop = wgs84Position.getPdop();
        }
        if (sourcePosition instanceof NmeaPosition nmeaPosition) {
            sourcePdop = nmeaPosition.getPdop();
        }

        Double targetPdop = null;
        if (targetPosition instanceof Wgs84Position wgs84TargetPosition) {
            targetPdop = wgs84TargetPosition.getPdop();
        }
        if (targetPosition instanceof NmeaPosition nmeaPosition) {
            targetPdop = nmeaPosition.getPdop();
        }

        if ((sourceFormat instanceof ColumbusGpsType1Format || sourceFormat instanceof GpxFormat || sourceFormat instanceof NmeaFormat) &&
                (targetFormat instanceof ColumbusGpsType1Format || targetFormat instanceof Gpx10Format ||
                        targetFormat instanceof Gpx11Format || targetFormat instanceof NmeaFormat)) {
            assertEquals(targetPdop, sourcePdop, "Pdop " + index + " does not match");
        } else if (sourceFormat instanceof GoPalTrackFormat || targetFormat instanceof ColumbusGpsType1Format) {
            assertNull(sourcePdop, "Pdop " + index + " is not null: " + sourcePdop);
        } else
            assertNull(targetPdop, "Pdop " + index + " is not null: " + targetPdop);
    }

    private static void compareVdop(NavigationFormat sourceFormat, NavigationFormat targetFormat, int index, NavigationPosition sourcePosition, NavigationPosition targetPosition) {
        Double sourceVdop = null;
        if (sourcePosition instanceof Wgs84Position wgs84Position) {
            sourceVdop = wgs84Position.getVdop();
        }
        if (sourcePosition instanceof NmeaPosition nmeaPosition) {
            sourceVdop = nmeaPosition.getVdop();
        }

        Double targetVdop = null;
        if (targetPosition instanceof Wgs84Position wgs84TargetPosition) {
            targetVdop = wgs84TargetPosition.getVdop();
        }
        if (targetPosition instanceof NmeaPosition nmeaPosition) {
            targetVdop = nmeaPosition.getVdop();
        }

        if ((sourceFormat instanceof ColumbusGpsType1Format || sourceFormat instanceof GpxFormat || sourceFormat instanceof NmeaFormat) &&
                (targetFormat instanceof ColumbusGpsType1Format || targetFormat instanceof Gpx10Format ||
                        targetFormat instanceof Gpx11Format || targetFormat instanceof NmeaFormat)) {
            assertEquals(targetVdop, sourceVdop, "Vdop " + index + " does not match");
        } else if (sourceFormat instanceof GoPalTrackFormat) {
            assertNull(sourceVdop, "Vdop " + index + " is not null: " + sourceVdop);
        } else
            assertNull(targetVdop, "Vdop " + index + " is not null: " + targetVdop);
    }

    private static void compareSatellites(NavigationFormat sourceFormat, NavigationFormat targetFormat, int index, NavigationPosition sourcePosition, NavigationPosition targetPosition) {
        Integer sourceSatellites = null;
        if (sourcePosition instanceof Wgs84Position wgs84Position) {
            sourceSatellites = wgs84Position.getSatellites();
        }
        if (sourcePosition instanceof NmeaPosition nmeaPosition) {
            sourceSatellites = nmeaPosition.getSatellites();
        }

        Integer targetSatellites = null;
        if (targetPosition instanceof Wgs84Position wgs84TargetPosition) {
            targetSatellites = wgs84TargetPosition.getSatellites();
        }
        if (targetPosition instanceof NmeaPosition nmeaPosition) {
            targetSatellites = nmeaPosition.getSatellites();
        }

        if ((sourceFormat instanceof ColumbusFusionFormat || sourceFormat instanceof GpxFormat ||
                sourceFormat instanceof GoPalTrackFormat ||
                sourceFormat instanceof NmeaFormat || sourceFormat instanceof QstarzQ1000Format) &&
                (targetFormat instanceof ColumbusFusionFormat || targetFormat instanceof Gpx10Format ||
                        targetFormat instanceof Gpx11Format ||
                        targetFormat instanceof GoPalTrackFormat || targetFormat instanceof NmeaFormat ||
                        targetFormat instanceof QstarzQ1000Format)) {
            assertEquals(targetSatellites, sourceSatellites, "Satellites " + index + " does not match");
        } else if (targetFormat instanceof GoPalTrackFormat || targetFormat instanceof QstarzQ1000Format) {
            assertNotNull(targetSatellites, "Satellites " + index + " is null");
        } else
            assertNull(targetSatellites, "Satellites " + index + " is not null: " + targetSatellites);
    }

    private static String getAlanWaypointsAndRoutesPositionDescription(NavigationPosition position) {
        String description = position.getDescription();
        int index = description.indexOf(';');
        if (index != -1)
            description = description.substring(0, index);
        return trim(description, 8);
    }

    private static String getColumbusGpsDescription(NavigationPosition position) {
        String description = position.getDescription();
        if (description == null)
            return null;
        return description.replace("Waypoint", "Position").replaceAll(",", ";");
    }

    private static String spaceUmlauts(String str) {
        return str.replaceAll("\u00e4", "  ").replaceAll("\u00fc", "  ").replaceAll("\u00df", "  ")
                .replaceAll("\u00f6", "  ");
    }

    private static String getGarminMapSource6PositionDescription(NavigationPosition position) {
        String description = spaceUmlauts(position.getDescription());
        if (description.startsWith("STATION")) {
            int index = description.indexOf(';');
            if (index != -1)
                return trim(description.substring(index + 1));
        }
        int index = description.indexOf('@');
        if (index != -1)
            return trim(description.substring(0, index) + description.substring(index + 2));
        return description;
    }

    private static String getGarminPcx5PositionDescription(NavigationPosition position) {
        return nameDescription(garminUmlauts(trim(position.getDescription(), 39)), 6, 4);
    }

    // a name that is taken already is made unique within its six characters (D21), as "Wayp.1" for "Waypoi"
    private static boolean isGarminPcx5UniqueName(String sourceDescription, String targetDescription) {
        if (sourceDescription == null || targetDescription == null)
            return false;
        int sourceSeparator = sourceDescription.indexOf(';'), targetSeparator = targetDescription.indexOf(';');
        String sourceName = sourceSeparator != -1 ? sourceDescription.substring(0, sourceSeparator) : sourceDescription;
        String targetName = targetSeparator != -1 ? targetDescription.substring(0, targetSeparator) : targetDescription;
        String sourceRest = sourceSeparator != -1 ? sourceDescription.substring(sourceSeparator) : "";
        String targetRest = targetSeparator != -1 ? targetDescription.substring(targetSeparator) : "";
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(.*)\\.\\d+").matcher(targetName);
        return sourceRest.equals(targetRest) && matcher.matches() && sourceName.startsWith(matcher.group(1));
    }

    private static String getGarminPoiPositionDescription(NavigationPosition position) {
        String description = position.getDescription();
        if (description == null)
            return null;
        description = description.replaceAll("  ", " ");
        return trim(description, 45);
    }

    private static String getGarminPoiDbPositionDescription(NavigationPosition position) {
        String description = position.getDescription();
        if (description == null)
            return null;
        return trim(nameDescription(garminUmlauts(description).replaceAll(",", ""), 24, MAX_VALUE), 50);
    }

    private static String getGoRiderGpsDescription(NavigationPosition position) {
        String description = position.getDescription();
        if (description == null)
            return null;
        return description.replaceAll("\"", ";");
    }

    private static String getMagellanMapSendPositionDescription(NavigationPosition position) {
        String description = position.getDescription();
        if (description.startsWith("WPT")) {
            int index = description.indexOf(';');
            if (index != -1)
                description = description.substring(index + 1);
        }
        return trim(trimSpaces(description), 19);
    }

    // GPS TrackMaker keeps the name of a position in 10 characters: a longer name is only kept if it is all there is,
    // as the description field then holds it in full
    private static String getGpsTrackMakerPositionDescription(NavigationPosition position) {
        String description = position.getDescription();
        int index = description.indexOf(';');
        if (index == -1)
            return description;
        return trim(description.substring(0, index), 10).trim() + "; " + description.substring(index + 1).trim();
    }

    private static String getTourExchangePositionDescription(NavigationPosition position) {
        String description = position.getDescription();
        if (description == null)
            return null;
        description = spaceUmlauts(description);
        int index = description.indexOf(";");
        if (index == -1)
            return description;
        String name = description.substring(0, index);
        description = description.substring(index + 1);
        return trimDot1Substring(name) + ";" + trim(description);

    }

    private static String getFlightPlanPositionDescription(NavigationPosition position) {
        String description = position.getDescription();
        if (description == null)
            return null;
        description = description.replaceAll(";", "");
        description = description.replaceAll(",", "");
        description = description.replaceAll(" ", "");
        description = description.toUpperCase();
        return trim(description, 25);
    }

    private static String getNavigatingPoiWarnerDescription(NavigationPosition position) {
        String description = position.getDescription();
        if (description == null)
            return null;
        return description.replaceAll(",", ";").replaceAll("\"", ";");
    }


    private static void compareDescription(NavigationFormat sourceFormat, NavigationFormat targetFormat, int index,
                                           NavigationPosition sourcePosition, NavigationPosition targetPosition,
                                           boolean descriptionPositionNames, RouteCharacteristics sourceCharacteristics,
                                           RouteCharacteristics targetCharacteristics) {
        // Test only if a position has not been commented by us
        String description = targetPosition.getDescription();
        if (!(sourcePosition.getDescription() == null && description.startsWith("Position"))) {
            if (targetFormat instanceof AlanTrackLogFormat || targetFormat instanceof CompeGPSDataFormat ||
                    (targetFormat instanceof GarminMapSource6Format && targetCharacteristics.equals(Track) && sourceFormat instanceof GpxFormat && sourceCharacteristics.equals(Track)) ||
                    (targetFormat instanceof GarminMapSource5Format && targetCharacteristics.equals(Track) && sourceFormat instanceof GpxFormat && sourceCharacteristics.equals(Track)) ||
                    (targetFormat instanceof GpsTrackMakerFormat && targetCharacteristics.equals(Track)) ||
                    targetFormat instanceof GoPalTrackFormat || targetFormat instanceof GpsTunerFormat ||
                    targetFormat instanceof HaicomLoggerFormat || targetFormat instanceof Igo8RouteFormat ||
                    targetFormat instanceof KompassFormat ||
                    targetFormat instanceof MagicMapsIktFormat || targetFormat instanceof MagicMapsPthFormat ||
                    targetFormat instanceof NavigonCruiserFormat ||
                    targetFormat instanceof OvlFormat ||
                    (targetFormat instanceof OziExplorerFormat && targetCharacteristics.equals(Track)) ||
                    ((targetFormat instanceof KmlFormat || targetFormat instanceof KmzFormat) && !targetCharacteristics.equals(Waypoints) && !descriptionPositionNames))
                assertTrue(description.startsWith("Position"), "Description " + index + " does not match: " + description);
            else if (targetFormat instanceof TcxFormat) {
                assertTrue(description.startsWith("Position") || description.endsWith("seconds"),
                        "Description " + index + " does not match: " + description);
            }
            else if (sourceFormat instanceof AlanTrackLogFormat)
                assertEquals(sourcePosition.getDescription(), description, "Description " + index + " does not match");
            else if (sourceFormat instanceof ExcelFormat) {
                // could define a pattern to recognize when a KML target contains synthetic descriptions
                if (!description.startsWith("Position"))
                    assertEquals(sourcePosition.getDescription(), description, "Description " + index + " does not match");
            } else if (targetFormat instanceof AlanWaypointsAndRoutesFormat)
                assertEquals(getAlanWaypointsAndRoutesPositionDescription(sourcePosition), getAlanWaypointsAndRoutesPositionDescription(targetPosition), "Description " + index + " does not match");
            else if (sourceFormat instanceof BcrFormat && targetFormat instanceof TomTomRouteFormat) {
                BcrPosition bcrPosition = (BcrPosition) sourcePosition;
                assertEquals(escapeBcr(bcrPosition.getCity() + (bcrPosition.getStreet() != null ? "," + bcrPosition.getStreet() : "")), description, "Description " + index + " does not match");
            } else if (sourceFormat instanceof GarminPoiFormat && targetFormat instanceof GarminPoiDbFormat) {
                String sourceName = getGarminPoiDbPositionDescription(sourcePosition);
                String targetName = getGarminPoiDbPositionDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (targetFormat instanceof GarminPoiDbFormat) {
                String sourceName = getGarminPoiDbPositionDescription(sourcePosition);
                String targetName = getGarminPoiDbPositionDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (targetFormat instanceof GarminPoiFormat) {
                String sourceName = getGarminPoiPositionDescription(sourcePosition);
                String targetName = getGarminPoiPositionDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (targetFormat instanceof OziExplorerFormat && targetCharacteristics.equals(Waypoints))
                assertEquals(garminUmlauts(trim(sourcePosition.getDescription().replace(",", ""), 50)), garminUmlauts(trim(trimSpeedDescription(description), 50)), "Description " + index + " does not match");
            else if (targetFormat instanceof OziExplorerFormat && targetCharacteristics.equals(Route))
                assertEquals(garminUmlauts(trim(sourcePosition.getDescription().replace(",", ""), 8)), trim(trimSpeedDescription(description), 8), "Description " + index + " does not match");
            else if (targetFormat instanceof TomTomRouteFormat) {
                String targetDescription = description;
                // strip tripmaster prefix if required
                int colonIndex = targetDescription.lastIndexOf(" : ");
                if (colonIndex == -1)
                    colonIndex = targetDescription.lastIndexOf(" - ");
                if (colonIndex != -1)
                    targetDescription = targetDescription.substring(colonIndex + 3);
                assertEquals(sourcePosition.getDescription().replaceAll("\\|", ";"), targetDescription, "Description " + index + " does not match");
            } else if (targetFormat instanceof ColumbusGpsFormat) {
                String sourceName = getColumbusGpsDescription(sourcePosition);
                String targetName = getColumbusGpsDescription(targetPosition);
                assertTrue(sourceName.startsWith(targetName), "Description " + index + " does not match");
            } else if (targetFormat instanceof MagellanExploristFormat || targetFormat instanceof MagellanRouteFormat || targetFormat instanceof NmeaFormat)
                assertEquals(sourcePosition.getDescription().replaceAll(",", ";"), description, "Description " + index + " does not match");
            else if (targetFormat instanceof Nmn4Format || targetFormat instanceof Nmn5Format)
                assertEquals(escapeNmn4and5(sourcePosition.getDescription()), description, "Description " + index + " does not match");
            else if (targetFormat instanceof Nmn6Format)
                assertEquals(escapeNmn6(sourcePosition.getDescription()), description, "Description " + index + " does not match");
            else if (targetFormat instanceof Nmn6FavoritesFormat)
                assertEquals(escapeNmn6Favorites(sourcePosition.getDescription().toUpperCase()), description, "Description " + index + " does not match");
            else if (targetFormat instanceof Nmn7Format)
                assertEquals(trimSpaces(sourcePosition.getDescription()), trimSpaces(description), "Description " + index + " does not match");
            else if (sourceFormat instanceof GarminPcx5Format && targetFormat instanceof MagellanMapSendFormat) {
                // makes no sense, as the result is "WPT001" from a "D22081..." source
                assertTrue(true);
            } else if (targetFormat instanceof MagellanMapSendFormat) {
                String sourceName = getMagellanMapSendPositionDescription(sourcePosition);
                String targetName = getMagellanMapSendPositionDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (targetFormat instanceof GpsTrackMakerFormat) {
                assertEquals(getGpsTrackMakerPositionDescription(sourcePosition), trimSpeedDescription(description), "Description " + index + " does not match");
            } else if (targetFormat instanceof GarminPcx5Format) {
                String sourceName = getGarminPcx5PositionDescription(sourcePosition);
                String targetName = getGarminPcx5PositionDescription(targetPosition);
                if (!isGarminPcx5UniqueName(sourceName, targetName))
                    assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (targetFormat instanceof Route66Format)
                assertEquals(toMixedCase(sourcePosition.getDescription()), description, "Description " + index + " does not match");
            else if (sourceFormat instanceof GarminMapSource5Format || sourceFormat instanceof GarminMapSource6Format ||
                    targetFormat instanceof GarminMapSource5Format || targetFormat instanceof GarminMapSource6Format) {
                String sourceName = getGarminMapSource6PositionDescription(sourcePosition);
                String targetName = getGarminMapSource6PositionDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (sourceFormat instanceof NavigatingPoiWarnerFormat || targetFormat instanceof NavigatingPoiWarnerFormat) {
                String sourceName = getNavigatingPoiWarnerDescription(sourcePosition);
                String targetName = getNavigatingPoiWarnerDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (targetFormat instanceof GlopusFormat) {
                String sourceName = getNavigatingPoiWarnerDescription(sourcePosition);
                String targetName = getNavigatingPoiWarnerDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (targetFormat instanceof GoRiderGpsFormat) {
                String sourceName = getGoRiderGpsDescription(sourcePosition);
                String targetName = getGoRiderGpsDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (sourceFormat instanceof TourExchangeFormat) {
                String sourceName = getTourExchangePositionDescription(sourcePosition);
                String targetName = getTourExchangePositionDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (targetFormat instanceof XPlaneFlightPlanFormat) {
                // the identifiers of X-Plane cannot contain white space; a default description like
                // "Position 1" gets its space back when the identifier is read
                String source = sourcePosition.getDescription().trim();
                assertEquals(isDefaultDescription(source) ? source : source.replaceAll("\\s+", "_"), description, "Description " + index + " does not match");
            } else if (sourceFormat instanceof GpxFormat) {
                assertEquals(sourcePosition.getDescription().trim(), trimSpeedDescription(description), "Description " + index + " does not match");
            } else if (sourceFormat instanceof OpelNaviFormat) {
                String sourceName = getTourExchangePositionDescription(sourcePosition);
                String targetName = getTourExchangePositionDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else if (targetFormat instanceof GarminFlightPlanFormat) {
                String sourceName = getFlightPlanPositionDescription(sourcePosition);
                String targetName = getFlightPlanPositionDescription(targetPosition);
                assertEquals(sourceName, targetName, "Description " + index + " does not match");
            } else
                assertEquals(sourcePosition.getDescription(), description, "Description " + index + " does not match");
        }
    }

    @SuppressWarnings({"UnusedDeclaration"})
    private static void compareSpeed(NavigationFormat sourceFormat, NavigationFormat targetFormat, int index, NavigationPosition sourcePosition, NavigationPosition targetPosition, RouteCharacteristics sourceCharacteristics, RouteCharacteristics targetCharacteristics) {
        if (sourcePosition.getSpeed() != null && targetPosition.getSpeed() != null &&
                // Garmin text files hold the speed of each leg, computed from positions and times when written
                !(targetFormat instanceof GarminTxtFormat)) {
            if ((sourceFormat instanceof GpsTunerFormat && targetFormat instanceof NmeaFormat) ||
                    (sourceFormat instanceof GpxFormat && targetFormat instanceof NmeaFormat)) {
                assertNearBy(sourcePosition.getSpeed(), targetPosition.getSpeed(), 0.05);
            } else if ((sourceFormat instanceof ColumbusGpsFormat || sourceFormat instanceof GoPalTrackFormat ||
                    sourceFormat instanceof GpsTunerFormat || sourceFormat instanceof GpxFormat || sourceFormat instanceof NmeaFormat) &&
                    targetFormat instanceof ColumbusGpsFormat) {
                assertEquals(sourcePosition.getSpeed().intValue(), targetPosition.getSpeed().intValue(), "Speed " + index + " does not match");
            } else if (sourceFormat instanceof ColumbusGpsFormat && targetFormat instanceof NmeaFormat) {
                assertNearBy(sourcePosition.getSpeed(), targetPosition.getSpeed(), 0.1);
            } else if (sourceFormat instanceof NmeaFormat || targetFormat instanceof NmeaFormat ||
                    (sourceFormat instanceof Gpx10Format && targetFormat instanceof AlanTrackLogFormat) ||
                    sourceFormat instanceof GpsTunerFormat ||
                    sourceFormat instanceof GoPalTrackFormat ||
                    (sourceFormat instanceof Gpx10Format && sourceCharacteristics.equals(Track)) ||
                    targetFormat instanceof GoPalTrackFormat) {
                assertNearBy(sourcePosition.getSpeed(), targetPosition.getSpeed(), 0.1);
            } else if (sourceFormat instanceof QstarzQ1000Format && targetFormat instanceof ColumbusGpsFormat) {
                assertEquals(sourcePosition.getSpeed().intValue(), targetPosition.getSpeed().intValue(), "Speed " + index + " does not match");
            } else if (sourceFormat instanceof Iblue747Format && targetFormat instanceof ColumbusGpsFormat) {
                assertEquals(sourcePosition.getSpeed().intValue(), targetPosition.getSpeed().intValue(), "Speed " + index + " does not match");
            } else if (sourceFormat instanceof Iblue747Format || sourceFormat instanceof Flightradar24Format || targetFormat instanceof Flightradar24Format ||
                    sourceFormat instanceof FitFormat && targetFormat instanceof GpxFormat) {
                assertNearBy(roundFraction(sourcePosition.getSpeed(), 1), roundFraction(targetPosition.getSpeed(), 1), 1.5);
            } else if (sourceFormat instanceof ColumbusGpsBinaryFormat && targetFormat instanceof GpxFormat) {
                assertNearBy(roundFraction(sourcePosition.getSpeed(), 1) + 1.0, roundFraction(targetPosition.getSpeed(), 1) + 1.0, 5.0);
            } else if (targetFormat instanceof AlanTrackLogFormat || targetFormat instanceof GpxFormat) {
                assertNearBy(roundFraction(sourcePosition.getSpeed(), 1), roundFraction(targetPosition.getSpeed(), 1), 1.5);
            } else {
                assertEquals(roundFraction(sourcePosition.getSpeed(), 1), roundFraction(targetPosition.getSpeed(), 1), "Speed " + index + " does not match");
            }
        }
    }

    private static void compareTime(NavigationFormat sourceFormat, NavigationFormat targetFormat, int index, NavigationPosition sourcePosition, NavigationPosition targetPosition, RouteCharacteristics targetCharacteristics) {
        if (sourcePosition.hasTime() && targetPosition.hasTime()) {
            if (targetFormat instanceof KmlFormat && targetCharacteristics.equals(Track)) {
                assertNotNull(sourcePosition.getTime());
                assertNotNull(targetPosition.getTime());
            } else if (sourceFormat instanceof GeoJsonFormat || sourceFormat instanceof GoPalTrackFormat ||
                    sourceFormat instanceof GroundTrackFormat || targetFormat instanceof GeoJsonFormat ||
                    targetFormat instanceof GoPalTrackFormat || targetFormat instanceof GroundTrackFormat ||
                    // Garmin PCX5 has times in seconds; they survive since the native format reads what it writes (#389)
                    targetFormat instanceof GarminPcx5Format || targetFormat instanceof GarminTxtFormat) {
                DateFormat format = DateFormat.getTimeInstance();
                format.setTimeZone(UTC);
                String sourceTime = format.format(sourcePosition.getTime().getTime());
                String targetTime = format.format(targetPosition.getTime().getTime());
                assertEquals(sourceTime, targetTime, "Time " + index + " does not match");
            } else if (targetFormat instanceof OziExplorerFormat) {
                SimpleDateFormat format = new SimpleDateFormat("HH:mm");
                format.setTimeZone(UTC);
                String sourceTime = format.format(sourcePosition.getTime().getTime());
                String targetTime = format.format(targetPosition.getTime().getTime());
                assertEquals(sourceTime, targetTime, "Time " + index + " does not match");
            } else {
                SimpleDateFormat format = new SimpleDateFormat("HH:mm:ss.SSS");
                format.setTimeZone(UTC);
                String sourceTime = format.format(sourcePosition.getTime().getTime());
                String targetTime = format.format(targetPosition.getTime().getTime());
                assertEquals(sourceTime, targetTime, "Time " + index + " does not match");
            }
        } else if ((sourceFormat instanceof Gpx11Format || sourceFormat instanceof TcxFormat) && targetFormat instanceof TcxFormat) {
            assertNull(sourcePosition.getTime());
        } else if (targetFormat instanceof AlanTrackLogFormat || targetFormat instanceof BcrFormat ||
                targetFormat instanceof GarminMapSource5Format || targetFormat instanceof GarminPcx5Format ||
                targetFormat instanceof GlopusFormat || targetFormat instanceof MagellanRouteFormat ||
                targetFormat instanceof MSFSFlightPlanFormat || targetFormat instanceof NmnFormat ||
                targetFormat instanceof SeeYouWaypointFormat || targetFormat instanceof TomTomRouteFormat || targetFormat instanceof TourFormat ||
                targetFormat instanceof XPlaneFlightPlanFormat || targetFormat instanceof LittleNavmapFlightPlanFormat) {
            assertNull(targetPosition.getTime());
        } else if (targetFormat instanceof GoPalTrackFormat) {
            assertNull(sourcePosition.getTime());
            assertNotNull(targetPosition.getTime());
        } else if (sourceFormat instanceof GpsTunerFormat && targetFormat instanceof KmlFormat ||
                sourceFormat instanceof FlightRecorderDataFormat && targetFormat instanceof KmlFormat ||
                sourceFormat instanceof FitFormat && targetFormat instanceof KmlFormat ||
                sourceFormat instanceof CompeGPSDataFormat && targetFormat instanceof KmlFormat ||
                sourceFormat instanceof ExcelFormat && targetFormat instanceof KmlFormat ||
                sourceFormat instanceof HaicomLoggerFormat && targetFormat instanceof KmlFormat ||
                sourceFormat instanceof NavilinkFormat && targetFormat instanceof NavigatingPoiWarnerFormat ||
                sourceFormat instanceof OziExplorerFormat ||
                // Garmin PCX5 times are read since #389, Magellan MapSend waypoints have none
                sourceFormat instanceof GarminPcx5Format && targetFormat instanceof MagellanMapSendFormat ||
                sourceFormat instanceof GpxFormat && targetFormat instanceof GoRiderGpsFormat ||
                sourceFormat instanceof ColumbusGpsFormat && targetFormat instanceof CoPilotFormat ||
                sourceFormat instanceof ColumbusGpsBinaryFormat && targetFormat instanceof CoPilotFormat ||
                sourceFormat instanceof Iblue747Format && targetFormat instanceof CoPilotFormat ||
                sourceFormat instanceof QstarzQ1000Format && targetFormat instanceof CoPilotFormat) {
            assertNotNull(sourcePosition.getTime());
            assertNull(targetPosition.getTime());
        } else if (targetFormat instanceof ExcelFormat) {
            if (sourcePosition.getTime() == null)
                assertCalendarEquals(calendar(1899, 12, 30, 23, 0, 0), targetPosition.getTime());
            else
                assertEquals(sourcePosition.getTime(), targetPosition.getTime(), "Time " + index + " does not match");
        } else
            assertEquals(sourcePosition.getTime(), targetPosition.getTime(), "Time " + index + " does not match");
    }

    private static String trimSuffix(String str, String suffix) {
        if (str == null)
            return null;
        int index = str.indexOf(suffix);
        return index != -1 ? str.substring(0, index) : str;
    }

    private static String trimSpeedDescription(String str) {
        return trimSuffix(str, "; Speed");
    }

    private static String trimDot1Substring(String str) {
        return trimSuffix(str, ".1");
    }

    private static String garminUmlauts(String str) {
        return str.replace("\u00e4", "?").replace("\u00f6", "?").replace("\u00fc", "?").replace("\u00df", "$").replace("\u00d6", "?").
                replace("\ufffd", "?");
    }

    private static String nameDescription(String str, int nameMaximum, int descriptionMaximum) {
        if (str == null)
            return null;
        int index = str.indexOf(";");
        if (index == -1)
            return str;
        String name = str.substring(0, min(nameMaximum, index));
        name = name.trim();
        String description = str.substring(index + 1);
        description = description.substring(0, min(description.length(), descriptionMaximum));
        description = description.trim();
        return name + ";" + description;
    }

    private static String escapeBcr(String str) {
        return str != null ? str.replace("|", ";") : null;
    }

    private static String escapeNmn4and5(String str) {
        if (str != null && str.length() > 2)
            str = toMixedCase(str);
        return str != null ? str.replaceAll("\\|", ";") : null;
    }

    private static String escapeNmn6(String str) {
        return str != null ? str.replaceAll("[\\[|\\]]", ";") : null;
    }

    private static String escapeNmn6Favorites(String str) {
        return str != null ? toMixedCase(str.replaceAll("[\\[|\\||\\]]", "").replaceAll("\u00df", "ss")) : null;
    }

    private static String trimSpaces(String str) {
        return str != null ? str.replaceAll(" ", "") : null;
    }

    public static void comparePositions(BaseRoute<?, ?> sourceRoute, NavigationFormat sourceFormat,
                                        BaseRoute<?, ?> targetRoute, NavigationFormat targetFormat,
                                        boolean descriptionPositionNames) {
        if (sourceFormat instanceof Route66Format && targetFormat instanceof TomTomPoiFormat) {
            // both formats support no ordering
            assertTrue(true);
        } else if (targetFormat instanceof TomTomPoiFormat) {
            assertEquals(sourceRoute.getPositionCount(), targetRoute.getPositionCount());
            comparePositions(sourceRoute.getPositions().subList(0, 1), sourceFormat, targetRoute.getPositions().subList(0, 1), targetFormat, descriptionPositionNames, false, sourceRoute.getCharacteristics(), targetRoute.getCharacteristics());
            comparePositions(sourceRoute.getPositions().subList(sourceRoute.getPositionCount() - 1, sourceRoute.getPositionCount()), sourceFormat, targetRoute.getPositions().subList(1, 2), targetFormat, descriptionPositionNames, false, sourceRoute.getCharacteristics(), targetRoute.getCharacteristics());
            // TomTomPoiFormat has no order of the positions except for first and second
            // comparePositions(sourceRoute.getPositions().subList(1, sourceRoute.getPositionCount() - 1), sourceFormat, targetRoute.getPositions().subList(2, targetRoute.getPositionCount() - 2), targetFormat, false, targetRoute.getCharacteristics());
        } else {
            assertEquals(sourceRoute.getPositionCount(), targetRoute.getPositionCount());
            comparePositions(sourceRoute.getPositions(), sourceFormat, targetRoute.getPositions(), targetFormat, descriptionPositionNames, false, sourceRoute.getCharacteristics(), targetRoute.getCharacteristics());
        }
    }

    public static void comparePositions(List<? extends BaseNavigationPosition> sourcePositions,
                                        NavigationFormat sourceFormat,
                                        List<? extends BaseNavigationPosition> targetPositions,
                                        NavigationFormat targetFormat,
                                        boolean descriptionPositionNames,
                                        boolean compareByEquals,
                                        RouteCharacteristics sourceCharacteristics,
                                        RouteCharacteristics targetCharacteristics) {
        for (int i = 0; i < sourcePositions.size(); i++) {
            NavigationPosition sourcePosition = sourcePositions.get(i);
            NavigationPosition targetPosition = targetPositions.get(i);
            comparePosition(sourceFormat, targetFormat, i, sourcePosition, targetPosition, descriptionPositionNames, sourceCharacteristics, targetCharacteristics);
        }
        if (!compareByEquals)
            return;
        for (int i = 0; i < sourcePositions.size(); i++) {
            NavigationPosition sourcePosition = sourcePositions.get(i);
            // don't fail if a position has been commented by us
            if (sourcePosition.getDescription() == null)
                sourcePosition.setDescription("Position " + (i + 1));
            NavigationPosition targetPosition = targetPositions.get(i);
            assertEquals(sourcePosition, targetPosition, "Position " + i + " is not equal");
            assertEquals(sourcePositions, targetPositions);
        }
    }

    public static void compareSplitPositions(List<? extends BaseNavigationPosition> sourcePositions,
                                             NavigationFormat sourceFormat,
                                             List<? extends BaseNavigationPosition> targetPositions,
                                             NavigationFormat targetFormat,
                                             int fileNumber,
                                             int positionsPerFile,
                                             boolean duplicateFirstPosition,
                                             boolean descriptionPositionNames,
                                             RouteCharacteristics sourceCharacteristics,
                                             RouteCharacteristics targetCharacteristics) {
        int count = duplicateFirstPosition ? sourcePositions.size() : targetPositions.size();
        for (int i = 0; i < count; i++) {
            int index = i + positionsPerFile * fileNumber;
            NavigationPosition sourcePosition = sourcePositions.get(index);
            NavigationPosition targetPosition = targetPositions.get(i + (duplicateFirstPosition ? 1 : 0));
            comparePosition(sourceFormat, targetFormat, index, sourcePosition, targetPosition, descriptionPositionNames, sourceCharacteristics, targetCharacteristics);
        }
    }

    public static CompactCalendar calendar(File file, int hour, int minute, int second) {
        Calendar fileDate = Calendar.getInstance();
        fileDate.setTimeInMillis(file.lastModified());
        return calendar(fileDate.get(Calendar.YEAR), fileDate.get(Calendar.MONTH) + 1, fileDate.get(Calendar.DAY_OF_MONTH),
                hour, minute, second);
    }

    @SuppressWarnings("unchecked")
    public static void readFile(File source, int routeCount, boolean expectElevation, boolean expectTime, RouteCharacteristics... characteristics) throws IOException {
        NavigationFormatParser parser = new NavigationFormatParser(new AllNavigationFormatRegistry());
        ParserResult result = parser.read(source);
        assertNotNull(result);
        assertNotNull(result.getFormat());
        assertNotNull(result.getAllRoutes());
        assertEquals(routeCount, result.getAllRoutes().size());
        for (int i = 0; i < result.getAllRoutes().size(); i++) {
            BaseRoute route = result.getAllRoutes().get(i);
            assertNotNull(route);
            assertEquals(characteristics[i],
                    route.getCharacteristics(), "Route " + i + " from " + source + " is not " + characteristics[i]);
            assertTrue(route.getPositionCount() > 0);
            List<NavigationPosition> positions = route.getPositions();
            NavigationPosition previous = null;
            for (int j = 0; j < positions.size(); j++) {
                NavigationPosition position = positions.get(j);
                assertNotNull(position);
                assertNotNull(position.getLongitude());
                assertNotNull(position.getLatitude());
                if (expectElevation)
                    assertNotNull(position.getElevation(), "Position " + j + " has no elevation");
                if (expectTime) {
                    assertTrue(position.hasTime(), "Position " + j + " has no time");
                    if (previous != null)
                        assertFalse(position.getTime().getCalendar().before(previous.getTime().getCalendar()));
                }
                previous = position;
            }
        }
    }

    public static void readFiles(String prefix, String extension, int routeCount, boolean expectElevation, boolean expectTime, RouteCharacteristics... characteristics) throws IOException {
        List<File> files = collectFiles(new File(SAMPLE_PATH), extension);
        for (File file : files) {
            if (file.getName().startsWith(prefix))
                readFile(file, routeCount, expectElevation, expectTime, characteristics);
        }
    }

    public static List<GpxRoute> readGpxFile(GpxFormat format, String fileName) throws Exception {
        File source = new File(fileName);
        ParserContext<GpxRoute> context = new ParserContextImpl<>(source, fromMillis(source.lastModified()));
        format.read(new FileInputStream(source), context);
        return context.getRoutes();
    }

    public static List<KmlRoute> readKmlFile(BaseKmlFormat format, String fileName) throws Exception {
        File source = new File(fileName);
        NavigationFormatParser parser = new NavigationFormatParser(new AllNavigationFormatRegistry());
        ParserResult result = parser.read(source, singletonList(format));
        List<KmlRoute> routes = new ArrayList<>();
        for (BaseRoute route : result.getAllRoutes()) {
            if (route instanceof KmlRoute)
                routes.add((KmlRoute) route);
        }
        return routes;
    }

    public static List<TomTomRoute> readSampleTomTomRouteFile(String fileName, boolean setStartDateFromFile) throws Exception {
        File source = new File(SAMPLE_PATH + fileName);
        CompactCalendar startDate = null;
        if (setStartDateFromFile) {
            Calendar calendar = Calendar.getInstance();
            calendar.setTimeInMillis(source.lastModified());
            startDate = fromCalendar(calendar);
        }
        ParserContext<TomTomRoute> context = new ParserContextImpl<>(source, startDate);
        new TomTom5RouteFormat().read(new FileInputStream(source), context);
        return context.getRoutes();
    }

    public static List<NmeaRoute> readSampleNmeaFile(String fileName, boolean setStartDateFromFile) throws Exception {
        File source = new File(SAMPLE_PATH + fileName);
        CompactCalendar startDate = null;
        if (setStartDateFromFile) {
            Calendar calendar = Calendar.getInstance();
            calendar.setTimeInMillis(source.lastModified());
            startDate = fromCalendar(calendar);
        }
        ParserContext<NmeaRoute> context = new ParserContextImpl<>(source, startDate);
        new NmeaFormat().read(new FileInputStream(source), context);
        return context.getRoutes();
    }

    public static List<Wgs84Route> readSampleGopalTrackFile(String fileName, boolean setStartDateFromFile) throws Exception {
        File source = new File(SAMPLE_PATH + fileName);
        CompactCalendar startDate = null;
        if (setStartDateFromFile) {
            Calendar calendar = Calendar.getInstance();
            calendar.setTimeInMillis(source.lastModified());
            startDate = fromCalendar(calendar);
        }
        ParserContext<Wgs84Route> context = new ParserContextImpl<>(source, startDate);
        new GoPalTrackFormat().read(new FileInputStream(source), context);
        return context.getRoutes();
    }
}
