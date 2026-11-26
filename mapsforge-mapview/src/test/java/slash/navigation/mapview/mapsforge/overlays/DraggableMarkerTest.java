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
package slash.navigation.mapview.mapsforge.overlays;

import org.junit.jupiter.api.Test;
import org.mapsforge.core.graphics.Bitmap;
import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.Point;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;

public class DraggableMarkerTest {

    @Test
    public void onTapWithoutViewPositionIsNoHit() {
        Bitmap bitmap = mock(Bitmap.class);
        DraggableMarker marker = new DraggableMarker(null, null, new LatLong(10.0, 20.0), bitmap, 0, 0);

        assertFalse(marker.onTap(new LatLong(10.0, 20.0), null, new Point(100, 200)));
    }

    @Test
    public void onTapWithoutBitmapIsNoHit() {
        DraggableMarker marker = new DraggableMarker(null, null, new LatLong(10.0, 20.0), null, 0, 0);

        assertFalse(marker.onTap(new LatLong(10.0, 20.0), new Point(100, 200), new Point(100, 200)));
    }
}
