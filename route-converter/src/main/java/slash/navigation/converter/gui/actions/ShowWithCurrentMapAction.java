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

import slash.navigation.converter.gui.BaseRouteConverter;
import slash.navigation.gui.Application;
import slash.navigation.gui.actions.FrameAction;
import slash.navigation.gui.notifications.NotificationManager;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.MapCombination;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static java.text.MessageFormat.format;
import static slash.navigation.gui.helpers.DialogStrings.asDialogString;
import static slash.navigation.maps.mapsforge.MapCombination.POSSIBLE;
import static slash.navigation.maps.mapsforge.impl.MapsforgeMapSet.getMapsforgeFileMaps;

/**
 * Displays maps that have just been downloaded together with the map that was displayed then.
 *
 * @author Christian Pesch
 */

public class ShowWithCurrentMapAction extends FrameAction {
    // a download can take minutes: long enough to notice the offer when coming back to the window
    private static final int OFFER_DISPLAY_TIMEOUT = 30 * 1000;

    private final MapsforgeMapManager mapManager;
    private final MapsforgeMapSet mapSet;

    ShowWithCurrentMapAction(MapsforgeMapManager mapManager, MapsforgeMapSet mapSet) {
        this.mapManager = mapManager;
        this.mapSet = mapSet;
    }

    private static NotificationManager getNotificationManager() {
        return Application.getInstance().getContext().getNotificationManager();
    }

    public void run() {
        mapManager.getDisplayedMapModel().setItem(mapSet);
        getNotificationManager().showNotification(format(BaseRouteConverter.getBundle().getString("map-displayed"), mapSet.description()),
                Application.getInstance().getContext().getActionManager().get("show-maps"));
    }

    /**
     * Offers to show new maps with the displayed one, if they can be displayed together.
     *
     * @param before the offline maps before the download
     */
    static void offer(MapsforgeMapManager mapManager, List<LocalMap> before) {
        LocalMap displayed = mapManager.getDisplayedMapModel().getItem();
        List<MapsforgeFileMap> added = getAddedMaps(displayed, before, mapManager.getAvailableOfflineMapsModel().getItems());
        MapsforgeMapSet mapSet = combine(displayed, added);
        if (mapSet == null)
            return;

        String names = asDialogString(added.stream().map(LocalMap::description).toList()).replace("\n", "<br>");
        getNotificationManager().showImportantNotification(
                format(BaseRouteConverter.getBundle().getString("show-with-current-map"), names),
                new ShowWithCurrentMapAction(mapManager, mapSet), OFFER_DISPLAY_TIMEOUT);
    }

    /**
     * @return the maps that are new or whose file has changed, since a scan keeps the objects of all others,
     * from the folder of the displayed map and not displayed yet
     */
    static List<MapsforgeFileMap> getAddedMaps(LocalMap displayed, List<LocalMap> before, List<LocalMap> after) {
        List<MapsforgeFileMap> current = getMapsforgeFileMaps(displayed);
        if (current.isEmpty())
            return List.of();
        String provider = current.get(0).getProvider();
        return after.stream()
                .filter(map -> before.stream().noneMatch(existing -> existing == map))
                .flatMap(map -> getMapsforgeFileMaps(map).stream())
                .filter(map -> Objects.equals(provider, map.getProvider()))
                .filter(map -> current.stream().noneMatch(shown -> shown.getUrl().equals(map.getUrl())))
                .toList();
    }

    /**
     * @return the displayed and the added maps, or null if nothing is added or they cannot be displayed together
     */
    static MapsforgeMapSet combine(LocalMap displayed, List<MapsforgeFileMap> added) {
        if (added.isEmpty())
            return null;
        List<MapsforgeFileMap> maps = new ArrayList<>(getMapsforgeFileMaps(displayed));
        maps.addAll(added);
        return MapCombination.of(maps) == POSSIBLE ? MapsforgeMapSet.of(maps) : null;
    }
}
