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
import slash.navigation.base.BaseRoute;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.NavigationFormatRegistry;
import slash.navigation.base.ParserResult;
import slash.navigation.common.NavigationPosition;

import java.io.File;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.base.NavigationTestCase.SAMPLE_PATH;
import static slash.navigation.base.NavigationTestCase.TEST_PATH;

/**
 * Compares the reading of the CUP sample files with expected values written by hand. The comparison with
 * GPSBabel 1.5.4 is done by {@code BabelGoldenReadIT} and {@code BabelGoldenWriteIT}.
 *
 * @author Christian Pesch
 */
public class SeeYouWaypointFormatIT {
    private final NavigationFormatParser parser = new NavigationFormatParser(new NavigationFormatRegistry());

    @SuppressWarnings("unchecked")
    private List<NavigationPosition> read(File file) throws IOException {
        ParserResult result = parser.read(file);
        assertTrue(result.isSuccessful(), "Cannot read " + file);
        BaseRoute<?, ?> route = result.getTheRoute();
        return (List<NavigationPosition>) route.getPositions();
    }

    private static void assertPosition(NavigationPosition position, double longitude, double latitude,
                                       Double elevation, String description) {
        assertEquals(longitude, position.getLongitude(), 0.000001);
        assertEquals(latitude, position.getLatitude(), 0.000001);
        if (elevation == null)
            assertNull(position.getElevation());
        else
            assertEquals(elevation, position.getElevation(), 0.0001);
        assertEquals(description, position.getDescription());
    }

    @Test
    public void readsTestFile() throws IOException {
        List<NavigationPosition> positions = read(new File(TEST_PATH + "from.cup"));
        assertEquals(4, positions.size());
        assertPosition(positions.get(0), 13.377717, 52.516267, 34.0, "Brandenburger Tor; Berlin");
        assertPosition(positions.get(1), 10.985133, 47.421017, 2962.0, "Zugspitze; Summit, Wetterstein");
        assertPosition(positions.get(2), -43.210533, -22.951900, 700.1256, "Cristo Redentor; Rio de Janeiro");
        assertPosition(positions.get(3), 151.215133, -33.857083, 5.0, "Sydney Opera House");
    }

    @Test
    public void readsFileWrittenByG7ToWin() throws IOException {
        List<NavigationPosition> positions = read(new File(SAMPLE_PATH + "gpx_with_g7towin.cup"));
        assertEquals(5, positions.size());
        assertPosition(positions.get(0), 10.244100, 53.571967, 5.0, "bei D 22885 Barsbüttel/Stemwarde");
        assertPosition(positions.get(2), -10.382283, -53.634850, -18.0, "bei D 22952 Lütjensee/Bollmoor");
        assertPosition(positions.get(4), 10.463467, 53.643517, 134.0, "bei D 22959 Linau; Geocache");
    }

    @Test
    public void readsFilesOfXCSoar() throws IOException {
        for (String name : new String[]{"waypoints", "waypoints2", "waypoints3"}) {
            List<NavigationPosition> positions = read(new File(SAMPLE_PATH + "xcsoar-" + name + ".cup"));
            assertEquals(5, positions.size(), name);
            assertPosition(positions.get(0), -70.011667, -32.653333, 6962.0, "Aconcagua; Highest mountain in south-america");
            assertPosition(positions.get(1), 7.706117, 51.051950, 488.0, "Bergneustadt; Rabbit holes, 20\" ditch south end of rwy");
        }
        assertPosition(read(new File(SAMPLE_PATH + "xcsoar-waypoints3.cup")).get(4),
                151.215267, -33.856950, 4.572, "Sydney Opera");

        List<NavigationPosition> parserTest = read(new File(SAMPLE_PATH + "xcsoar-wp_parser-test.cup"));
        assertEquals(90, parserTest.size());
        assertPosition(parserTest.get(0), 7.703617, 51.313050, 3472.0, "Altena; Airport");
        assertPosition(parserTest.get(1), 7.668883, 51.301950, 51.816, "Altena Bf; RAILWAYST");

        List<NavigationPosition> euregio = read(new File(SAMPLE_PATH + "xcsoar-euregio9.cup"));
        assertEquals(99, euregio.size());
        assertPosition(euregio.get(0), 6.191383, 50.814167, 189.0, "01Aachen (Pumpstation); Pumpstation GAFOR=34");
    }
}
