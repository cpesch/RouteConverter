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

import static org.junit.jupiter.api.Assertions.assertEquals;

public class JoinedItemTableModelTest {
    private record TestItem(String description) implements Item {
        public String getUrl() {
            return description;
        }
    }

    @Test
    public void shiftsTheRowsOfTheSecondModel() {
        ItemTableModel<TestItem> first = new ItemTableModel<>(1);
        ItemTableModel<TestItem> second = new ItemTableModel<>(1);
        first.addOrUpdateItem(new TestItem("a"));
        List<TableModelEvent> events = new ArrayList<>();
        new JoinedItemTableModel<TestItem>(first, second).addTableModelListener(events::add);

        second.addOrUpdateItem(new TestItem("b"));
        second.setItems(List.of(new TestItem("c"), new TestItem("d")));

        assertEquals(2, events.size());
        assertEquals(1, events.get(0).getFirstRow());
        assertEquals(1, events.get(0).getLastRow());
        // all rows: adding the rows of the first model to this value would overflow
        assertEquals(Integer.MAX_VALUE, events.get(1).getLastRow());
    }
}
