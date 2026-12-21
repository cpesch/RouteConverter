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

import slash.common.helpers.APIKeyRegistry;
import slash.navigation.gui.Application;
import slash.navigation.gui.actions.FrameAction;
import slash.navigation.gui.models.BooleanModel;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.tileserver.TileServer;

import javax.swing.*;

import static slash.navigation.maps.tileserver.ApiKeyResolver.KeyState.MISSING;
import static slash.navigation.maps.tileserver.ApiKeyResolver.keyState;
import static slash.navigation.maps.tileserver.ApiKeyResolver.providerId;

/**
 * {@link Action} that toggles a {@link BooleanModel}.
 *
 * @author Christian Pesch
 */

public class ToggleOverlayAction extends FrameAction {
    private final ItemTableModel<TileServer> appliedOverlaysModel;
    private final TileServer tileServer;

    public ToggleOverlayAction(ItemTableModel<TileServer> appliedOverlaysModel, TileServer tileServer) {
        this.tileServer = tileServer;
        this.appliedOverlaysModel = appliedOverlaysModel;
    }

    public void run() {
        if(appliedOverlaysModel.contains(tileServer))
            appliedOverlaysModel.removeItem(tileServer);
        else if (keyState(tileServer, APIKeyRegistry.getInstance()::peekAPIKey) == MISSING) {
            // the menu item checked itself on the click; the overlay isn't applied
            if (getEvent() != null && getEvent().getSource() instanceof AbstractButton button)
                button.setSelected(false);
            APIKeyRegistry.getInstance().setPendingProviderFocus(providerId(tileServer));
            Application.getInstance().getContext().getActionManager().run("show-options");
        } else
            appliedOverlaysModel.addOrUpdateItem(tileServer);
    }
}
