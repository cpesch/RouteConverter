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

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import slash.navigation.garmin.GarminPoiDbFormat;
import slash.navigation.common.NavigationPosition;
import slash.navigation.igo.Igo8TrackFormat;
import slash.navigation.garmin.GarminTxtFormat;
import slash.navigation.seeyou.SeeYouWaypointFormat;
import slash.navigation.url.UrlFormat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static java.io.File.createTempFile;
import static java.util.Arrays.asList;
import static java.util.Arrays.sort;
import static java.util.Collections.singletonList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.common.io.Files.collectFiles;
import static slash.common.io.Files.getExtension;
import static slash.navigation.base.NavigationTestCase.*;

public class ReadIT {
    private final NavigationFormatParser parser = new NavigationFormatParser(new AllNavigationFormatRegistry());
    private static final Set<String> comments = new HashSet<>();

    protected interface TestFileCallback {
        void test(File file) throws IOException;
    }

    private void readFiles(String extension, TestFileCallback callback) throws IOException {
        List<File> files = collectFiles(new File(TEST_PATH), extension);
        for (File file : files)
            callback.test(file);
        files = collectFiles(new File(SAMPLE_PATH), extension);
        for (File file : files)
            callback.test(file);
    }

    private static final List<String> NO_NAME_DEFINED = asList("alanwpr.gpx", "bcr_with_gpsbabel.gpx",
            "bcr_with_nhtoptrans.gpx", "expertgps.gpx", "Erzgebirge.gpx", "fells_loop.gpx",
            "garmin_symbols.gpx", "holux.gpx", "large10.gpx", "tm20070607.gpx");

    // files no real format reads: only the greedy GPSBabel-based Garmin POI Database format accepted them, as
    // junk positions; the native one rejects free text (#385, maintainer 2026-11-19), so they have no positions
    private static final List<String> ONLY_READ_BY_GPSBABEL_XCSV = asList("Ingolstadt-München.kmz",
            "Maps_save_Outlook_Nachrichtenformat.msg.url", "Maps_save_Outlook_Text.txt.url",
            "Maps_save_Thunderbird.txt.url", "ak-gartrip.txt");

    // a bare file: URL is no Internet Shortcut: Internet Shortcuts are followed for http and https only
    private static final List<String> NOT_FOLLOWED_ANY_MORE = asList("from-gpx.url");

    private void readFiles(String extension) throws IOException {
        readFiles(extension, new TestFileCallback() {
            @SuppressWarnings({"unchecked"})
            public void test(File file) throws IOException {
                File readableFile = createHermeticSampleFile(file);
                ParserResult result = parser.read(readableFile, parser.getNavigationFormatRegistry().getReadFormatsPreferredByExtension(getExtension(file.getName())));
                assertNotNull(result);
                assertTrue(result.isSuccessful(), "Cannot read route from " + file);
                assertNotNull(result.getFormat());
                assertNotNull(result.getTheRoute(), "Cannot get route from " + file);
                assertNotNull(result.getAllRoutes());
                assertFalse(result.getAllRoutes().isEmpty());
                for (BaseRoute route : result.getAllRoutes()) {
                    List<NavigationPosition> positions = route.getPositions();
                    for (NavigationPosition position : positions) {
                        comments.add(position.getDescription());
                    }
                }
                if (!NO_NAME_DEFINED.contains(file.getName()) && !file.getName().endsWith(".axe") &&
                        !file.getName().endsWith(".gdb") && !file.getName().endsWith(".nmea") &&
                        !file.getName().endsWith(".mps") && !file.getName().endsWith(".rte") &&
                        !file.getName().endsWith(".tef") && !file.getName().endsWith(".wpt") &&
                        !file.getName().endsWith(".cup"))
                    assertNotNull(result.getTheRoute().getName(), "Route has no name");
                if (file.getName().endsWith(".cup"))
                    assertEquals(SeeYouWaypointFormat.class, result.getFormat().getClass(), "Cannot read as .cup " + file);
                // a GoPal 3 track without positions which is not rejected because the following Nmn4Format would try to readGpxFile if forever
                // a OziExplorer Route has a first route without a single position
                if (NOT_FOLLOWED_ANY_MORE.contains(file.getName()))
                    assertNotEquals(UrlFormat.class, result.getFormat().getClass(), "URL Reference must not follow " + file);
                else if (ONLY_READ_BY_GPSBABEL_XCSV.contains(file.getName()))
                    assertNotEquals(GarminPoiDbFormat.class, result.getFormat().getClass(), "Garmin POI Database must not claim " + file);
                else if (!file.getName().equals("dieter3-GoPal3Track.trk") && !file.getName().equals("ozi-condecourt.rte"))
                    assertTrue(result.getTheRoute().getPositionCount() > 0, "Route " + file + " has no positions");
            }
        });
    }

    @AfterAll
    public static void tearDown() throws IOException {
        PrintStream printStream = new PrintStream(new FileOutputStream(createTempFile("comments", ".csv")));
        String[] strings = comments.toArray(new String[0]);
        sort(strings);
        for (String string : strings) {
            printStream.println(string);
        }
        printStream.flush();
        printStream.close();
    }

    @Test
    public void testGpsTrackMakerReadIT() throws IOException {
        readFiles(".gtm");
    }

    @Test
    public void testBcrFilesAreValid() throws IOException {
        readFiles(".bcr");
    }

    @Test
    public void testNavigionCruiserFilesAreValid() throws IOException {
        readFiles(".cruiser");
    }

    @Test
    public void testCsvFilesAreValid() throws IOException {
        // Columbus Gps
        // iBlue 747
        // Qstarz Q1000
        readFiles(".csv");
    }

    @Test
    public void testSeeYouWaypointFilesAreValid() throws IOException {
        readFiles(".cup");
    }

    @Test
    public void testGarminTxtFilesAreValid() throws IOException {
        List<List<String>> descriptions = new ArrayList<>();
        for (String path : new String[]{TEST_PATH + "from-garmin.txt", SAMPLE_PATH + "gpsbabel-garmin_txt.txt",
                SAMPLE_PATH + "gpsbabel-garmin_txt_reorder.txt"}) {
            ParserResult result = parser.read(new File(path));
            assertTrue(result.isSuccessful(), "Cannot read route from " + path);
            assertEquals(GarminTxtFormat.class, result.getFormat().getClass(), "Cannot read as Garmin text " + path);
            List<String> positions = new ArrayList<>();
            for (BaseRoute<?, ?> route : result.getAllRoutes())
                for (NavigationPosition position : route.getPositions())
                    positions.add(route.getName() + " " + position.getLatitude() + " " + position.getLongitude() + " " +
                            position.getElevation() + " " + position.getDescription() + " " + position.getTime());
            descriptions.add(positions);
        }
        // the columns of the reordered file are swapped
        assertEquals(descriptions.get(1), descriptions.get(2));
    }

    @Test
    public void testFlightRecorderDataFilesAreValid() throws IOException {
        readFiles(".igc");
    }

    @Test
    public void testFitFilesAreValid() throws IOException {
        readFiles(".fit");
    }

    @Test
    public void testGarminFlightPlanFilesAreValid() throws IOException {
        readFiles(".fpl");
    }

    @Test
    public void testGarminPoiFilesAreValid() throws IOException {
        readFiles(".gpi");
    }

    @Test
    public void testGarminPoiDbFilesAreValid() throws IOException {
        readFiles(".xcsv");
    }

    @Test
    public void testGarminMapSource6FilesAreValid() throws IOException {
        readFiles(".gdb");
    }

    @Test
    public void testGeoCachingFilesAreValid() throws IOException {
        readFiles(".loc");
    }

    @Test
    public void testGoRiderGpsFilesAreValid() throws IOException {
        readFiles(".rt");
    }

    @Test
    public void testGpxFilesAreValid() throws IOException {
        readFiles(".gpx");
    }

    @Test
    public void testHoluxM241BinaryFilesAreValid() throws IOException {
        readFiles(".bin");
    }

    @Test
    public void testTomTomRouteFilesAreValid() throws IOException {
        readFiles(".itn");
    }

    @Test
    public void testKmlFilesAreValid() throws IOException {
        readFiles(".kml");
    }

    @Test
    public void testKmzFilesAreValid() throws IOException {
        readFiles(".kmz");
    }

    @Test
    public void testKlickTelRouteFilesAreValid() throws IOException {
        readFiles(".krt");
    }

    @Test
    public void testMagellanExploristFilesAreValid() throws IOException {
        readFiles(".log");
    }

    @Test
    public void testMagellanMapSendFilesAreValid() throws Exception {
        readFiles(".mps");
    }

    @Test
    public void testMagicMapsIktFilesAreValid() throws IOException {
        readFiles(".ikt");
    }

    @Test
    public void testMicrosoftMapPointFilesAreNotClaimedByIgo8Track() throws IOException {
        // there is no MapPoint format; the files were only "read" by the old GPSBabel-backed iGO8 Track format,
        // which accepts any binary file, while the native one rejects them (spec 00083.5 detection guard)
        readFiles(".ptm", file -> {
            ParserResult result = parser.read(createHermeticSampleFile(file), parser.getNavigationFormatRegistry().getReadFormatsPreferredByExtension(getExtension(file.getName())));
            assertNotNull(result);
            assertFalse(((Object) result.getFormat()) instanceof Igo8TrackFormat, "iGO8 Track must not claim " + file);
        });
    }

    @Test
    public void testMSFSFlightPlanFilesAreValid() throws IOException {
        readFiles(".pln");
    }

    @Test
    public void testXPlaneFlightPlanFilesAreValid() throws IOException {
        readFiles(".fms");
    }

    @Test
    public void testLittleNavmapFlightPlanFilesAreValid() throws IOException {
        readFiles(".lnmpln");
    }

    @Test
    public void testNavigationPoiWarnerFilesAreValid() throws IOException {
        readFiles(".asc");
    }

    @Test
    public void testNmeaFilesAreValid() throws IOException {
        readFiles(".nmea");
        readFiles(".pgl");
    }

    @Test
    public void testNmn7FilesAreValid() throws IOException {
        readFiles(".freshroute");
    }

    @Test
    public void testNokiaLandmarkExchangeFilesAreValid() throws IOException {
        readFiles(".lmx");
    }

    @Test
    public void testOv2FilesAreValid() throws IOException {
        readFiles(".ov2");
    }

    @Test
    public void testOvlFilesAreValid() throws IOException {
        readFiles(".ovl");
    }

    @Test
    public void testOziExplorerTrackFilesAreValid() throws IOException {
        readFiles(".plt");
    }

    @Test
    public void testOpelNaviFilesAreValid() throws IOException {
        readFiles(".poi");
    }

    @Test
    public void testMagicMapsPthFilesAreValid() throws IOException {
        readFiles(".pth");
    }

    @Test
    public void testNavigonRouteFilesAreValid() throws IOException {
        readFiles(".route");
        readFiles(".targets");
    }

    @Test
    public void testRteFilesAreValid() throws IOException {
        // Magellan Route
        // Navigon Mobile Navigator
        // OziExplorerRoute
        readFiles(".rte");
    }

    @Test
    public void testNmnFavoriteFilesAreValid() throws IOException {
        // Navigon Mobile Navigator Favorites
        readFiles(".storage");
    }

    @Test
    public void testNavilinkFilesAreValid() throws IOException {
        readFiles(".sbp");
    }

    @Test
    public void testTourExchangeFilesAreValid() throws IOException {
        readFiles(".tef");
    }

    @Test
    public void testTrainingCenterDatabaseFilesAreValid() throws IOException {
        readFiles(".crs");
        readFiles(".hst");
        readFiles(".tcx");
    }

    @Test
    public void testTourFilesAreValid() throws IOException {
        readFiles(".tour");
    }

    @Test
    public void testTrkFilesAreValid() throws IOException {
        // CompeGPS Data
        // GoPal Track
        // GPS Tuner
        // IGO8 Track
        readFiles(".trk");
    }

    @Test
    public void testTkFilesAreValid() throws IOException {
        // Glopus
        // Kompass
        readFiles(".tk");
    }

    @Test
    public void testNationalGeographicTopo3FilesAreValid() throws IOException {
        readFiles(".tpo");
    }

    @Test
    public void testTrpFilesAreValid() throws IOException {
        readFiles(".trp");
    }

    @Test
    public void testTextFilesAreValid() throws IOException {
        // GroundTrack
        // KienzleGps
        // MagicMaps2Go
        // NmnUrl
        // Sygic
        readFiles(".txt");
    }

    @Test
    public void testAlanTracklogFilesAreValid() throws IOException {
        readFiles(".trl");
    }

    @Test
    public void testUrlFilesAreValid() throws IOException {
        // GoogleMapsUrl
        readFiles(".url");
    }

    @Test
    public void testWintecWbt202TesFilesAreValid() throws IOException {
        readFiles(".tes");
    }

    @Test
    public void testWintecWbt201Tk1FilesAreValid() throws IOException {
        readFiles(".tk1");
    }

    @Test
    public void testWintecWbt201Tk2FilesAreValid() throws IOException {
        readFiles(".tk2");
    }

    @Test
    public void testWprFilesAreValid() throws IOException {
        readFiles(".wpr");
    }

    @Test
    public void testOziExplorerRoute2FilesAreValid() throws IOException {
        readFiles(".rt2");
    }

    @Test
    public void testOziExplorerWaypointFilesAreValid() throws IOException {
        readFiles(".wpt");
    }

    @Test
    public void testXmlFilesAreValid() throws IOException {
        // GoPal 3,5
        readFiles(".xml");
    }

    @Test
    public void testViaMichelinFilesAreValid() throws IOException {
        readFiles(".xvm");
    }

    @Test
    public void testZipArchhivesAreValid() throws IOException {
        readFiles(".zip");
    }


    private void dontReadFiles(String path, TestFileCallback callback) throws IOException {
        List<File> files = collectFiles(singletonList(new File(path)));
        for (File file : files)
            if (!file.getPath().contains(".svn"))
                callback.test(file);
    }

    public static final String UNRECOGNIZED_PATH = ROUTE_PATH + "unrecognized";
    public static final String FALSE_DETECTS_PATH = ROUTE_PATH + "falsedetects";
    public static final String FALSE_XCSVS_PATH = ROUTE_PATH + "falsexcsvs";

    private static final Set<String> STRICT_EXTENSIONS = Set.of(".csv", ".json", ".gpx", ".kml", ".kmz", ".tcx", ".fit",
            ".jpg", ".jpeg", ".png", ".heic");

    @Test
    public void testDontReadUnrecognizedFiles() throws IOException {
        dontReadFiles(UNRECOGNIZED_PATH, new TestFileCallback() {
            public void test(File file) throws IOException {
                try {
                    ParserResult result = parser.read(file);
                    assertNotNull(result);
                    // a ZIP archive without routes is reported as unrecognized, the others still
                    // fall back to the first format that read them without an error
                    if (file.getName().toLowerCase().endsWith(".zip") && !result.isSuccessful())
                        return;
                    // strict extension routing has no fallback to a quiet format
                    if (!result.isSuccessful() && STRICT_EXTENSIONS.contains(getExtension(file)))
                        return;
                    // a format recognized the file but cannot read it, and says why
                    if (!result.isSuccessful() && result.getFailure() != null)
                        return;
                    assertNotEquals(0, result.getAllRoutes().size(), "Can read route from " + file);
                } catch (NumberFormatException e) {
                    // intentionally left empty
                }
            }
        });
    }

    @Test
    public void testReadFalseDetectsFiles() throws IOException {
        dontReadFiles(FALSE_DETECTS_PATH, new TestFileCallback() {
            public void test(File file) throws IOException {
                ParserResult result = parser.read(file);
                assertNotNull(result);
                assertTrue(result.isSuccessful(), "Cannot read route from " + file);
                // binary .BTK files used to be claimed (falsely) by the lenient GPSBabel-based CompeGPS Data
                // formats, which hid that .xcsv also accepts them; the native CompeGPS Data formats require
                // "G" and "U" lines first (#390)
                if (!file.getName().endsWith(".BTK"))
                    assertNotEquals(GarminPoiDbFormat.class, result.getFormat().getClass(), "Can only read as .xcsv " + file);
            }
        });
    }

    @Test
    public void testReadFalseXcsvsFiles() throws IOException {
        dontReadFiles(FALSE_XCSVS_PATH, new TestFileCallback() {
            public void test(File file) throws IOException {
                ParserResult result = parser.read(file);
                assertNotNull(result);
                assertTrue(result.isSuccessful(), "Cannot read route from " + file);
                assertEquals(GarminPoiDbFormat.class, result.getFormat().getClass(), "Cannot read as .xcsv " + file);
            }
        });
    }
}
