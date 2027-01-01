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

package slash.navigation.seeyou;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.base.NavigationFormat;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.NavigationFormatRegistry;
import slash.navigation.base.ParserContextImpl;
import slash.navigation.base.ParserResult;
import slash.navigation.base.UnreadableFileException;
import slash.navigation.csv.CsvCommaFormat;
import slash.navigation.csv.CsvSemicolonFormat;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static java.nio.charset.StandardCharsets.UTF_16;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static slash.navigation.base.RouteCharacteristics.Waypoints;

public class SeeYouWaypointFormatTest {
    private static final String HEADER = "name,code,country,lat,lon,elev,style,rwdir,rwlen,freq,desc\r\n";
    private static final String ROW = "\"Alpha Field\",\"ALPHA\",DE,5330.000N,01015.600E,12.0m,5,090,800m,123.500,\"Grass strip\"\r\n";

    private final SeeYouWaypointFormat format = new SeeYouWaypointFormat();

    @TempDir
    private Path directory;

    private List<GpxRoute> read(String content) throws IOException {
        return read(content.getBytes(UTF_8));
    }

    private List<GpxRoute> read(byte[] content) throws IOException {
        ParserContextImpl<GpxRoute> context = new ParserContextImpl<>();
        format.read(new ByteArrayInputStream(content), context);
        return context.getRoutes();
    }

    private GpxRoute readSingle(String content) throws IOException {
        List<GpxRoute> routes = read(content);
        assertEquals(1, routes.size());
        return routes.get(0);
    }

    private static void assertPosition(GpxPosition position, double longitude, double latitude, Double elevation, String description) {
        assertEquals(longitude, position.getLongitude(), 0.0000001);
        assertEquals(latitude, position.getLatitude(), 0.0000001);
        if (elevation == null)
            assertNull(position.getElevation());
        else
            assertEquals(elevation, position.getElevation(), 0.0000001);
        assertEquals(description, position.getDescription());
    }

    private static GpxPosition position(Double longitude, Double latitude, Double elevation, String description) {
        return new GpxPosition(longitude, latitude, elevation, null, null, description);
    }

    private String write(GpxPosition... positions) throws IOException {
        GpxRoute route = new GpxRoute(new Gpx10Format(), Waypoints, "route", null, asList(positions));
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        format.write(route, target, 0, positions.length);
        return target.toString(UTF_8);
    }

    // the lines between header and task marker
    private static List<String> rows(String written) {
        String[] lines = written.split("\r\n");
        return new ArrayList<>(asList(lines).subList(1, lines.length - 1));
    }

    @Test
    public void isAWaypointFormat() {
        assertEquals(".cup", format.getExtension());
        assertEquals("SeeYou Waypoints (*.cup)", format.getName());
        assertTrue(format.isSupportsReading());
        assertTrue(format.isSupportsWriting());
        assertTrue(!format.isSupportsMultipleRoutes());
    }

    @Test
    public void readsHeaderOfTheCurrentSpecification() throws IOException {
        GpxRoute route = readSingle("name,code,country,lat,lon,elev,style,rwdir,rwlen,rwwidth,freq,desc,userdata,pics\n" +
                "\"Alpha Field\",\"ALPHA\",DE,5330.000N,01015.600E,12.0m,5,090,800m,30m,123.500,\"Grass strip, 2 runways\",x,\"a.jpg;b.jpg\"\n");
        assertEquals(Waypoints, route.getCharacteristics());
        assertNull(route.getName());
        assertEquals(1, route.getPositionCount());
        assertPosition(route.getPosition(0), 10.26, 53.5, 12.0, "Alpha Field; Grass strip, 2 runways");
    }

    @Test
    public void readsHeaderOfTheOlderSpecification() throws IOException {
        GpxRoute route = readSingle("name,code,country,lat,lon,elev,style,rwydir,rwylen,freq,desc\n" + ROW);
        assertPosition(route.getPosition(0), 10.26, 53.5, 12.0, "Alpha Field; Grass strip");
    }

    @Test
    public void readsLongHeaderNamesInAnyCase() throws IOException {
        GpxRoute route = readSingle("TITLE,Code,Country,Latitude,Longitude,Elevation,Style,Direction,Length,Frequency,Description\n" + ROW);
        assertPosition(route.getPosition(0), 10.26, 53.5, 12.0, "Alpha Field; Grass strip");
    }

    @Test
    public void findsReorderedColumnsByName() throws IOException {
        GpxRoute route = readSingle("desc,lat,lon,elev,style,code,name\n" +
                "Ridge,5330.000N,01015.600E,100m,1,ALPHA,Alpha\n");
        assertPosition(route.getPosition(0), 10.26, 53.5, 100.0, "Alpha; Ridge");
    }

    @Test
    public void allowsMissingColumnsAfterStyle() throws IOException {
        GpxRoute route = readSingle("name,code,country,lat,lon,elev,style\n" +
                "Alpha,A,DE,5330.000N,01015.600E,1m,1\n" +
                "Beta,B,DE,5330.000N,01015.600E,1m\n");
        assertEquals("Alpha", route.getPosition(0).getDescription());
        assertEquals("Beta", route.getPosition(1).getDescription());
    }

    @Test
    public void readsAllHemispheres() throws IOException {
        GpxRoute route = readSingle(HEADER +
                "A,A,,3345.000N,15112.300E,0m,1\n" +
                "B,B,,3345.000S,15112.300W,0m,1\n" +
                "C,C,,9000.000S,18000.000W,0m,1\n" +
                "D,D,,0000.500N,00000.500W,0m,1\n");
        assertPosition(route.getPosition(0), 151.205, 33.75, 0.0, "A");
        assertPosition(route.getPosition(1), -151.205, -33.75, 0.0, "B");
        assertPosition(route.getPosition(2), -180.0, -90.0, 0.0, "C");
        assertPosition(route.getPosition(3), -0.5 / 60, 0.5 / 60, 0.0, "D");
    }

    @Test
    public void readsElevationUnits() throws IOException {
        String position = ",,,5330.000N,01015.600E,";
        GpxRoute route = readSingle(HEADER +
                "m" + position + "100.5m,1\n" +
                "ft" + position + "1000ft,1\n" +
                "FT" + position + "1000 FT,1\n" +
                "none" + position + "77,1\n" +
                "negative" + position + "-3.5m,1\n" +
                "empty" + position + ",1\n" +
                "text" + position + "high,1\n" +
                "comma" + position + "\"1,5m\",1\n");
        assertEquals(100.5, route.getPosition(0).getElevation(), 0.0000001);
        assertEquals(304.8, route.getPosition(1).getElevation(), 0.0000001);
        assertEquals(304.8, route.getPosition(2).getElevation(), 0.0000001);
        assertEquals(77.0, route.getPosition(3).getElevation(), 0.0000001);
        assertEquals(-3.5, route.getPosition(4).getElevation(), 0.0000001);
        for (int i = 5; i < 8; i++)
            assertNull(route.getPosition(i).getElevation());
    }

    @Test
    public void usesTheCodeWithoutAName() throws IOException {
        GpxRoute route = readSingle(HEADER + ",ALPHA,,5330.000N,01015.600E,0m,1,,,,Ridge\n" +
                ",,,5330.000N,01015.600E,0m,1,,,,\n");
        assertEquals("ALPHA; Ridge", route.getPosition(0).getDescription());
        assertNull(route.getPosition(1).getDescription());
    }

    @Test
    public void toleratesBlanksAroundFieldsAndQuotesInside() throws IOException {
        GpxRoute route = readSingle(" name , code,country,lat,lon,elev,style,rwdir,rwlen,freq,desc \n" +
                "\"Alpha\" , \"A\" ,DE, 5330.000N , 01015.600E ,12m,1,,,\"123.650\" ,\"Beware of the 20\" ditch, north\" \n" +
                "\"Say \"\"hello\"\"\",B,,5330.000N,01015.600E,0m,1,,,,\"\"\n" +
                "Bravo \"2\",C,,5330.000N,01015.600E,0m,1,,,,\"open\n");
        assertEquals("Alpha; Beware of the 20\" ditch, north", route.getPosition(0).getDescription());
        assertEquals("Say \"hello\"", route.getPosition(1).getDescription());
        assertEquals("Bravo \"2\"; \"open", route.getPosition(2).getDescription());
    }

    @Test
    public void readsByteOrderMarkUtf8AndWindows1252() throws IOException {
        String content = HEADER + "Höhenzug Süd,H,,5330.000N,01015.600E,0m,1\n";
        assertEquals("Höhenzug Süd", read(("\uFEFF" + content).getBytes(UTF_8)).get(0).getPosition(0).getDescription());
        assertEquals("Höhenzug Süd", read(content.getBytes(UTF_8)).get(0).getPosition(0).getDescription());
        assertEquals("Höhenzug Süd", read(content.getBytes(Charset.forName("windows-1252"))).get(0).getPosition(0).getDescription());
    }

    @Test
    public void readsAllLineEndsAndSkipsEmptyLines() throws IOException {
        GpxRoute route = readSingle("\r\n\r" + HEADER.trim() + "\r\rA,A,,5330.000N,01015.600E,0m,1\rB,B,,5330.000N,01015.600E,0m,1");
        assertEquals(2, route.getPositionCount());
    }

    @Test
    public void ignoresTheTaskSection() throws IOException {
        GpxRoute route = readSingle(HEADER + ROW +
                "-----Related Tasks-----\r\n" +
                "\"Triangle\",\"Alpha Field\",\"Alpha Field\"\r\n" +
                "Options,NoStart=12:00:00\r\n" +
                "Point=1,\"Extra\",X,,5330.000N,01015.600E,0.0m,1,,,,\r\n");
        assertEquals(1, route.getPositionCount());
    }

    @Test
    public void skipsBrokenRows() throws IOException {
        GpxRoute route = readSingle(HEADER +
                "no coordinates,A,,,,0m,1\n" +
                "minutes,B,,5360.000N,01015.600E,0m,1\n" +
                "latitude,C,,9000.001N,01015.600E,0m,1\n" +
                "longitude,D,,5330.000N,18000.001E,0m,1\n" +
                "wrong letter,E,,5330.000E,01015.600E,0m,1\n" +
                "short,F\n" +
                "garbage\n" +
                ROW);
        assertEquals(1, route.getPositionCount());
        assertEquals("Alpha Field; Grass strip", route.getPosition(0).getDescription());
    }

    @Test
    public void reportsAFileWithOnlyInvalidCoordinates() {
        assertThrows(UnreadableFileException.class, () -> read(HEADER + "A,A,,5360.000N,01015.600E,0m,1\n"));
        assertThrows(UnreadableFileException.class, () -> read(HEADER + "A,A,,53.5N,10.26E,0m,1\n"));
    }

    @Test
    public void declinesOtherCommaSeparatedFiles() throws IOException {
        assertTrue(read("latitude,longitude,name\n53.5,10.26,Alpha\n").isEmpty());
        assertTrue(read("name,lat,lon,ele\nAlpha,53.5,10.26,5\n").isEmpty());
        // the column names of a CUP file, but decimal degrees
        assertTrue(read(HEADER + "Alpha,A,,53.5,10.26,0,1\nBeta,B,,-33.25,-8.5,0,1\n").isEmpty());
        assertTrue(read("name,code,lat,lon,elev,style\nAlpha,A,53.5,10.26,0,1\n").isEmpty());
        // semicolons
        assertTrue(read(HEADER.replace(',', ';') + ROW.replace(',', ';')).isEmpty());
        // the header has to be on the first line
        assertTrue(read("My waypoints\n" + HEADER + ROW).isEmpty());
        for (String column : new String[]{"name", "code", "lat", "lon", "elev", "style"})
            assertTrue(read(HEADER.replace(column + ",", "other,") + ROW).isEmpty(), column);
    }

    @Test
    public void declinesGarbage() throws IOException {
        assertTrue(read("").isEmpty());
        assertTrue(read("\n\n\n").isEmpty());
        assertTrue(read(HEADER).isEmpty());
        assertTrue(read(HEADER + "-----Related Tasks-----\n" + ROW).isEmpty());
        assertTrue(read(HEADER + "\"\"\"\"\",,,,\n\0\0\0\n").isEmpty());
        assertTrue(read(("\uFEFF" + HEADER + ROW).getBytes(UTF_16)).isEmpty());
        assertTrue(read("\"a,".repeat(200000)).isEmpty());
        assertTrue(read(HEADER + "\"a,".repeat(200000)).isEmpty());
        assertTrue(read("x".repeat(200000) + "\n" + HEADER + ROW).isEmpty());

        Random random = new Random(1);
        for (int i = 0; i < 500; i++) {
            byte[] bytes = new byte[random.nextInt(2000)];
            random.nextBytes(bytes);
            assertTrue(read(bytes).isEmpty());
        }
        String alphabet = "0123456789.,\"'NSEWmft-+ \t\r\n;\u00e4";
        for (int i = 0; i < 2000; i++) {
            StringBuilder content = new StringBuilder(HEADER);
            for (int j = random.nextInt(300); j > 0; j--)
                content.append(alphabet.charAt(random.nextInt(alphabet.length())));
            try {
                read(content.toString());
            } catch (UnreadableFileException e) {
                // recognized by the header, but without a usable coordinate
            } catch (Exception e) {
                fail("Throws " + e + " for " + content);
            }
        }
    }

    @Test
    public void readsMoreThanTheHeaderSearchLimit() throws IOException {
        StringBuilder content = new StringBuilder(HEADER);
        for (int i = 0; i < 3000; i++)
            content.append(ROW);
        assertEquals(3000, readSingle(content.toString()).getPositionCount());
    }

    @Test
    public void writesHeaderRowsAndEmptyTaskSection() throws IOException {
        String written = write(position(10.26, 53.5, 12.0, "Alpha Field; Grass strip, north"),
                position(-8.5, -33.25, null, "Beta"));
        assertEquals("name,code,country,lat,lon,elev,style,rwdir,rwlen,freq,desc\r\n" +
                "\"Alpha Field\",\"Alpha Fi\",,5330.000N,01015.600E,12.0m,1,,,,\"Grass strip, north\"\r\n" +
                "\"Beta\",\"Beta\",,3315.000S,00830.000W,,1,,,,\"\"\r\n" +
                "-----Related Tasks-----\r\n", written);
    }

    @Test
    public void writesUtf8WithoutByteOrderMark() throws IOException {
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        format.write(new GpxRoute(new Gpx10Format(), Waypoints, null, null,
                asList(position(10.0, 50.0, 0.0, "Süd"))), target, 0, 1);
        byte[] bytes = target.toByteArray();
        assertEquals('n', bytes[0]);
        assertTrue(target.toString(UTF_8).contains("\"Süd\""));
    }

    @Test
    public void readsWhatItWrites() throws IOException {
        GpxRoute route = readSingle(write(position(10.26, 53.5, 12.5, "Alpha Field; Grass strip, north"),
                position(-151.205, -33.75, -3.0, "Höhenzug"),
                position(0.0, 0.0, null, "Null Island")));
        assertEquals(3, route.getPositionCount());
        assertPosition(route.getPosition(0), 10.26, 53.5, 12.5, "Alpha Field; Grass strip, north");
        assertPosition(route.getPosition(1), -151.205, -33.75, -3.0, "Höhenzug");
        assertPosition(route.getPosition(2), 0.0, 0.0, null, "Null Island");
    }

    @Test
    public void carriesRoundedMinutesIntoTheDegrees() {
        assertEquals("5400.000N", SeeYouWaypointFormat.formatCoordinate(53.9999999, 2, 'N', 'S'));
        assertEquals("5359.999N", SeeYouWaypointFormat.formatCoordinate(53 + 59.9994 / 60, 2, 'N', 'S'));
        assertEquals("9000.000S", SeeYouWaypointFormat.formatCoordinate(-89.9999999, 2, 'N', 'S'));
        assertEquals("18000.000W", SeeYouWaypointFormat.formatCoordinate(-179.9999999, 3, 'E', 'W'));
        assertEquals("00100.000E", SeeYouWaypointFormat.formatCoordinate(0.99999999, 3, 'E', 'W'));
        assertEquals("00000.000E", SeeYouWaypointFormat.formatCoordinate(-0.000000001, 3, 'E', 'W'));
    }

    @Test
    public void removesQuotesAndLineBreaks() throws IOException {
        String written = write(position(10.0, 50.0, null, "The \"big\"\r\nfield; 20\" ditch\nand\tmore"));
        assertEquals("\"The big field\",\"The big\",,5000.000N,01000.000E,,1,,,,\"20 ditch and more\"", rows(written).get(0));
    }

    @Test
    public void makesNamesAndCodesUnique() throws IOException {
        GpxPosition[] positions = new GpxPosition[13];
        for (int i = 0; i < 11; i++)
            positions[i] = position(10.0, 50.0, null, "Alpha Field West");
        positions[11] = position(10.0, 50.0, null, "alpha field west");
        positions[12] = position(10.0, 50.0, null, "Alpha Field West.1");
        String written = write(positions);
        Set<String> names = new HashSet<>();
        Set<String> codes = new HashSet<>();
        for (String row : rows(written)) {
            String[] fields = row.split(",");
            String name = fields[0].replace("\"", "");
            String code = fields[1].replace("\"", "");
            assertTrue(names.add(name.toLowerCase()), name);
            assertTrue(codes.add(code.toLowerCase()), code);
            assertTrue(code.length() <= 8, code);
        }
        assertEquals(13, names.size());
        List<String> rows = rows(written);
        assertTrue(rows.get(0).startsWith("\"Alpha Field West\",\"Alpha Fi\","), rows.get(0));
        assertTrue(rows.get(1).startsWith("\"Alpha Field West.1\",\"Alpha.1\","), rows.get(1));
        assertTrue(rows.get(10).startsWith("\"Alpha Field West.10\",\"Alpha.10\","), rows.get(10));
    }

    @Test
    public void makesCodesUniqueForManyNamesWithTheSameBeginning() throws IOException {
        GpxPosition[] positions = new GpxPosition[20000];
        for (int i = 0; i < positions.length; i++)
            positions[i] = position(10.0, 50.0, null, "Position " + i);
        Set<String> codes = new HashSet<>();
        for (String row : rows(write(positions))) {
            String code = row.split(",")[1].replace("\"", "");
            assertTrue(codes.add(code.toLowerCase()) && code.length() <= 8, code);
        }
        assertEquals(positions.length, codes.size());
    }

    @Test
    public void numbersEmptyNames() throws IOException {
        String written = write(position(10.0, 50.0, null, "WPT0002"), position(10.0, 50.0, null, null),
                position(10.0, 50.0, null, "; only a description"), position(10.0, 50.0, null, "\"\""));
        List<String> rows = rows(written);
        assertTrue(rows.get(1).startsWith("\"WPT0002.1\",\"WPT0002.\","), rows.get(1));
        assertTrue(rows.get(2).startsWith("\"WPT0003\",\"WPT0003\","), rows.get(2));
        assertTrue(rows.get(2).endsWith("\"only a description\""), rows.get(2));
        assertTrue(rows.get(3).startsWith("\"WPT0004\","), rows.get(3));
    }

    @Test
    public void keepsLongNamesAndDoesNotSplitCharacters() throws IOException {
        String name = "A very long name of a waypoint that goes on and on and on for ever";
        String written = write(position(10.0, 50.0, null, name), position(10.0, 50.0, null, "1234567😀"));
        assertTrue(rows(written).get(0).startsWith("\"" + name + "\",\"A very l\","));
        assertTrue(rows(written).get(1).startsWith("\"1234567😀\",\"1234567\","), rows(written).get(1));
    }

    @Test
    public void skipsPositionsWithoutCoordinates() throws IOException {
        String written = write(position(null, 50.0, null, "no longitude"), position(10.0, null, null, "no latitude"),
                position(Double.NaN, 50.0, null, "not a number"), position(10.0, 91.0, null, "out of range"),
                position(10.0, 50.0, null, "Alpha"));
        assertEquals(1, rows(written).size());
    }

    @Test
    public void writesOnlyTheRequestedPositions() throws IOException {
        GpxRoute route = new GpxRoute(new Gpx10Format(), Waypoints, null, null,
                asList(position(10.0, 50.0, null, "A"), position(10.0, 50.0, null, "B"), position(10.0, 50.0, null, "C")));
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        format.write(route, target, 1, 2);
        assertEquals(1, rows(target.toString(UTF_8)).size());
        assertTrue(rows(target.toString(UTF_8)).get(0).startsWith("\"B\""));
    }

    // registry and detection

    private Class<?> detect(String fileName, String content) throws IOException {
        File file = directory.resolve(fileName).toFile();
        Files.writeString(file.toPath(), content, UTF_8);
        NavigationFormatParser parser = new NavigationFormatParser(new NavigationFormatRegistry());
        ParserResult result = parser.read(file);
        assertTrue(result.isSuccessful(), content);
        return result.getFormat().getClass();
    }

    @Test
    public void isRegisteredBeforeTheCsvFormats() {
        List<String> names = new ArrayList<>();
        for (NavigationFormat<?> format : new NavigationFormatRegistry().getReadFormats())
            names.add(format.getClass().getSimpleName());
        int index = names.indexOf("SeeYouWaypointFormat");
        assertEquals("WintecWbt202TesFormat", names.get(index - 1));
        assertEquals("CsvCommaFormat", names.get(index + 1));
        assertTrue(new NavigationFormatRegistry().getWriteFormats().stream()
                .anyMatch(writer -> writer.getClass().equals(SeeYouWaypointFormat.class)));
    }

    @Test
    public void getsItsFilesBeforeTheCsvFormats() throws IOException {
        String content = HEADER + ROW + "\"Beta\",\"B\",DE,5331.000N,01016.000E,3m,1,,,,\r\n";
        assertEquals(SeeYouWaypointFormat.class, detect("test.cup", content));
        assertEquals(SeeYouWaypointFormat.class, detect("test.CUP", content));
        assertEquals(SeeYouWaypointFormat.class, detect("test.unknown", content));
        assertEquals(SeeYouWaypointFormat.class, detect("test.title.cup",
                "Title,Code,Country,Latitude,Longitude,Elevation,Style,Direction,Length,Frequency,Description\n" + ROW));
    }

    @Test
    public void leavesOtherFilesToTheCsvFormats() throws IOException {
        String comma = HEADER + "Alpha,A,DE,53.5,10.26,12,1,,,,x\nBeta,B,DE,53.6,10.27,13,1,,,,y\n";
        String semicolon = comma.replace(',', ';');
        assertEquals(CsvCommaFormat.class, detect("comma.csv", comma));
        assertEquals(CsvCommaFormat.class, detect("comma.cup", comma));
        assertEquals(CsvSemicolonFormat.class, detect("semicolon.csv", semicolon));
        assertEquals(CsvSemicolonFormat.class, detect("semicolon.cup", semicolon));
        assertEquals(CsvCommaFormat.class, detect("latlon.csv", "latitude,longitude,name\n53.5,10.26,Alpha\n"));
        // a CUP file renamed to .csv is only probed by the .csv formats, as before
        assertNotEquals(SeeYouWaypointFormat.class, detect("renamed.csv", HEADER + ROW));
    }
}
