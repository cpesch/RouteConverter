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

package slash.navigation.converter.gui.panels;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import slash.common.io.Transfer;
import slash.common.helpers.DateTimeParserException;
import slash.common.type.CompactCalendar;
import slash.navigation.converter.gui.BaseRouteConverter;
import slash.navigation.common.NavigationPosition;
import slash.navigation.converter.gui.models.PositionsModelCallback;
import slash.navigation.converter.gui.models.TimeZoneModel;
import slash.navigation.converter.gui.models.UnitSystemModel;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gui.helpers.WindowHelper;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.TimeZone;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static slash.navigation.converter.gui.models.PositionColumns.*;
import static slash.common.io.Transfer.formatTime;

public class PositionsModelCallbackImplTest {
    private static final Locale SWEDISH = Locale.of("sv", "SE");
    private static final TimeZone ZONE_UTC = TimeZone.getTimeZone("UTC");
    private static final TimeZone ZONE_BERLIN = TimeZone.getTimeZone("Europe/Berlin");

    private PositionsModelCallback sut;
    private TimeZoneModel timeZoneModel;
    private NavigationPosition position;
    private Locale originalLocale;

    @BeforeEach
    public void setUp() {
        originalLocale = Locale.getDefault();
        Locale.setDefault(Locale.GERMAN);

        timeZoneModel = new InMemoryTimeZoneModel(ZONE_UTC);

        sut = new PositionsModelCallbackImpl(timeZoneModel);
        position = mock(NavigationPosition.class);
    }

    @AfterEach
    public void tearDown() {
        Locale.setDefault(originalLocale);
    }

    @Test
    public void testTimeEditStringRoundTripForRepresentativeTimes() throws DateTimeParserException {
        CompactCalendar reference1970 = cal(1970, 1, 1, 0, 0, 0);
        int[][] representativeTimes = {{0, 0, 0}, {9, 0, 0}, {23, 59, 59}};
        for (int[] hms : representativeTimes) {
            CompactCalendar time = cal(1970, 1, 1, hms[0], hms[1], hms[2]);
            String editString = formatTime(time);
            Calendar parsed = Transfer.getTimeFormat(ZONE_UTC.getID()).parse(editString, reference1970);
            assertEquals(time.getTimeInMillis(), parsed.getTimeInMillis());
        }
    }

    @Test
    public void testTimeEditStringIsNotCompactCalendarToString() throws DateTimeParserException {
        CompactCalendar time = cal(1970, 1, 1, 9, 0, 0);
        String editString = formatTime(time);
        assertNotEquals(time.toString(), editString);
        // must be parseable by the H:mm:ss time format, unlike CompactCalendar#toString()
        Transfer.getTimeFormat(ZONE_UTC.getID()).parse(editString, time);
    }

    @Test
    public void testGetStringNull() {
        timeZoneModel.setTimeZone(ZONE_UTC);
        NavigationPosition position = new GpxPosition(null, null, null, null, null, null);
        assertEquals("", sut.getStringAt(position, DATE_TIME_COLUMN_INDEX));
        assertEquals("", sut.getStringAt(position, DATE_COLUMN_INDEX));
        assertEquals("", sut.getStringAt(position, TIME_COLUMN_INDEX));
        assertEquals("", sut.getStringAt(position, DESCRIPTION_COLUMN_INDEX));
        assertEquals("", sut.getStringAt(position, LONGITUDE_COLUMN_INDEX));
        assertEquals("", sut.getStringAt(position, LATITUDE_COLUMN_INDEX));
        assertEquals("", sut.getStringAt(position, ELEVATION_COLUMN_INDEX));
        assertEquals("", sut.getStringAt(position, SPEED_COLUMN_INDEX));
    }

    @Test
    public void testGetStringUTC() {
        timeZoneModel.setTimeZone(ZONE_UTC);
        NavigationPosition position = createTestPosition(2025, 3, 2, 21, 34, 56);
        assertEquals("02.03.25, 21:34:56", sut.getStringAt(position, DATE_TIME_COLUMN_INDEX));
        assertEquals("02.03.25", sut.getStringAt(position, DATE_COLUMN_INDEX));
        assertEquals("21:34:56", sut.getStringAt(position, TIME_COLUMN_INDEX));
        assertEquals("test", sut.getStringAt(position, DESCRIPTION_COLUMN_INDEX));
//        assertEquals("1.2", sut.getStringAt(position, LONGITUDE_COLUMN_INDEX));
//        assertEquals("3.4", sut.getStringAt(position, LATITUDE_COLUMN_INDEX));
//        assertEquals("5.6 m", sut.getStringAt(position, ELEVATION_COLUMN_INDEX));
//        assertEquals("7.8 km/h", sut.getStringAt(position, SPEED_COLUMN_INDEX));


        position = createTestPosition(2025, 1, 1, 0, 0, 0);
        assertEquals("01.01.25, 00:00:00", sut.getStringAt(position, DATE_TIME_COLUMN_INDEX));
        assertEquals("01.01.25", sut.getStringAt(position, DATE_COLUMN_INDEX));
        assertEquals("00:00:00", sut.getStringAt(position, TIME_COLUMN_INDEX));

        position = createTestPosition(1945, 1, 1, 0, 0, 0);
        assertEquals("01.01.45, 00:00:00", sut.getStringAt(position, DATE_TIME_COLUMN_INDEX));
        assertEquals("01.01.45", sut.getStringAt(position, DATE_COLUMN_INDEX));
        assertEquals("00:00:00", sut.getStringAt(position, TIME_COLUMN_INDEX));
    }

    @Test
    public void testGetStringBerlin() {
        timeZoneModel.setTimeZone(ZONE_BERLIN);

        NavigationPosition position = createTestPosition(2025, 2, 1, 21, 34, 56);
        assertEquals("01.02.25, 22:34:56", sut.getStringAt(position, DATE_TIME_COLUMN_INDEX));
        assertEquals("01.02.25", sut.getStringAt(position, DATE_COLUMN_INDEX));
        assertEquals("22:34:56", sut.getStringAt(position, TIME_COLUMN_INDEX));
        assertEquals("test", sut.getStringAt(position, DESCRIPTION_COLUMN_INDEX));
//        assertEquals("1.2", sut.getStringAt(position, LONGITUDE_COLUMN_INDEX));
//        assertEquals("3.4", sut.getStringAt(position, LATITUDE_COLUMN_INDEX));
//        assertEquals("5.6 m", sut.getStringAt(position, ELEVATION_COLUMN_INDEX));
//        assertEquals("7.8 km/h", sut.getStringAt(position, SPEED_COLUMN_INDEX));

        position = createTestPosition(2025, 1, 1, 0, 0, 0);
        assertEquals("01.01.25, 01:00:00", sut.getStringAt(position, DATE_TIME_COLUMN_INDEX));
        assertEquals("01.01.25", sut.getStringAt(position, DATE_COLUMN_INDEX));
        assertEquals("01:00:00", sut.getStringAt(position, TIME_COLUMN_INDEX));

        position = createTestPosition(1945, 1, 1, 0, 0, 0);
        assertEquals("01.01.45, 01:00:00", sut.getStringAt(position, DATE_TIME_COLUMN_INDEX));
        assertEquals("01.01.45", sut.getStringAt(position, DATE_COLUMN_INDEX));
        assertEquals("01:00:00", sut.getStringAt(position, TIME_COLUMN_INDEX));
    }

    @Test
    public void testSetSameValueUTC() {
        // If you only click in the cell and don't change anything, the value should not change.
        timeZoneModel.setTimeZone(ZONE_UTC);
        NavigationPosition referencePosition = createTestPosition(2025, 2, 1, 21, 34, 56);
        NavigationPosition position = createTestPosition(2025, 2, 1, 21, 34, 56);

        assertFalse(sut.setValueAt(position, DATE_TIME_COLUMN_INDEX, sut.getStringAt(position, DATE_TIME_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, DATE_COLUMN_INDEX, sut.getStringAt(position, DATE_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, TIME_COLUMN_INDEX, sut.getStringAt(position, TIME_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, DESCRIPTION_COLUMN_INDEX, sut.getStringAt(position, DESCRIPTION_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

//        sut.setValueAt(position, LONGITUDE_COLUMN_INDEX, sut.getStringAt(position, LONGITUDE_COLUMN_INDEX));
//        assertEquals(referencePosition, position);
//
//        sut.setValueAt(position, LATITUDE_COLUMN_INDEX, sut.getStringAt(position, LATITUDE_COLUMN_INDEX));
//        assertEquals(referencePosition, position);
//
//        sut.setValueAt(position, ELEVATION_COLUMN_INDEX, sut.getStringAt(position, ELEVATION_COLUMN_INDEX));
//        assertEquals(referencePosition, position);
//
//        sut.setValueAt(position, SPEED_COLUMN_INDEX, sut.getStringAt(position, SPEED_COLUMN_INDEX));
//        assertEquals(referencePosition, position);
    }

    @Test
    public void testSetSameValueUTC_1945() {
        // If you only click in the cell and don't change anything, the value should not change.
        timeZoneModel.setTimeZone(ZONE_UTC);
        NavigationPosition referencePosition = createTestPosition(1945, 2, 1, 21, 34, 56);
        NavigationPosition position = createTestPosition(1945, 2, 1, 21, 34, 56);

        assertFalse(sut.setValueAt(position, DATE_TIME_COLUMN_INDEX, sut.getStringAt(position, DATE_TIME_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, DATE_COLUMN_INDEX, sut.getStringAt(position, DATE_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, TIME_COLUMN_INDEX, sut.getStringAt(position, TIME_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);
    }

    @Test
    public void testSetSameValueBerlin() {
        // If you only click in the cell and don't change anything, the value should not change.
        timeZoneModel.setTimeZone(ZONE_BERLIN);
        NavigationPosition referencePosition = createTestPosition(2025, 2, 1, 21, 34, 56);
        NavigationPosition position = createTestPosition(2025, 2, 1, 21, 34, 56);

        assertFalse(sut.setValueAt(position, DATE_TIME_COLUMN_INDEX, sut.getStringAt(position, DATE_TIME_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, DATE_COLUMN_INDEX, sut.getStringAt(position, DATE_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, TIME_COLUMN_INDEX, sut.getStringAt(position, TIME_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, DESCRIPTION_COLUMN_INDEX, sut.getStringAt(position, DESCRIPTION_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

//        sut.setValueAt(position, LONGITUDE_COLUMN_INDEX, sut.getStringAt(position, LONGITUDE_COLUMN_INDEX));
//        assertEquals(referencePosition, position);
//
//        sut.setValueAt(position, LATITUDE_COLUMN_INDEX, sut.getStringAt(position, LATITUDE_COLUMN_INDEX));
//        assertEquals(referencePosition, position);
//
//        sut.setValueAt(position, ELEVATION_COLUMN_INDEX, sut.getStringAt(position, ELEVATION_COLUMN_INDEX));
//        assertEquals(referencePosition, position);
//
//        sut.setValueAt(position, SPEED_COLUMN_INDEX, sut.getStringAt(position, SPEED_COLUMN_INDEX));
//        assertEquals(referencePosition, position);
    }

    @Test
    public void testSetSameValueBERLIN_1945() {
        // If you only click in the cell and don't change anything, the value should not change.
        timeZoneModel.setTimeZone(ZONE_BERLIN);
        NavigationPosition referencePosition = createTestPosition(1945, 2, 1, 21, 34, 56);
        NavigationPosition position = createTestPosition(1945, 2, 1, 21, 34, 56);

        assertFalse(sut.setValueAt(position, DATE_TIME_COLUMN_INDEX, sut.getStringAt(position, DATE_TIME_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, DATE_COLUMN_INDEX, sut.getStringAt(position, DATE_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);

        assertFalse(sut.setValueAt(position, TIME_COLUMN_INDEX, sut.getStringAt(position, TIME_COLUMN_INDEX)), "unchanged value must report not applied");
        assertEquals(referencePosition, position);
    }


    @Test
    public void testSetDateUTC() {
        timeZoneModel.setTimeZone(ZONE_UTC);
        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        sut.setValueAt(position, DATE_COLUMN_INDEX, "01.01.25");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.2025", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.2025", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.25", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "10.8.23", cal(2023, 8, 10, 1, 2, 3));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.1998", cal(1998, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.98", cal(1998, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.98", cal(1998, 1, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.1945", cal(1945, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.45", cal(2045, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.45", cal(2045, 1, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_COLUMN_INDEX, null, null);
        runSetTimeTestStep(DATE_COLUMN_INDEX, "", null);

        // Variant: if no value has been set yet ==> then 00:00:00 is assumed in the input time zone.
        when(position.getTime()).thenReturn(null);

        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.25", cal(2025, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.2025", cal(2025, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.2025", cal(2025, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.25", cal(2025, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "10.8.23", cal(2023, 8, 10, 0, 0, 0));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.1998", cal(1998, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.98", cal(1998, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.98", cal(1998, 1, 1, 0, 0, 0));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.1945", cal(1945, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.45", cal(2045, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.45", cal(2045, 1, 1, 0, 0, 0));
    }

    @Test
    public void testSetDateUTC_SWEDISH() {
        Locale.setDefault(SWEDISH);
        timeZoneModel.setTimeZone(ZONE_UTC);

        assertTrue(Transfer.getDateFormat(ZONE_UTC.getID()).getPatternInfo().startsWith("y-"));

        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        sut.setValueAt(position, DATE_COLUMN_INDEX, "2025-01-01");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(DATE_COLUMN_INDEX, "25-01-01", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "2025-1-1", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "25-1-1", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "23-8-10", cal(2023, 8, 10, 1, 2, 3));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1998-1-1", cal(1998, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "98-01-01", cal(1998, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "98-1-1", cal(1998, 1, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1945-1-1", cal(1945, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "45-01-01", cal(2045, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "45-1-1", cal(2045, 1, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_COLUMN_INDEX, null, null);
        runSetTimeTestStep(DATE_COLUMN_INDEX, "", null);

        // Variant: if no value has been set yet ==> then 00:00:00 is assumed in the input time zone.
        when(position.getTime()).thenReturn(null);

        runSetTimeTestStep(DATE_COLUMN_INDEX, "25-01-01", cal(2025, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "2025-01-01", cal(2025, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "2025-1-1", cal(2025, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "25-1-1", cal(2025, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "23-8-10", cal(2023, 8, 10, 0, 0, 0));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1998-1-1", cal(1998, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "98-01-01", cal(1998, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "98-1-1", cal(1998, 1, 1, 0, 0, 0));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1945-1-1", cal(1945, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "45-01-01", cal(2045, 1, 1, 0, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "45-1-1", cal(2045, 1, 1, 0, 0, 0));
    }

    @Test
    public void testSetDateBerlin() {
        timeZoneModel.setTimeZone(ZONE_BERLIN);
        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        sut.setValueAt(position, DATE_COLUMN_INDEX, "01.01.25");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.2025", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.2025", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.25", cal(2025, 1, 1, 1, 2, 3));

        // Value in summer time !!
        runSetTimeTestStep(DATE_COLUMN_INDEX, "10.8.23", cal(2023, 8, 10, 0, 2, 3));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.1998", cal(1998, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.98", cal(1998, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.98", cal(1998, 1, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.1945", cal(1945, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "01.01.45", cal(2045, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "1.1.45", cal(2045, 1, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_COLUMN_INDEX, null, null);
        runSetTimeTestStep(DATE_COLUMN_INDEX, "", null);

        // Variant: if no value has been set yet ==> then 00:00:00 is assumed in the input time zone.
        when(position.getTime()).thenReturn(null);

        runSetTimeTestStep(DATE_COLUMN_INDEX, "02.01.25", cal(2025, 1, 1, 23, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "02.01.2025", cal(2025, 1, 1, 23, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "2.1.2025", cal(2025, 1, 1, 23, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "2.1.25", cal(2025, 1, 1, 23, 0, 0));

        // Value in summer time !!
        runSetTimeTestStep(DATE_COLUMN_INDEX, "10.8.23", cal(2023, 8, 9, 22, 0, 0));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "2.1.1998", cal(1998, 1, 1, 23, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "02.01.98", cal(1998, 1, 1, 23, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "2.1.98", cal(1998, 1, 1, 23, 0, 0));

        runSetTimeTestStep(DATE_COLUMN_INDEX, "2.1.1945", cal(1945, 1, 1, 23, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "02.01.45", cal(2045, 1, 1, 23, 0, 0));
        runSetTimeTestStep(DATE_COLUMN_INDEX, "2.1.45", cal(2045, 1, 1, 23, 0, 0));
    }

    @Test
    public void testSetTimeUtc() {
        timeZoneModel.setTimeZone(ZONE_UTC);
        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        sut.setValueAt(position, TIME_COLUMN_INDEX, "01:02:03");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(TIME_COLUMN_INDEX, "1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:65:78", cal(2025, 1, 1, 16, 6, 18));

        // Value in summer time (even if UTC doesn't know that)
        when(position.getTime()).thenReturn(cal(2025, 8, 1, 1, 2, 3));

        runSetTimeTestStep(TIME_COLUMN_INDEX, "1:2:3", cal(2025, 8, 1, 1, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25:35", cal(2025, 8, 1, 15, 25, 35));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:65:78", cal(2025, 8, 1, 16, 6, 18));


        runSetTimeTestStep(TIME_COLUMN_INDEX, null, null);
        runSetTimeTestStep(TIME_COLUMN_INDEX, "", null);

        // Variant if no value has yet been set ==> then 1st January 1970 will be used as the date
        when(position.getTime()).thenReturn(null);

        runSetTimeTestStep(TIME_COLUMN_INDEX, "1:2:3", cal(1970, 1, 1, 1, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25:35", cal(1970, 1, 1, 15, 25, 35));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:65:78", cal(1970, 1, 1, 16, 6, 18));
    }

    @Test
    public void testSetTimeUtc_SWEDISH() {
        Locale.setDefault(SWEDISH);
        timeZoneModel.setTimeZone(ZONE_UTC);
        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        sut.setValueAt(position, TIME_COLUMN_INDEX, "01:02:03");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(TIME_COLUMN_INDEX, "1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:65:78", cal(2025, 1, 1, 16, 6, 18));

        // Value in summer time (even if UTC doesn't know that)
        when(position.getTime()).thenReturn(cal(2025, 8, 1, 1, 2, 3));

        runSetTimeTestStep(TIME_COLUMN_INDEX, "1:2:3", cal(2025, 8, 1, 1, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25:35", cal(2025, 8, 1, 15, 25, 35));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:65:78", cal(2025, 8, 1, 16, 6, 18));


        runSetTimeTestStep(TIME_COLUMN_INDEX, null, null);
        runSetTimeTestStep(TIME_COLUMN_INDEX, "", null);

        // Variant if no value has yet been set ==> then 1st January 1970 will be used as the date
        when(position.getTime()).thenReturn(null);

        runSetTimeTestStep(TIME_COLUMN_INDEX, "1:2:3", cal(1970, 1, 1, 1, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25:35", cal(1970, 1, 1, 15, 25, 35));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:65:78", cal(1970, 1, 1, 16, 6, 18));
    }

    @Test
    public void testSetTimeBerlin() {
        timeZoneModel.setTimeZone(ZONE_BERLIN);
        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        sut.setValueAt(position, TIME_COLUMN_INDEX, "02:02:03");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(TIME_COLUMN_INDEX, "1:2:3", cal(2025, 1, 1, 0, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25:35", cal(2025, 1, 1, 14, 25, 35));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:65:78", cal(2025, 1, 1, 15, 6, 18));

        // Value in summer time !!
        when(position.getTime()).thenReturn(cal(2025, 8, 1, 1, 2, 3));

        sut.setValueAt(position, TIME_COLUMN_INDEX, "03:02:03");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(TIME_COLUMN_INDEX, "1:2:3", cal(2025, 7, 31, 23, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "2:33:44", cal(2025, 8, 1, 0, 33, 44));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25:35", cal(2025, 8, 1, 13, 25, 35));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:65:78", cal(2025, 8, 1, 14, 6, 18));

        // Special times due to the time change
        when(position.getTime()).thenReturn(cal(2025, 3, 30, 1, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "2:33:44", cal(2025, 3, 30, 1, 33, 44));
        when(position.getTime()).thenReturn(cal(2025, 10, 26, 1, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "2:33:44", cal(2025, 10, 26, 1, 33, 44));


        runSetTimeTestStep(TIME_COLUMN_INDEX, null, null);
        runSetTimeTestStep(TIME_COLUMN_INDEX, "", null);

        // Variant if no value has yet been set ==> then 1st January 1970 will be used as the date
        when(position.getTime()).thenReturn(null);

        runSetTimeTestStep(TIME_COLUMN_INDEX, "1:2:3", cal(1970, 1, 1, 0, 2, 3));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25:35", cal(1970, 1, 1, 14, 25, 35));
        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:65:78", cal(1970, 1, 1, 15, 6, 18));
    }

    @Test
    public void testSetDateTimeUtc() {
        timeZoneModel.setTimeZone(ZONE_UTC);

        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        sut.setValueAt(position, DATE_TIME_COLUMN_INDEX, "01.01.25, 01:02:03");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 15:65:78", cal(2025, 1, 1, 16, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.25, 1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.2025, 15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.2025, 15:65:78", cal(2025, 1, 1, 16, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.45, 1:2:3", cal(2045, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.1945, 1:2:3", cal(1945, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.98, 1:2:3", cal(1998, 1, 1, 1, 2, 3));

        // Value in summer time (even if UTC doesn't know that)
        when(position.getTime()).thenReturn(cal(2025, 8, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 1:2:3", cal(2025, 8, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 15:25:35", cal(2025, 8, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 15:65:78", cal(2025, 8, 1, 16, 6, 18));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, null, null);
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "", null);

        // Variant if no value has yet been set
        when(position.getTime()).thenReturn(null);

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 15:65:78", cal(2025, 1, 1, 16, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.25, 1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.2025, 15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.2025, 15:65:78", cal(2025, 1, 1, 16, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.45, 1:2:3", cal(2045, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.1945, 1:2:3", cal(1945, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.98, 1:2:3", cal(1998, 1, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 1:2:3", cal(2025, 8, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 15:25:35", cal(2025, 8, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 15:65:78", cal(2025, 8, 1, 16, 6, 18));
    }

    @Test
    public void testSetDateTimeUtc_LocaleSWEDISH() {
        Locale.setDefault(SWEDISH);
        timeZoneModel.setTimeZone(ZONE_UTC);

        assertTrue(Transfer.getDateFormat(ZONE_UTC.getID()).getPatternInfo().startsWith("y-"));

        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        sut.setValueAt(position, DATE_TIME_COLUMN_INDEX, "2025-01-01 01:02:03");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "25-01-01 1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "25-01-01 15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "25-01-01 15:65:78", cal(2025, 1, 1, 16, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "25-1-1 1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-1-1 15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-1-1 15:65:78", cal(2025, 1, 1, 16, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "45-1-1 1:2:3", cal(2045, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1945-1-1 1:2:3", cal(1945, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "98-1-1 1:2:3", cal(1998, 1, 1, 1, 2, 3));

        // Value in summer time (even if UTC doesn't know that)
        when(position.getTime()).thenReturn(cal(2025, 8, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-8-1 1:2:3", cal(2025, 8, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-8-1 15:25:35", cal(2025, 8, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-8-1 15:65:78", cal(2025, 8, 1, 16, 6, 18));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, null, null);
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "", null);

        // Variant if no value has yet been set
        when(position.getTime()).thenReturn(null);

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "25-01-01 1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "25-01-01 15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "25-01-01 15:65:78", cal(2025, 1, 1, 16, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "25-1-1 1:2:3", cal(2025, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-1-1 15:25:35", cal(2025, 1, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-1-1 15:65:78", cal(2025, 1, 1, 16, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "45-1-1 1:2:3", cal(2045, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1945-1-1 1:2:3", cal(1945, 1, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "98-1-1 1:2:3", cal(1998, 1, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-8-1 1:2:3", cal(2025, 8, 1, 1, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-8-1 15:25:35", cal(2025, 8, 1, 15, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2025-8-1 15:65:78", cal(2025, 8, 1, 16, 6, 18));
    }

    @Test
    public void testSetDateTimeBerlin() {
        timeZoneModel.setTimeZone(ZONE_BERLIN);

        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        sut.setValueAt(position, DATE_TIME_COLUMN_INDEX, "01.01.25, 02:02:03");
        verify(position, atLeast(1)).getTime();
        verifyNoMoreInteractions(position);
        clearInvocations(position);

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 1:2:3", cal(2025, 1, 1, 0, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 15:25:35", cal(2025, 1, 1, 14, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 15:65:78", cal(2025, 1, 1, 15, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.25, 1:2:3", cal(2025, 1, 1, 0, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.2025, 15:25:35", cal(2025, 1, 1, 14, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.2025, 15:65:78", cal(2025, 1, 1, 15, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.45, 1:2:3", cal(2045, 1, 1, 0, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.1945, 1:2:3", cal(1945, 1, 1, 0, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.98, 1:2:3", cal(1998, 1, 1, 0, 2, 3));

        // Value in summer time !!
        when(position.getTime()).thenReturn(cal(2025, 8, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 1:2:3", cal(2025, 7, 31, 23, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 15:25:35", cal(2025, 8, 1, 13, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 15:65:78", cal(2025, 8, 1, 14, 6, 18));

        // Special times due to the time change
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "30.03.2025, 2:33:44", cal(2025, 3, 30, 1, 33, 44));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "26.10.2025, 2:33:44", cal(2025, 10, 26, 1, 33, 44));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, null, null);
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "", null);

        // Variant if no value has yet been set
        when(position.getTime()).thenReturn(null);

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 1:2:3", cal(2025, 1, 1, 0, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 15:25:35", cal(2025, 1, 1, 14, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "01.01.25, 15:65:78", cal(2025, 1, 1, 15, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.25, 1:2:3", cal(2025, 1, 1, 0, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.2025, 15:25:35", cal(2025, 1, 1, 14, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.2025, 15:65:78", cal(2025, 1, 1, 15, 6, 18));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.45, 1:2:3", cal(2045, 1, 1, 0, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.1945, 1:2:3", cal(1945, 1, 1, 0, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.1.98, 1:2:3", cal(1998, 1, 1, 0, 2, 3));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 1:2:3", cal(2025, 7, 31, 23, 2, 3));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 15:25:35", cal(2025, 8, 1, 13, 25, 35));
        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "1.8.2025, 15:65:78", cal(2025, 8, 1, 14, 6, 18));
    }

    // #294 acceptance: the common variant without seconds parses for a "...HH:mm:ss" column
    @Test
    public void testSetDateTimeAcceptsMissingSeconds() {
        Locale.setDefault(SWEDISH);
        timeZoneModel.setTimeZone(ZONE_UTC);

        assertTrue(Transfer.getDateTimeFormat(ZONE_UTC.getID()).getPatternInfo().startsWith("y-"));

        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        runSetTimeTestStep(DATE_TIME_COLUMN_INDEX, "2026-08-18 10:00", cal(2026, 8, 18, 10, 0, 0));
    }

    @Test
    public void testSetTimeAcceptsMissingSeconds() {
        timeZoneModel.setTimeZone(ZONE_UTC);
        when(position.getTime()).thenReturn(cal(2025, 1, 1, 1, 2, 3));

        runSetTimeTestStep(TIME_COLUMN_INDEX, "15:25", cal(2025, 1, 1, 15, 25, 0));
    }

    @Test
    public void testOnlyValuesEndingInHoursAndMinutesAreRetriedWithSeconds() {
        assertTrue(PositionsModelCallbackImpl.lacksSeconds("2026-08-18 10:00"));
        assertTrue(PositionsModelCallbackImpl.lacksSeconds("10:00"));
        assertTrue(PositionsModelCallbackImpl.lacksSeconds("1.8.2025, 9:05"));
        assertFalse(PositionsModelCallbackImpl.lacksSeconds("10:00:00"));
        assertFalse(PositionsModelCallbackImpl.lacksSeconds("1.8.2025, 15:65:78"));
        assertFalse(PositionsModelCallbackImpl.lacksSeconds("18.08.2026"));
        assertFalse(PositionsModelCallbackImpl.lacksSeconds("not a date"));
    }

    @Test
    public void testSetLongitudeInvalidKeepsOldValueAndDoesNotThrow() {
        when(position.getLongitude()).thenReturn(1.2);

        runInvalidValueTestStep(LONGITUDE_COLUMN_INDEX, "not a longitude", "longitude-format-error", () -> {
            verify(position, atLeast(1)).getLongitude();
            verify(position).setLongitude(1.2);
        });
    }

    @Test
    public void testSetLatitudeInvalidKeepsOldValueAndDoesNotThrow() {
        when(position.getLatitude()).thenReturn(3.4);

        runInvalidValueTestStep(LATITUDE_COLUMN_INDEX, "not a latitude", "latitude-format-error", () -> {
            verify(position, atLeast(1)).getLatitude();
            verify(position).setLatitude(3.4);
        });
    }

    @Test
    public void testSetElevationInvalidKeepsOldValueAndDoesNotThrow() {
        when(position.getElevation()).thenReturn(5.6);

        runInvalidValueTestStep(ELEVATION_COLUMN_INDEX, "not an elevation", "elevation-format-error", () -> {
            verify(position, atLeast(1)).getElevation();
            verify(position).setElevation(5.6);
        });
    }

    @Test
    public void testSetSpeedInvalidKeepsOldValueAndDoesNotThrow() {
        when(position.getSpeed()).thenReturn(7.8);

        runInvalidValueTestStep(SPEED_COLUMN_INDEX, "not a speed", "speed-format-error", () -> {
            verify(position, atLeast(1)).getSpeed();
            verify(position).setSpeed(7.8);
        });
    }

    // setValueAt resolves the preferred degree/unit format and the error dialog via
    // BaseRouteConverter.getInstance(), which is null in a plain unit test (no running GUI) -
    // mock the static methods directly instead of building a full BaseRouteConverter fixture,
    // and stub out WindowHelper so no real (headless-hostile) dialog is shown.
    private void runInvalidValueTestStep(int column, String invalidInput, String bundleKey, Runnable verification) {
        BaseRouteConverter mockConverter = mock(BaseRouteConverter.class);
        when(mockConverter.getUnitSystemModel()).thenReturn(new UnitSystemModel());
        ResourceBundle bundle = new ListResourceBundle() {
            protected Object[][] getContents() {
                return new Object[][]{
                        {bundleKey, "Could not parse ''{0}''."},
                };
            }
        };

        try (MockedStatic<BaseRouteConverter> mockedBaseRouteConverter = mockStatic(BaseRouteConverter.class);
             MockedStatic<WindowHelper> mockedWindowHelper = mockStatic(WindowHelper.class)) {
            mockedBaseRouteConverter.when(BaseRouteConverter::getInstance).thenReturn(mockConverter);
            mockedBaseRouteConverter.when(BaseRouteConverter::getBundle).thenReturn(bundle);

            assertFalse(sut.setValueAt(position, column, invalidInput), "rejected value must report not applied");
        }

        verification.run();
    }

    @Test
    public void testSetDateInvalidKeepsOldValueAndDoesNotThrow() {
        timeZoneModel.setTimeZone(ZONE_UTC);
        CompactCalendar oldTime = cal(2025, 1, 1, 1, 2, 3);
        when(position.getTime()).thenReturn(oldTime);

        assertFalse(sut.setValueAt(position, DATE_COLUMN_INDEX, "not a date"), "rejected value must report not applied");

        verify(position, atLeast(1)).getTime();
        verify(position).setTime(oldTime);
    }

    @Test
    public void testSetTimeInvalidKeepsOldValueAndDoesNotThrow() {
        timeZoneModel.setTimeZone(ZONE_UTC);
        CompactCalendar oldTime = cal(2025, 1, 1, 1, 2, 3);
        when(position.getTime()).thenReturn(oldTime);

        assertFalse(sut.setValueAt(position, TIME_COLUMN_INDEX, "not a time"), "rejected value must report not applied");

        verify(position, atLeast(1)).getTime();
        verify(position).setTime(oldTime);
    }

    @Test
    public void testSetDateTimeInvalidKeepsOldValueAndDoesNotThrow() {
        timeZoneModel.setTimeZone(ZONE_UTC);
        CompactCalendar oldTime = cal(2025, 1, 1, 1, 2, 3);
        when(position.getTime()).thenReturn(oldTime);

        assertFalse(sut.setValueAt(position, DATE_TIME_COLUMN_INDEX, "not a date time"), "rejected value must report not applied");

        verify(position, atLeast(1)).getTime();
        verify(position).setTime(oldTime);
    }

    // #484 acceptance: the parse error dialog must not open from inside setValueAt, since the table
    // is still editing at that point and a queued layout pass re-triggers the parse error through
    // JTable.columnMarginChanged -> stopCellEditing, looping until StackOverflowError
    @Test
    public void parseErrorIsReportedAfterTheEditReturns() throws Exception {
        timeZoneModel.setTimeZone(ZONE_UTC);
        PositionsModelCallbackImpl impl = (PositionsModelCallbackImpl) sut;
        List<String> recordedKeys = new ArrayList<>();
        BiConsumer<String, Object[]> recordingSink = (key, arguments) -> recordedKeys.add(key);
        impl.setParseErrorSink(recordingSink);

        SwingUtilities.invokeAndWait(() -> {
            assertFalse(sut.setValueAt(position, DATE_TIME_COLUMN_INDEX, "not a date"), "rejected value must report not applied");
            assertTrue(recordedKeys.isEmpty(), "parse error must not be reported before the edit returns");
        });

        SwingUtilities.invokeAndWait(() -> {});

        assertEquals(1, recordedKeys.size());
        assertEquals("date-time-format-error", recordedKeys.get(0));
    }

    private void runSetTimeTestStep(int column, String toSet, CompactCalendar expectedSet) {
        assertTrue(sut.setValueAt(position, column, toSet), "applied value must report applied");
        verify(position, atLeast(1)).getTime();
        verify(position).setTime(expectedSet);
        verifyNoMoreInteractions(position);
        clearInvocations(position);
    }

    private static NavigationPosition createTestPosition(int year, int month, int day,
                                                         int hour, int minute, int second) {

        CompactCalendar calendar = cal(year, month, day, hour, minute, second);
        return new GpxPosition(1.2, 3.4, 5.6, 7.8, calendar, "test");
    }

    /**
     * Keeps the time zone in a field instead of java.util.prefs: the user preferences
     * are shared by every JVM of the user, so concurrent test runs (e.g. parallel
     * builds in several checkouts) flipped the zone between UTC and Berlin
     * in the middle of a test.
     */
    private static class InMemoryTimeZoneModel extends TimeZoneModel {
        private String timeZoneId;

        InMemoryTimeZoneModel(TimeZone timeZone) {
            super("unused", timeZone);
            this.timeZoneId = timeZone.getID();
        }

        public String getTimeZoneId() {
            return timeZoneId;
        }

        public void setTimeZone(TimeZone timeZone) {
            this.timeZoneId = timeZone.getID();
            fireChanged();
        }
    }

    private static CompactCalendar cal(int year, int month, int day, int hour, int minute, int second) {
        Calendar c = Calendar.getInstance(ZONE_UTC);
        c.clear(); // prevents "remnants" such as milliseconds
        c.set(year, month - 1, day, hour, minute, second);
        return CompactCalendar.fromCalendar(c);
    }
}