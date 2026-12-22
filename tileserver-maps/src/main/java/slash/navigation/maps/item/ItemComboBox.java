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

import javax.swing.*;
import javax.swing.plaf.UIResource;
import java.awt.*;

import static java.lang.Math.max;

/**
 * A combobox for {@link Item}s that opens a popup that is wide enough to display every entry as its
 * renderer shows it, including what the renderer adds to the description.
 *
 * Taken from http://www.jroller.com/santhosh/entry/make_jcombobox_popup_wide_enough
 * Got this workaround from http://bugs.sun.com/bugdatabase/view_bug.do?bug_id=4618607
 *
 * @author ds10git
 */

public class ItemComboBox<E extends Item> extends JComboBox<E> {
    private static final int SCROLLBAR_WIDTH = 30;
    private boolean layingOut = false;
    // no initializers: both are used while the super constructor runs
    private JList<E> measureList;
    private ListCellRenderer<? super E> itemRenderer;

    public void setRenderer(ListCellRenderer<? super E> renderer) {
        // the look and feel replaces its own renderers, leave them alone
        if (renderer == null || renderer instanceof UIResource) {
            itemRenderer = null;
            super.setRenderer(renderer);
        } else {
            itemRenderer = renderer;
            super.setRenderer(new PopupWideRenderer(renderer));
        }
    }

    public void doLayout() {
        try {
            layingOut = true;
            super.doLayout();
        } finally {
            layingOut = false;
        }
    }

    public Dimension getSize() {
        Dimension size = super.getSize();

        if (!layingOut) {
            if (itemRenderer != null) {
                if (measureList == null)
                    measureList = new JList<>();
                measureList.setFont(getFont());
                size.width = max(size.width, getWidestWidth(itemRenderer, measureList, getModel()) + SCROLLBAR_WIDTH);
            }
            size.width = max(size.width, getPreferredSize().width);
        }

        return size;
    }

    private static <T> int getWidestWidth(ListCellRenderer<? super T> renderer, JList<? extends T> list, ListModel<? extends T> model) {
        int result = 0;
        for (int i = 0; i < model.getSize(); i++) {
            Component component = renderer.getListCellRendererComponent(list, model.getElementAt(i), i, false, false);
            component.setPreferredSize(null);
            result = max(result, component.getPreferredSize().width);
        }
        return result;
    }

    /**
     * Gives every row of the popup the width of the widest one: the macOS look and feel ignores the size of
     * the combobox and makes the popup as wide as the first few rows that are visible without scrolling,
     * with the scrollbar covering the end of the text.
     */
    private class PopupWideRenderer implements ListCellRenderer<E> {
        private final ListCellRenderer<? super E> renderer;
        private int widestWidth;

        private PopupWideRenderer(ListCellRenderer<? super E> renderer) {
            this.renderer = renderer;
        }

        public Component getListCellRendererComponent(JList<? extends E> list, E value, int index, boolean isSelected, boolean cellHasFocus) {
            // measuring and painting go through the rows in order, so measure all once at the first
            if (index == 0)
                widestWidth = getWidestWidth(renderer, list, list.getModel()) +
                        (list.getModel().getSize() > getMaximumRowCount() ? SCROLLBAR_WIDTH : 0);

            Component component = renderer.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            component.setPreferredSize(null);
            // the index is -1 for the selected item in the combobox itself
            if (index >= 0) {
                Dimension size = component.getPreferredSize();
                component.setPreferredSize(new Dimension(max(size.width, widestWidth), size.height));
            }
            return component;
        }
    }
}
