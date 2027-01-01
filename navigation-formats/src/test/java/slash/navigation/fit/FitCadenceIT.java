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

import org.junit.jupiter.api.Test;
import slash.navigation.base.*;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gpx.GpxRoute;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static slash.navigation.base.ReadIT.UNRECOGNIZED_PATH;

public class FitCadenceIT {
    private static List<Short> cadences(List<? extends BaseRoute<?, ?>> routes) {
        return routes.stream()
                .flatMap(route -> route.getPositions().stream())
                .map(position -> ((ExtendedSensorNavigationPosition) position).getCadence())
                .toList();
    }

    @Test
    public void cadenceOfARecordingIsKeptWhenConvertingToGpx() throws IOException {
        File file = new File(UNRECOGNIZED_PATH, "649-2017-06-10-13-12-25.fit");
        assumeTrue(file.exists(), "Sample file not found: " + file.getAbsolutePath());

        ParserResult source = new NavigationFormatParser(new NavigationFormatRegistry())
                .read(file, List.of(new FitFormat()));
        assertTrue(source.isSuccessful());
        List<Short> expected = cadences(source.getAllRoutes());
        assertEquals(2802, expected.stream().filter(Objects::nonNull).count());

        Gpx11Format format = new Gpx11Format();
        GpxRoute route = NavigationFormatConverter.asFormat(source.getTheRoute(), format);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        format.write(route, out, 0, route.getPositionCount());

        ParserContext<GpxRoute> context = new ParserContextImpl<>(null, null);
        format.read(new ByteArrayInputStream(out.toByteArray()), context);
        // a single list is written as waypoints, route and track
        List<GpxRoute> tracks = context.getRoutes().stream()
                .filter(written -> written.getCharacteristics() == RouteCharacteristics.Track)
                .toList();
        assertEquals(expected, cadences(tracks));
    }
}
