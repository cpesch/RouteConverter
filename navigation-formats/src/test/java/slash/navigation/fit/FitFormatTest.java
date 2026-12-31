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

package slash.navigation.fit;

import com.garmin.fit.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import slash.navigation.base.*;
import slash.navigation.common.NavigationPosition;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static java.nio.ByteOrder.LITTLE_ENDIAN;
import static org.junit.jupiter.api.Assertions.*;
import static slash.navigation.base.RouteCharacteristics.*;
import static slash.navigation.common.NavigationConversion.degreeToSemiCircle;

public class FitFormatTest {
    private static final int HEADER_SIZE = 14;

    @TempDir
    Path directory;

    private static FileIdMesg fileId(com.garmin.fit.File type) {
        FileIdMesg mesg = new FileIdMesg();
        mesg.setType(type);
        return mesg;
    }

    private static CourseMesg course(String name) {
        CourseMesg mesg = new CourseMesg();
        mesg.setName(name);
        return mesg;
    }

    private static RecordMesg record(double longitude) {
        RecordMesg mesg = new RecordMesg();
        mesg.setPositionLong(degreeToSemiCircle(longitude));
        mesg.setPositionLat(degreeToSemiCircle(50.0));
        return mesg;
    }

    private static CoursePointMesg coursePoint(double longitude, String name) {
        CoursePointMesg mesg = new CoursePointMesg();
        mesg.setPositionLong(degreeToSemiCircle(longitude));
        mesg.setPositionLat(degreeToSemiCircle(50.0));
        if (name != null)
            mesg.setName(name);
        return mesg;
    }

    private static byte[] encode(Mesg... mesgs) {
        BufferEncoder encoder = new BufferEncoder(Fit.ProtocolVersion.V2_0);
        encoder.write(Arrays.asList(mesgs));
        return encoder.close();
    }

    private static byte[] concat(byte[]... segments) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (byte[] segment : segments)
            result.write(segment);
        return result.toByteArray();
    }

    private static void writeCrc(byte[] segment) {
        int crc = 0;
        for (int i = 0; i < segment.length - 2; i++)
            crc = CRC.get16(crc, segment[i]);
        segment[segment.length - 2] = (byte) crc;
        segment[segment.length - 1] = (byte) (crc >> 8);
    }

    private static byte[] withShortHeader(byte[] segment) {
        byte[] result = new byte[segment.length - 2];
        System.arraycopy(segment, 0, result, 0, 12);
        System.arraycopy(segment, HEADER_SIZE, result, 12, segment.length - HEADER_SIZE);
        result[0] = 12;
        writeCrc(result);
        return result;
    }

    private ParserResult read(byte[] bytes) throws IOException {
        java.io.File file = Files.write(directory.resolve("test.fit"), bytes).toFile();
        return new NavigationFormatParser(new NavigationFormatRegistry()).read(file, List.of(new FitFormat()));
    }

    private static List<String> descriptions(BaseRoute<?, ?> route) {
        return route.getPositions().stream().map(NavigationPosition::getDescription).toList();
    }

    private static List<Long> longitudes(BaseRoute<?, ?> route) {
        return route.getPositions().stream().map(position -> Math.round(position.getLongitude())).toList();
    }

    private void assertLongitudes(byte[] bytes, Long... expected) throws IOException {
        ParserResult result = read(bytes);
        assertTrue(result.isSuccessful());
        assertEquals(1, result.getAllRoutes().size());
        assertEquals(Track, result.getTheRoute().getCharacteristics());
        assertEquals(List.of(expected), longitudes(result.getTheRoute()));
    }

    @Test
    public void gpsMetadataWithoutPositionIsSkipped() throws IOException {
        GpsMetadataMesg sensorData = new GpsMetadataMesg();
        sensorData.setEnhancedAltitude(100.0f);

        assertLongitudes(encode(record(8), sensorData, record(9), sensorData), 8L, 9L);
    }

    @Test
    public void recordWithoutPositionIsKept() throws IOException {
        RecordMesg noPosition = new RecordMesg();
        noPosition.setHeartRate((short) 100);

        ParserResult result = read(encode(record(8), noPosition, record(9)));

        assertEquals(3, result.getTheRoute().getPositionCount());
    }

    @Test
    public void courseWithLineAndCoursePointsIsReadAsTwoPositionLists() throws IOException {
        ParserResult result = read(encode(fileId(com.garmin.fit.File.COURSE), course("Eifel"),
                record(8), coursePoint(8, "Turn left"), record(9), record(10), coursePoint(10, "Turn left")));

        assertEquals(FitFormat.class, result.getFormat().getClass());
        List<BaseRoute<?, ?>> routes = result.getAllRoutes();
        assertEquals(2, routes.size());
        assertEquals(Track, routes.get(0).getCharacteristics());
        assertEquals("Eifel", routes.get(0).getName());
        assertEquals(List.of(8L, 9L, 10L), longitudes(routes.get(0)));
        assertEquals(Waypoints, routes.get(1).getCharacteristics());
        assertEquals("Eifel", routes.get(1).getName());
        assertEquals(List.of("Turn left", "Turn left"), descriptions(routes.get(1)));
        assertEquals(List.of(8L, 10L), longitudes(routes.get(1)));
    }

    @Test
    public void unnamedCoursePointGetsTheDefaultDescription() throws IOException {
        ParserResult result = read(encode(record(8), record(9), coursePoint(8, "Start"), coursePoint(9, null)));

        assertEquals(List.of("Start", "Position 2"), descriptions(result.getAllRoutes().get(1)));
    }

    @Test
    public void courseWithCoursePointsOnlyStaysOneRoute() throws IOException {
        ParserResult result = read(encode(fileId(com.garmin.fit.File.COURSE),
                coursePoint(8, "Start"), coursePoint(9, null)));

        assertEquals(1, result.getAllRoutes().size());
        assertEquals(RouteCharacteristics.Route, result.getTheRoute().getCharacteristics());
        assertEquals(List.of("Start", "Position 2"), descriptions(result.getTheRoute()));
    }

    @Test
    public void lineOfCourseFileStaysATrack() throws IOException {
        assertLongitudes(encode(fileId(com.garmin.fit.File.COURSE), record(8), record(9)), 8L, 9L);
    }

    @Test
    public void fileTypeDoesNotChangeTheCharacteristics() throws IOException {
        GpsMetadataMesg waypoint = new GpsMetadataMesg();
        waypoint.setPositionLat(degreeToSemiCircle(50.0));
        waypoint.setPositionLong(degreeToSemiCircle(8.0));

        // RouteConverter writes waypoint lists with a file_id without a type
        for (FileIdMesg fileId : List.of(new FileIdMesg(), fileId(com.garmin.fit.File.ACTIVITY), fileId(com.garmin.fit.File.COURSE)))
            assertEquals(Waypoints, read(encode(fileId, waypoint)).getTheRoute().getCharacteristics());
    }

    @Test
    public void chainedFilesAreReadCompletely() throws IOException {
        assertLongitudes(concat(encode(record(8)), encode(record(9)), encode(record(10))), 8L, 9L, 10L);
    }

    @Test
    public void chainedFilesWithShortHeadersAreReadCompletely() throws IOException {
        assertLongitudes(concat(withShortHeader(encode(record(8))), encode(record(9)), withShortHeader(encode(record(10)))),
                8L, 9L, 10L);
    }

    @Test
    public void corruptTrailingSegmentKeepsTheSegmentsBefore() throws IOException {
        byte[] corrupt = encode(record(10));
        corrupt[corrupt.length - 1] ^= 0x55;

        assertLongitudes(concat(encode(record(8)), encode(record(9)), corrupt), 8L, 9L);
    }

    @Test
    public void truncatedTrailingSegmentKeepsTheSegmentsBefore() throws IOException {
        byte[] last = encode(record(10));

        for (int length : new int[]{1, 12, HEADER_SIZE, last.length - 1})
            assertLongitudes(concat(encode(record(8)), Arrays.copyOf(last, length)), 8L);
    }

    @Test
    public void bytesAfterTheDataAreIgnored() throws IOException {
        assertLongitudes(concat(encode(record(8)), new byte[100]), 8L);
    }

    @Test
    public void truncatedSingleFileIsNotRead() throws IOException {
        byte[] bytes = encode(record(8), record(9));

        assertFalse(read(Arrays.copyOf(bytes, bytes.length - 1)).isSuccessful());
    }
}
