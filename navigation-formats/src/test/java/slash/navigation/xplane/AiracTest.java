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

    Copyright (C) 2027 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.xplane;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static slash.navigation.xplane.Airac.cycle;

/**
 * Tests the AIRAC cycle identifiers against the "AIRAC dates" publication of EUROCONTROL.
 *
 * @author Christian Pesch
 */

public class AiracTest {
    private static void assertCycle(String expected, int year, int month, int day) {
        assertEquals(expected, cycle(LocalDate.of(year, month, day)));
    }

    @Test
    public void cycleStartsOnItsEffectiveDate() {
        assertCycle("2001", 2020, 1, 2);
        assertCycle("2001", 2020, 1, 29);
        assertCycle("2002", 2020, 1, 30);
        assertCycle("2101", 2021, 1, 28);
        assertCycle("2401", 2024, 1, 25);
        assertCycle("2613", 2026, 12, 24);
        assertCycle("2701", 2027, 1, 21);
        assertCycle("2813", 2028, 12, 21);
    }

    @Test
    public void someYearsHave14Cycles() {
        assertCycle("2013", 2020, 12, 30);
        assertCycle("2014", 2020, 12, 31);
        assertCycle("2014", 2021, 1, 27);
    }

    @Test
    public void firstDaysOfAYearBelongToTheCycleOfTheYearBefore() {
        assertCycle("2613", 2027, 1, 2);
        assertCycle("2613", 2027, 1, 20);
    }

    @Test
    public void datesBeforeTheReferenceDateWork() {
        assertCycle("1913", 2020, 1, 1);
    }
}
