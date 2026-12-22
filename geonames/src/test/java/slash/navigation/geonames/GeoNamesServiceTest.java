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
package slash.navigation.geonames;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.geonames.GeoNamesService.isUserRejected;

public class GeoNamesServiceTest {
    @Test
    public void testRecognizesRejectedUser() {
        assertTrue(isUserRejected("<geonames>\n<status message=\"invalid user\" value=\"10\"/>\n</geonames>"));
        assertTrue(isUserRejected("<geonames><status message=\"user does not exist.\" value=\"10\"/></geonames>"));
        assertTrue(isUserRejected("ERR:10:invalid user"));
    }

    @Test
    public void testOtherResultsAreNoRejectedUser() {
        assertFalse(isUserRejected("10"));
        assertFalse(isUserRejected("<geonames><status message=\"no result found\" value=\"15\"/></geonames>"));
        assertFalse(isUserRejected("<geonames><geoname><name>Berlin</name></geoname></geonames>"));
    }
}
