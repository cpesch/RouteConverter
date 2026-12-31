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

import com.garmin.fit.BufferEncoder;
import com.garmin.fit.Fit;
import com.garmin.fit.Mesg;
import com.garmin.fit.RecordMesg;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.csv.CsvPosition;
import slash.navigation.excel.ExcelPosition;
import slash.navigation.fit.FitFormat;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;
import slash.navigation.tcx.Tcx1Format;
import slash.navigation.tcx.Tcx2Format;
import slash.navigation.tcx.TcxRoute;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static slash.navigation.base.ExtendedSensorNavigationPosition.transferExtendedSensorData;
import static slash.navigation.base.NavigationFormatConverter.asFormat;
import static slash.navigation.common.NavigationConversion.degreeToSemiCircle;

/**
 * Tests that the cadence of a position survives reading, converting and writing.
 */
public class CadenceTest {
    private static final Short CADENCE = 87;

    @TempDir
    Path directory;

    private static byte[] fit(Short... cadences) {
        BufferEncoder encoder = new BufferEncoder(Fit.ProtocolVersion.V2_0);
        int i = 0;
        for (Short cadence : cadences) {
            RecordMesg mesg = new RecordMesg();
            mesg.setPositionLong(degreeToSemiCircle(8.0 + i++));
            mesg.setPositionLat(degreeToSemiCircle(50.0));
            if (cadence != null)
                mesg.setCadence(cadence);
            encoder.write((Mesg) mesg);
        }
        return encoder.close();
    }

    private static String gpx(String extensions) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                "<gpx xmlns=\"http://www.topografix.com/GPX/1/1\" version=\"1.1\" creator=\"test\">" +
                "<trk><trkseg><trkpt lat=\"50.0\" lon=\"8.0\">" + extensions + "</trkpt></trkseg></trk></gpx>";
    }

    private static String trackPointExtension(int version, String content) {
        return "<extensions><t:TrackPointExtension xmlns:t=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v" +
                version + "\">" + content + "</t:TrackPointExtension></extensions>";
    }

    private List<BaseRoute<?, ?>> readAll(byte[] bytes, NavigationFormat<?> format) throws IOException {
        java.io.File file = Files.write(directory.resolve("test"), bytes).toFile();
        ParserResult result = new NavigationFormatParser(new NavigationFormatRegistry()).read(file, List.of(format));
        assertTrue(result.isSuccessful());
        return result.getAllRoutes();
    }

    private BaseRoute<?, ?> read(byte[] bytes, NavigationFormat<?> format) throws IOException {
        return readAll(bytes, format).get(0);
    }

    @SuppressWarnings("unchecked")
    private static <R extends BaseRoute<?, ?>> byte[] write(BaseRoute<?, ?> route, NavigationFormat<R> format) throws IOException {
        R target = asFormat(route, format);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(target, out, 0, target.getPositionCount());
        return out.toByteArray();
    }

    private static Short cadenceOf(BaseRoute<?, ?> route, int index) {
        return ((ExtendedSensorNavigationPosition) route.getPosition(index)).getCadence();
    }

    @Test
    public void fitRecordCadenceIsReadAndWrittenAgain() throws IOException {
        BaseRoute<?, ?> route = read(fit(CADENCE, null), new FitFormat());
        assertEquals(CADENCE, cadenceOf(route, 0));
        assertNull(cadenceOf(route, 1));

        BaseRoute<?, ?> written = read(write(route, new FitFormat()), new FitFormat());
        assertEquals(CADENCE, cadenceOf(written, 0));
        assertNull(cadenceOf(written, 1));
    }

    @Test
    public void fitCadenceIsKeptWhenConvertingToGpx() throws IOException {
        byte[] bytes = write(read(fit(CADENCE, (short) 0, null), new FitFormat()), new Gpx11Format());

        BaseRoute<?, ?> gpx = read(bytes, new Gpx11Format());
        assertEquals(CADENCE, cadenceOf(gpx, 0));
        assertEquals(Short.valueOf((short) 0), cadenceOf(gpx, 1));
        assertNull(cadenceOf(gpx, 2));
        // the list is written as waypoints, route and track, with an opening and a closing tag per value
        assertEquals(3 * 2 * 2, new String(bytes, UTF_8).split("cad>", -1).length - 1);
    }

    @Test
    public void gpxCadenceOfBothTrackPointExtensionVersionsIsKept() throws IOException {
        for (int version : new int[]{1, 2}) {
            BaseRoute<?, ?> route = read(gpx(trackPointExtension(version, "<t:cad>87</t:cad>")).getBytes(UTF_8), new Gpx11Format());
            assertEquals(CADENCE, cadenceOf(route, 0));
            assertEquals(CADENCE, cadenceOf(read(write(route, new Gpx11Format()), new Gpx11Format()), 0));

            ((ExtendedSensorNavigationPosition) route.getPosition(0)).setCadence((short) 90);
            byte[] changed = write(route, new Gpx11Format());
            assertTrue(new String(changed, UTF_8).contains("TrackPointExtension/v" + version));
            assertEquals(Short.valueOf((short) 90), cadenceOf(read(changed, new Gpx11Format()), 0));
        }
    }

    @Test
    public void gpxWithoutCadenceIsNotChangedBySettingNoCadence() throws IOException {
        for (String extensions : new String[]{"", trackPointExtension(1, "<t:hr>120</t:hr>"),
                trackPointExtension(2, "<t:hr>120</t:hr>"), "<extensions><hr>120</hr></extensions>"}) {
            BaseRoute<?, ?> route = read(gpx(extensions).getBytes(UTF_8), new Gpx11Format());
            String before = writeWithoutMetadataTime(route);

            ((ExtendedSensorNavigationPosition) route.getPosition(0)).setCadence(null);

            assertEquals(before, writeWithoutMetadataTime(route));
            assertFalse(before.contains("cad>"));
        }
    }

    private static String writeWithoutMetadataTime(BaseRoute<?, ?> route) throws IOException {
        return new String(write(route, new Gpx11Format()), UTF_8).replaceAll("<time>[^<]*</time>", "");
    }

    @Test
    public void cadenceIsTransferredBetweenPositions() {
        Wgs84Position source = new Wgs84Position(8.0, 50.0, null, null, null, null);
        source.setCadence(CADENCE);

        for (ExtendedSensorNavigationPosition target : positions()) {
            transferExtendedSensorData(source, target);
            assertEquals(CADENCE, target.getCadence());
        }
        assertEquals(CADENCE, ((GpxPosition) source.asGpxPosition()).getCadence());
    }

    @Test
    public void noCadenceDoesNotAddACsvOrExcelColumn() {
        CsvPosition csv = new CsvPosition(8.0, 50.0, null, null, null, null);
        csv.setCadence(null);
        assertNull(csv.getCadence());
        assertFalse(csv.toString().contains("Cadence"));

        ExcelPosition excel = new ExcelPosition(8.0, 50.0, null, null, null, null);
        excel.setCadence(null);
        assertNull(excel.getCadence());

        excel.setCadence(CADENCE);
        excel.setCadence(null);
        assertNull(excel.getCadence());
        csv.setCadence(CADENCE);
        csv.setCadence(null);
        assertNull(csv.getCadence());
    }

    private static List<ExtendedSensorNavigationPosition> positions() {
        return List.of(new Wgs84Position(8.0, 50.0, null, null, null, null),
                new CsvPosition(8.0, 50.0, null, null, null, null),
                new ExcelPosition(8.0, 50.0, null, null, null, null),
                new GpxPosition(8.0, 50.0, null, null, null, null));
    }

    @Test
    public void tcxCadenceIsReadAndWritten() throws IOException {
        BaseRoute<?, ?> route = read(fit(CADENCE, CADENCE), new FitFormat());

        for (NavigationFormat<TcxRoute> format : List.of(new Tcx1Format(), new Tcx2Format())) {
            byte[] bytes = write(route, format);
            assertTrue(new String(bytes, UTF_8).contains("<Cadence>87</Cadence>"));

            assertTrue(readAll(bytes, format).stream().anyMatch(written -> CADENCE.equals(cadenceOf(written, 0))));
        }
    }
}
