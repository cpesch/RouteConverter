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

package slash.navigation.converter.gui.actions;

import slash.navigation.converter.gui.BaseRouteConverter;
import slash.navigation.gui.Application;
import slash.navigation.gui.actions.DialogAction;
import slash.navigation.gui.notifications.NotificationManager;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.MapCombination;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;

import javax.swing.*;
import java.util.Arrays;
import java.util.List;

import static java.text.MessageFormat.format;
import static slash.navigation.maps.mapsforge.MapCombination.POSSIBLE;
import static slash.navigation.maps.mapsforge.impl.MapsforgeMapSet.getMapsforgeFileMaps;

/**
 * {@link Action} that displays the selected {@link LocalMap} from the {@link MapsforgeMapManager}
 * or several selected ones together as one {@link MapsforgeMapSet}.
 *
 * @author Christian Pesch
 */

public class DisplayMapAction extends DialogAction {
    private final JTable table;
    private final MapsforgeMapManager mapManager;

    public DisplayMapAction(JDialog dialog, JTable table, MapsforgeMapManager mapManager) {
        super(dialog);
        this.table = table;
        this.mapManager = mapManager;
    }

    private Action getAction() {
        return Application.getInstance().getContext().getActionManager().get("show-maps");
    }

    private NotificationManager getNotificationManager() {
        return Application.getInstance().getContext().getNotificationManager();
    }

    public static List<LocalMap> getSelectedMaps(JTable table) {
        return Arrays.stream(table.getSelectedRows())
                .mapToObj(row -> (LocalMap) table.getModel().getValueAt(table.convertRowIndexToModel(row), 0))
                .toList();
    }

    public static LocalMap toDisplayedMap(List<LocalMap> maps) {
        List<MapsforgeFileMap> fileMaps = maps.stream().flatMap(map -> getMapsforgeFileMaps(map).stream()).toList();
        return fileMaps.size() > 1 && MapCombination.of(maps) == POSSIBLE ? MapsforgeMapSet.of(fileMaps) : maps.get(0);
    }

    public void run() {
        List<LocalMap> maps = getSelectedMaps(table);
        if (maps.isEmpty())
            return;
        LocalMap map = toDisplayedMap(maps);
        mapManager.getDisplayedMapModel().setItem(map);
        getNotificationManager().showNotification(format(BaseRouteConverter.getBundle().getString("map-displayed"), map.description()), getAction());
    }
}
