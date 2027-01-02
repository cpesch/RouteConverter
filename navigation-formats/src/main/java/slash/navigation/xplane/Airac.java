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

import java.time.LocalDate;

import static java.lang.String.format;
import static java.time.temporal.ChronoUnit.DAYS;
import static java.util.Locale.ROOT;

/**
 * Computes the identifier of the AIRAC cycle, which an X-Plane flight plan has to carry.
 * Cycles take 28 days, their identifier is YYNN: the year of the effective date and the number
 * of the cycle within that year. Most years have 13 cycles, some have 14.
 *
 * @author Christian Pesch
 */

class Airac {
    private static final int CYCLE_DAYS = 28;
    // cycle 2001 according to the "AIRAC dates" publication of EUROCONTROL
    private static final LocalDate REFERENCE = LocalDate.of(2020, 1, 2);

    private Airac() {
    }

    static String cycle(LocalDate date) {
        long cycles = Math.floorDiv(DAYS.between(REFERENCE, date), CYCLE_DAYS);
        LocalDate effective = REFERENCE.plusDays(cycles * CYCLE_DAYS);
        int number = (effective.getDayOfYear() - 1) / CYCLE_DAYS + 1;
        return format(ROOT, "%02d%02d", effective.getYear() % 100, number);
    }
}
