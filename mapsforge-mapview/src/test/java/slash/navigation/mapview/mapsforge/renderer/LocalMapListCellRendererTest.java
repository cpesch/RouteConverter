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
package slash.navigation.mapview.mapsforge.renderer;

import org.junit.jupiter.api.Test;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static slash.navigation.mapview.mapsforge.renderer.LocalMapListCellRenderer.createToolTip;

public class LocalMapListCellRendererTest {
    @Test
    public void toolTipListsTheMapsOfAMapSet() {
        MapsforgeMapSet mapSet = MapsforgeMapSet.of(List.of(
                new MapsforgeFileMap("mapsforge5/germany.map", "file:/germany.map", null, "mapsforge5", null),
                new MapsforgeFileMap("mapsforge5/austria.map", "file:/austria.map", null, "mapsforge5", null)));

        assertEquals("austria.map + 1", mapSet.description());
        assertEquals("<html>mapsforge5/austria.map<br>mapsforge5/germany.map", createToolTip(mapSet));
    }
}
