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
package slash.navigation.converter.gui.panels;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.navigation.base.BaseRoute;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gpx.GpxRoute;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;

import static java.awt.event.ItemEvent.SELECTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static slash.navigation.base.RouteCharacteristics.Waypoints;

public class PositionListComboBoxTest {
    private final PositionListComboBox comboBox = new PositionListComboBox();
    private final BaseRoute<?, ?> first = createRoute();
    private final BaseRoute<?, ?> second = createRoute();
    private final BaseRoute<?, ?> other = createRoute();
    private final List<Object> selected = new ArrayList<>();
    private int actions;

    // new GpxRoute(format) puts the current time into the description, so two of them may differ
    private static BaseRoute<?, ?> createRoute() {
        return new GpxRoute(new Gpx11Format(), Waypoints, "name", null, new ArrayList<>());
    }

    @BeforeEach
    public void setUp() {
        other.setName("other");
        DefaultComboBoxModel<BaseRoute<?, ?>> model = new DefaultComboBoxModel<>() {
            // like FormatAndRoutesModelImpl, DefaultComboBoxModel ignores an equal item
            private Object selectedItem;

            public Object getSelectedItem() {
                return selectedItem;
            }

            public void setSelectedItem(Object item) {
                if (selectedItem != item) {
                    selectedItem = item;
                    fireContentsChanged(this, -1, -1);
                }
            }
        };
        model.addElement(first);
        model.addElement(second);
        model.addElement(other);
        model.setSelectedItem(first);
        comboBox.setModel(model);
        comboBox.addItemListener(e -> {
            if (e.getStateChange() == SELECTED)
                selected.add(e.getItem());
        });
        comboBox.addActionListener(e -> actions++);
        assertEquals(first, second);
    }

    private void assertSelected(int index, BaseRoute<?, ?> route, int events) {
        assertSame(route, comboBox.getSelectedItem());
        assertEquals(index, comboBox.getSelectedIndex());
        assertEquals(events, selected.size());
        assertSame(route, selected.get(events - 1));
        assertEquals(events, actions);
    }

    @Test
    public void selectsEqualPositionListsOneByOne() {
        comboBox.setSelectedIndex(1);
        assertSelected(1, second, 1);

        comboBox.setSelectedIndex(2);
        assertSelected(2, other, 2);

        comboBox.setSelectedIndex(1);
        assertSelected(1, second, 3);

        comboBox.setSelectedIndex(0);
        assertSelected(0, first, 4);
    }

    @Test
    public void marksThePositionListSelectedElsewhere() {
        comboBox.getModel().setSelectedItem(second);
        assertEquals(1, comboBox.getSelectedIndex());

        comboBox.setSelectedIndex(0);
        assertSame(first, comboBox.getSelectedItem());
    }
}
