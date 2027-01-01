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
import slash.navigation.base.AllNavigationFormatRegistry;
import slash.navigation.base.BaseRoute;
import slash.navigation.base.NavigationFormatParser;
import slash.navigation.base.ParserResult;

import java.io.File;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static slash.common.io.Files.getExtension;
import static slash.navigation.base.NavigationTestCase.TEST_PATH;
import static slash.navigation.base.RouteCharacteristics.Waypoints;

public class SeeYouWaypointFormatIT {
    private final NavigationFormatParser parser = new NavigationFormatParser(new AllNavigationFormatRegistry());

    @Test
    public void testWaypoints() throws IOException {
        File source = new File(TEST_PATH + "from-seeyou.cup");
        ParserResult result = parser.read(source, parser.getNavigationFormatRegistry().
                getReadFormatsPreferredByExtension(getExtension(source.getName())));
        assertNotNull(result);
        assertInstanceOf(SeeYouWaypointFormat.class, result.getFormat());

        List<BaseRoute<?, ?>> routes = result.getAllRoutes();
        assertEquals(1, routes.size());
        BaseRoute<?, ?> route = result.getTheRoute();
        assertEquals(Waypoints, route.getCharacteristics());
        assertEquals(2, route.getPositionCount());
    }
}
