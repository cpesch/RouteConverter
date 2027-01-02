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

package slash.navigation.garmin;

import slash.common.type.CompactCalendar;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the dates of Garmin text files, which Garmin's programs write according to the settings of the
 * computer and without a time zone.
 * <p>
 * Understood are year, month and day in this order, and day and month before the year, separated by
 * <code>/</code>, <code>.</code> or <code>-</code>, with a year of two or four digits, with or without a time of
 * day, with or without seconds, with or without AM and PM. Whether day or month come first is decided once for
 * all dates of a file: a first number above 12 means day first, a second number above 12 month first, and if
 * both or neither occur, the larger count wins and a draw means day first, like GPSBabel's
 * <code>dd/mm/yyyy</code>. A year of two digits belongs to this century unless that is more than one year
 * ahead. Times are the local time of the computer; a time that a change to daylight saving time skips is
 * shifted forward, one that occurs twice is the earlier one.
 *
 * @author Christian Pesch
 */

class GarminTxtDates {
    private static final Pattern DATE_TIME = Pattern.compile(
            "(\\d{1,4})\\s*([./\\-])\\s*(\\d{1,2})\\s*\\2\\s*(\\d{1,4})\\.?" +
                    "(?:[\\sT,]+(\\d{1,2}):(\\d{2})(?::(\\d{2})(?:[.,]\\d+)?)?\\s*([AaPp]\\.?\\s?[Mm]\\.?)?)?");
    private static final int FIRST_YEAR = 1900;
    private static final int LAST_YEAR = 2100;

    private final Clock clock;
    private final boolean monthFirst;

    GarminTxtDates(List<String> dates, Clock clock) {
        this.clock = clock;
        this.monthFirst = isMonthFirst(dates);
    }

    boolean isMonthFirst() {
        return monthFirst;
    }

    private static boolean isYearFirst(Matcher matcher) {
        return matcher.group(1).length() == 4 || Integer.parseInt(matcher.group(1)) > 31;
    }

    private static boolean isMonthFirst(List<String> dates) {
        int dayFirst = 0, monthFirst = 0;
        for (String date : dates) {
            Matcher matcher = DATE_TIME.matcher(date.trim());
            if (!matcher.matches() || isYearFirst(matcher))
                continue;
            int first = Integer.parseInt(matcher.group(1));
            int second = Integer.parseInt(matcher.group(3));
            if (first > 12 && second <= 12)
                dayFirst++;
            if (second > 12 && first <= 12)
                monthFirst++;
        }
        return monthFirst > dayFirst;
    }

    private int toYear(String text) {
        int year = Integer.parseInt(text);
        if (text.length() > 2)
            return year;
        int result = 2000 + year;
        return result > LocalDateTime.now(clock).getYear() + 1 ? result - 100 : result;
    }

    // returns null for a text that is not a date
    CompactCalendar parse(String date) {
        Matcher matcher = DATE_TIME.matcher(date.trim());
        if (!matcher.matches())
            return null;

        int year, month, day;
        if (isYearFirst(matcher)) {
            year = toYear(matcher.group(1));
            month = Integer.parseInt(matcher.group(3));
            day = Integer.parseInt(matcher.group(4));
        } else {
            year = toYear(matcher.group(4));
            month = Integer.parseInt(matcher.group(monthFirst ? 1 : 3));
            day = Integer.parseInt(matcher.group(monthFirst ? 3 : 1));
        }

        int hour = matcher.group(5) != null ? Integer.parseInt(matcher.group(5)) : 0;
        int minute = matcher.group(6) != null ? Integer.parseInt(matcher.group(6)) : 0;
        int second = matcher.group(7) != null ? Integer.parseInt(matcher.group(7)) : 0;
        if (matcher.group(8) != null) {
            if (hour < 1 || hour > 12)
                return null;
            boolean afternoon = matcher.group(8).toLowerCase(Locale.ROOT).startsWith("p");
            hour = hour % 12 + (afternoon ? 12 : 0);
        }
        if (year < FIRST_YEAR || year > LAST_YEAR)
            return null;

        try {
            // atZone() does not throw for a local time that a change of the offset skips or repeats
            return CompactCalendar.fromMillis(LocalDateTime.of(year, month, day, hour, minute, second)
                    .atZone(clock.getZone()).toInstant().toEpochMilli());
        } catch (DateTimeException e) {
            return null;
        }
    }
}
