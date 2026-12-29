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

import slash.navigation.common.MapDescriptor;
import slash.navigation.converter.gui.BaseRouteConverter;
import slash.navigation.converter.gui.RouteConverter;
import slash.navigation.converter.gui.helpers.RemoteMapDescriptor;
import slash.navigation.gui.Application;
import slash.navigation.gui.actions.DialogAction;
import slash.navigation.gui.notifications.NotificationManager;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.RemoteMap;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.logging.Logger;

import static java.text.MessageFormat.format;
import static java.util.concurrent.Executors.newCachedThreadPool;
import static java.util.stream.Collectors.toList;
import static javax.swing.SwingUtilities.invokeLater;
import static slash.navigation.gui.helpers.DialogStrings.asDialogString;
import static slash.navigation.gui.helpers.WindowHelper.showError;

/**
 * {@link Action} that downloads {@link RemoteMap}s from the {@link MapsforgeMapManager}.
 *
 * @author Christian Pesch
 */

public class DownloadMapsAction extends DialogAction {
    private static final Logger log = Logger.getLogger(DownloadMapsAction.class.getName());
    private static final ExecutorService executor = newCachedThreadPool();

    private final JTable table;
    private final MapsforgeMapManager mapManager;
    private final JCheckBox checkBoxDownloadRoutingData;
    private final JCheckBox checkBoxDownloadElevationData;
    private final JCheckBox checkBoxDownloadPoiData;
    private final Runnable onDownloadComplete;

    public DownloadMapsAction(JDialog dialog, JTable table, MapsforgeMapManager mapManager,
                              JCheckBox checkBoxDownloadRoutingData, JCheckBox checkBoxDownloadElevationData,
                              JCheckBox checkBoxDownloadPoiData) {
        this(dialog, table, mapManager, checkBoxDownloadRoutingData, checkBoxDownloadElevationData,
                checkBoxDownloadPoiData, null);
    }

    public DownloadMapsAction(JDialog dialog, JTable table, MapsforgeMapManager mapManager,
                              JCheckBox checkBoxDownloadRoutingData, JCheckBox checkBoxDownloadElevationData,
                              JCheckBox checkBoxDownloadPoiData, Runnable onDownloadComplete) {
        super(dialog);
        this.table = table;
        this.mapManager = mapManager;
        this.checkBoxDownloadRoutingData = checkBoxDownloadRoutingData;
        this.checkBoxDownloadElevationData = checkBoxDownloadElevationData;
        this.checkBoxDownloadPoiData = checkBoxDownloadPoiData;
        this.onDownloadComplete = onDownloadComplete;
    }

    private Action getAction() {
        return Application.getInstance().getContext().getActionManager().get("show-downloads");
    }

    private NotificationManager getNotificationManager() {
        return Application.getInstance().getContext().getNotificationManager();
    }

    public void run() {
        final BaseRouteConverter r = BaseRouteConverter.getInstance();

        int[] selectedRows = table.getSelectedRows();
        if (selectedRows.length == 0)
            return;
        final List<RemoteMap> selectedMaps = new ArrayList<>();
        List<String> selectedMapsNames = new ArrayList<>();
        for (int selectedRow : selectedRows) {
            RemoteMap map = mapManager.getDownloadableMapsModel().getItem(table.convertRowIndexToModel(selectedRow));
            selectedMaps.add(map);
            selectedMapsNames.add(map.getUrl());
        }
        getNotificationManager().showNotification(format(BaseRouteConverter.getBundle().getString("download-started"), asDialogString(selectedMapsNames)), getAction());

        List<LocalMap> mapsBeforeDownload = List.copyOf(mapManager.getAvailableOfflineMapsModel().getItems());
        executor.execute(new Runnable() {
            public void run() {
                try {
                    mapManager.queueForDownload(selectedMaps);
                    // before the additional data, which could take much longer than the maps
                    mapManager.scanMaps();
                    // the scan updates the offline maps in the event queue, too
                    invokeLater(() -> ShowWithCurrentMapAction.offer(mapManager, mapsBeforeDownload));

                    List<MapDescriptor> mapDescriptors = selectedMaps.stream()
                            .map(RemoteMapDescriptor::new)
                            .collect(toList());
                    if (checkBoxDownloadRoutingData.isSelected())
                        r.getRoutingServiceFacade().getRoutingService().downloadRoutingData(mapDescriptors);
                    if (checkBoxDownloadElevationData.isSelected())
                        r.getElevationServiceFacade().getElevationService().downloadElevationData(mapDescriptors);
                    if (checkBoxDownloadPoiData.isSelected())
                        ((RouteConverter) r).getMapsforgePoiLookup().downloadPoiData(mapDescriptors);

                    if (onDownloadComplete != null)
                        invokeLater(onDownloadComplete);
                } catch (Exception e) {
                    invokeLater(() -> {
                        log.warning("Could not download maps: " + e);
                        showError(getDialog(), format(BaseRouteConverter.getBundle().getString("scan-error"), e), getDialog().getTitle());
                    });
                }
            }
        });
    }
}
