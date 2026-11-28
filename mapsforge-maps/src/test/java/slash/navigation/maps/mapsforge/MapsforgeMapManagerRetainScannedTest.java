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
package slash.navigation.maps.mapsforge;

import org.junit.jupiter.api.Test;
import slash.navigation.maps.item.Item;
import slash.navigation.maps.item.ItemTableModel;

import java.util.List;

import static java.util.Collections.emptyList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static slash.navigation.maps.mapsforge.MapsforgeMapManager.retainScanned;

public class MapsforgeMapManagerRetainScannedTest {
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
    public void aNormalScanDropsEntriesThatLeftTheCatalog() {
        // a map or theme renamed or removed on the server must not stay listed until the next start
        ItemTableModel<TestItem> model = modelOf("TOTM_2026_01_10_721d342.zip", "Tiramisu_4_4.zip");

        retainScanned(model, List.of(new TestItem("TOTM_2026_01_10.zip"), new TestItem("Tiramisu_4_4.zip")));

        assertEquals(List.of("Tiramisu_4_4.zip"), descriptions(model));
    }

    @Test
    public void anEmptyScanKeepsTheList() {
        // an empty scan means the catalog could not be loaded, not that every entry left it
        ItemTableModel<TestItem> model = modelOf("TOTM_2026_01_10.zip", "Tiramisu_4_4.zip");

        retainScanned(model, emptyList());

        assertEquals(List.of("TOTM_2026_01_10.zip", "Tiramisu_4_4.zip"), descriptions(model));
    }
}
