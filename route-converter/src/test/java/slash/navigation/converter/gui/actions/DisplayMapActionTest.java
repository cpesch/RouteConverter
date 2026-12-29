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
package slash.navigation.converter.gui.actions;

import org.junit.jupiter.api.Test;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;

import javax.swing.*;
import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.converter.gui.actions.DisplayMapAction.getSelectedMaps;
import static slash.navigation.converter.gui.actions.DisplayMapAction.toDisplayedMap;

public class DisplayMapActionTest {
    private final LocalMap austria = map("mapsforge5", "austria.map");
    private final LocalMap germany = map("mapsforge5", "germany.map");
    private final LocalMap alps = map("openandromaps", "alps.map");

    private static LocalMap map(String provider, String name) {
        String description = provider + "/" + name;
        return new MapsforgeFileMap(description, "file:/" + description, new File(description), provider, null);
    }

    @Test
    public void displaysASingleMapItself() {
        assertSame(germany, toDisplayedMap(List.of(germany)));
    }

    @Test
    public void displaysSeveralMapsAsMapSet() {
        LocalMap map = toDisplayedMap(List.of(germany, austria));
        assertEquals(List.of(austria, germany), assertInstanceOf(MapsforgeMapSet.class, map).getMaps());
    }

    @Test
    public void displaysTheFirstOfMapsThatDoNotFitTogether() {
        assertSame(germany, toDisplayedMap(List.of(germany, alps)));
    }

    @Test
    public void returnsTheSelectedMapsOfASortedTable() {
        ItemTableModel<LocalMap> model = new ItemTableModel<>(1);
        model.setItems(List.of(austria, germany, alps));
        JTable table = new JTable(model);
        assertTrue(getSelectedMaps(table).isEmpty());

        table.setAutoCreateRowSorter(true);
        table.getRowSorter().setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.DESCENDING)));
        table.setRowSelectionInterval(0, 1);
        assertEquals(List.of(alps, germany), getSelectedMaps(table));
    }
}
