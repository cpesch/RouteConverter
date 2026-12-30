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

import static java.util.Comparator.comparing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

public class ItemTableModelUpdateTest {
    /**
     * Equal by its url only, like a map of the catalog: the content differs from scan to scan.
     */
    private record TestItem(String getUrl, String description) implements Item {
        public boolean equals(Object o) {
            return o instanceof TestItem that && getUrl.equals(that.getUrl);
        }

        public int hashCode() {
            return getUrl.hashCode();
        }
    }

    private static void assertReplaces(ItemTableModel<TestItem> model) {
        model.addOrUpdateItem(new TestItem("a", "old a"));
        model.addOrUpdateItem(new TestItem("b", "old b"));
        model.addOrUpdateItem(new TestItem("c", "old c"));
        List<TableModelEvent> events = new ArrayList<>();
        model.addTableModelListener(events::add);

        TestItem update = new TestItem("b", "new b");
        model.addOrUpdateItem(update);

        assertEquals(3, model.getRowCount());
        assertSame(update, model.getItem(1));
        assertEquals(1, events.size());
        assertEquals(TableModelEvent.UPDATE, events.get(0).getType());
        assertEquals(1, events.get(0).getFirstRow());
        assertEquals(1, events.get(0).getLastRow());
    }

    @Test
    public void testReplacesAnEqualItemInPlace() {
        assertReplaces(new ItemTableModel<>(1));
    }

    @Test
    public void testReplacesAnEqualItemInPlaceIfSorted() {
        assertReplaces(new ItemTableModel<>(1, comparing(TestItem::getUrl)));
    }
}
