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
package slash.navigation.converter.gui.helpers;

import slash.common.helpers.APIKeyRegistry;
import slash.navigation.converter.gui.actions.ToggleOverlayAction;
import slash.navigation.gui.Application;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.tileserver.TileServer;

import javax.swing.*;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.event.TableModelEvent;
import java.util.List;

import static slash.navigation.maps.tileserver.ApiKeyResolver.keyState;
import static slash.navigation.mapview.mapsforge.renderer.LocalMapListCellRenderer.keyStateSuffix;

/**
 * Creates a {@link JMenu} for {@link TileServer overlays}.
 *
 * @author Christian Pesch
 */

public class OverlaysMenu {
    private final JMenu menu;
    private final ItemTableModel<TileServer> availableOverlaysModel;
    private final ItemTableModel<TileServer> appliedOverlaysModel;

    public OverlaysMenu(JMenu menu, ItemTableModel<TileServer> availableOverlaysModel, ItemTableModel<TileServer> appliedOverlaysModel) {
        this.menu = menu;
        this.availableOverlaysModel = availableOverlaysModel;
        this.appliedOverlaysModel = appliedOverlaysModel;

        availableOverlaysModel.addTableModelListener(e -> {
            if (e.getType() != TableModelEvent.INSERT)
                return;
            addMenuEntry(e.getFirstRow());
        });

        appliedOverlaysModel.addTableModelListener(e -> enableMenuEntries());

        // a key entered in the options since the last time shows when the menu opens
        menu.addMenuListener(new MenuListener() {
            public void menuSelected(MenuEvent e) {
                updateMenuTexts();
            }

            public void menuDeselected(MenuEvent e) {
            }

            public void menuCanceled(MenuEvent e) {
            }
        });
    }

    static String getMenuText(TileServer tileServer) {
        return tileServer.id() + keyStateSuffix(keyState(tileServer, APIKeyRegistry.getInstance()::peekAPIKey),
                Application.getInstance().getContext().getBundle());
    }

    private void updateMenuTexts() {
        List<TileServer> tileServers = availableOverlaysModel.getItems();
        for (int i = 0; i < tileServers.size() && i < menu.getItemCount(); i++)
            menu.getItem(i).setText(getMenuText(tileServers.get(i)));
    }

    private void addMenuEntry(int row) {
        List<TileServer> tileServers = availableOverlaysModel.getItems();
        TileServer tileServer = tileServers.get(row);

        JCheckBoxMenuItem item = new JCheckBoxMenuItem();
        item.setAction(new ToggleOverlayAction(appliedOverlaysModel, tileServer));
        item.setText(getMenuText(tileServer));
        item.setToolTipText(tileServer.description());
        // the model is sorted: keep the menu entries at the index of their row
        menu.insert(item, row);

        menu.setEnabled(!tileServers.isEmpty());
    }

    private void enableMenuEntries() {
        List<TileServer> tileServers = availableOverlaysModel.getItems();
        for (int i = 0; i < tileServers.size(); i++) {
            TileServer tileServer = tileServers.get(i);
            JCheckBoxMenuItem item = (JCheckBoxMenuItem) menu.getItem(i);
            boolean contains = appliedOverlaysModel.contains(tileServer);
            item.setState(contains);
        }
    }
}
