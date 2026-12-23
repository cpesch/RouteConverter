/*
    This file is part of BaseRouteConverter.

    BaseRouteConverter is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    BaseRouteConverter is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with BaseRouteConverter; if not, write to the Free Software
    Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA  02110-1301  USA

    Copyright (C) 2007 Christian Pesch. All Rights Reserved.
*/
package slash.navigation.converter.gui.panels;

import slash.navigation.base.BaseRoute;

import javax.swing.*;

/**
 * Shows the position lists. A {@link JComboBox} takes equal items for the same one: of position
 * lists with the same content it marks and selects the first, so the others could not be chosen.
 *
 * @author Christian Pesch
 */

class PositionListComboBox extends JComboBox<BaseRoute<?, ?>> {
    private int indexOfSame(Object item) {
        ComboBoxModel<BaseRoute<?, ?>> model = getModel();
        for (int i = 0; i < model.getSize(); i++) {
            if (model.getElementAt(i) == item)
                return i;
        }
        return -1;
    }

    public int getSelectedIndex() {
        int index = indexOfSame(getModel().getSelectedItem());
        return index != -1 ? index : super.getSelectedIndex();
    }

    public void setSelectedItem(Object item) {
        // JComboBox does the right thing unless it takes the item for the selected one or for one before it
        if (item == null || item == getModel().getSelectedItem() || indexOfSame(item) == -1) {
            super.setSelectedItem(item);
            return;
        }

        boolean equalToSelected = item.equals(selectedItemReminder);
        getModel().setSelectedItem(item);
        // on the change of the model JComboBox tells its listeners, except if both items are equal
        if (equalToSelected) {
            selectedItemChanged();
            fireActionEvent();
        }
    }
}
