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
package slash.navigation.maps.item;

import org.junit.jupiter.api.Test;

import javax.swing.event.TableModelEvent;
import java.util.ArrayList;
import java.util.List;

import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class ItemTableModelRetainTest {
    private record TestItem(String description) implements Item {
        public String getUrl() {
            return description;
        }
    }

    private static ItemTableModel<TestItem> modelOf(String... descriptions) {
        ItemTableModel<TestItem> model = new ItemTableModel<>(1);
        for (String description : descriptions)
            model.addOrUpdateItem(new TestItem(description));
        return model;
    }

    private static List<String> descriptions(ItemTableModel<TestItem> model) {
        return model.getItems().stream().map(TestItem::description).toList();
    }

    @Test
    public void testRemovesItemsThatLeftTheCatalog() {
        // a theme renamed on the server: the old name must disappear from the list
        ItemTableModel<TestItem> model = modelOf("GPXSee_16_18.zip", "TOTM_2026_01_10_721d342.zip", "Tiramisu_4_4.zip");
        model.addOrUpdateItem(new TestItem("TOTM_2026_01_10.zip"));
        List<int[]> deleted = new ArrayList<>();
        model.addTableModelListener(event -> {
            if (event.getType() == TableModelEvent.DELETE)
                deleted.add(new int[]{event.getFirstRow(), event.getLastRow()});
        });

        model.retainItems(asList(new TestItem("GPXSee_16_18.zip"), new TestItem("TOTM_2026_01_10.zip"),
                new TestItem("Tiramisu_4_4.zip")));

        assertEquals(asList("GPXSee_16_18.zip", "Tiramisu_4_4.zip", "TOTM_2026_01_10.zip"), descriptions(model));
        assertEquals(1, deleted.size());
        assertEquals(1, deleted.get(0)[0]);
        assertEquals(1, deleted.get(0)[1]);
    }

    @Test
    public void testKeepsEverythingStillListed() {
        ItemTableModel<TestItem> model = modelOf("a", "b");
        model.retainItems(asList(new TestItem("b"), new TestItem("a"), new TestItem("c")));
        assertEquals(asList("a", "b"), descriptions(model));
    }

    @Test
    public void testEmptyKeepRemovesAll() {
        ItemTableModel<TestItem> model = modelOf("a", "b", "c");
        model.retainItems(emptyList());
        assertEquals(emptyList(), descriptions(model));
    }
}
