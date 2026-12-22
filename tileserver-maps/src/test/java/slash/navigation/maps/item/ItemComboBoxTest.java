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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ItemComboBoxTest {
    private static final String LONGEST = "The longest description of all entries in this list";
    private static final String MARKER = " (marker added by the renderer)";

    private record TestItem(String description) implements Item {
        public String getUrl() {
            return description;
        }
    }

    private static class MarkingRenderer extends DefaultListCellRenderer {
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
            String text = value != null ? ((TestItem) value).description() + MARKER : "";
            return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
        }
    }

    private final JList<TestItem> list = new JList<>();
    private ItemComboBox<TestItem> comboBox;

    @BeforeEach
    public void setUp() {
        comboBox = new ItemComboBox<>();
        comboBox.setModel(new DefaultComboBoxModel<>(new TestItem[]{new TestItem("A"), new TestItem("B"), new TestItem(LONGEST)}));
        comboBox.setRenderer(new MarkingRenderer());
        list.setModel(comboBox.getModel());
        list.setFont(comboBox.getFont());
    }

    private int widthOfLongest() {
        return new MarkingRenderer().getListCellRendererComponent(list, new TestItem(LONGEST), 2, false, false).getPreferredSize().width;
    }

    private Dimension rendererSize(int index) {
        return comboBox.getRenderer().getListCellRendererComponent(list, comboBox.getItemAt(Math.max(index, 0)), index, false, false).getPreferredSize();
    }

    @Test
    public void everyRowOfThePopupIsAsWideAsTheWidestEntryWithItsMarker() {
        int expected = widthOfLongest();
        assertEquals(expected, rendererSize(0).width);
        assertEquals(expected, rendererSize(1).width);
        assertEquals(expected, rendererSize(2).width);
    }

    @Test
    public void rowsLeaveRoomForTheScrollbar() {
        comboBox.setMaximumRowCount(2);
        assertTrue(rendererSize(0).width > widthOfLongest());
    }

    @Test
    public void selectedItemInTheComboBoxKeepsItsOwnWidth() {
        rendererSize(0);
        assertTrue(rendererSize(-1).width < widthOfLongest());
    }

    @Test
    public void sizeForThePopupIncludesTheMarker() {
        assertTrue(comboBox.getSize().width > widthOfLongest());
    }
}
