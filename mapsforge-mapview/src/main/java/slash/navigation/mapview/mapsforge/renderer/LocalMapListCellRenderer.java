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
package slash.navigation.mapview.mapsforge.renderer;

import slash.navigation.gui.Application;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.maps.tileserver.ApiKeyResolver.KeyState;

import javax.swing.*;
import java.awt.*;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

import static slash.navigation.maps.tileserver.ApiKeyResolver.KeyState.MISSING;
import static slash.navigation.maps.tileserver.ApiKeyResolver.KeyState.NOT_KEYED;

/**
 * Renders the {@link LocalMap} labels of the map and theme selector combo box.
 *
 * @author Christian Pesch
 */

public class LocalMapListCellRenderer extends DefaultListCellRenderer {
    public static final LocalMap SEPARATOR_TO_DOWNLOAD_MAP = new MapsforgeFileMap(null, null, null, null, null);
    public static final LocalMap DOWNLOAD_MAP = new MapsforgeFileMap(null, null, null, null, null);
    private static final JSeparator SEPARATOR = new JSeparator();

    public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
        if (SEPARATOR_TO_DOWNLOAD_MAP.equals(value))
            return SEPARATOR;

        LocalMap map = (LocalMap) value;
        String text = "?";
        String tooltip = "";
        KeyState keyState = NOT_KEYED;
        if (DOWNLOAD_MAP.equals(value)) {
            text = Application.getInstance().getContext().getBundle().getString("download-map-text");
            tooltip = Application.getInstance().getContext().getBundle().getString("download-map-tooltip");
        } else if (map != null) {
            text = map.description();
            if (map.getType().isDownload()) {
                keyState = map instanceof TileDownloadMap downloadMap ? downloadMap.getKeyState() : NOT_KEYED;
                String suffix = keyStateSuffix(keyState, Application.getInstance().getContext().getBundle());
                text = text + (suffix.isEmpty() ? " (" + Application.getInstance().getContext().getBundle().getString("online") + ")" : suffix);
            }
            tooltip = map instanceof MapsforgeMapSet mapSet ? createToolTip(mapSet) : map.getUrl();
        }

        JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
        label.setText(text);
        label.setToolTipText(tooltip);
        if (keyState == MISSING && !isSelected) {
            Color disabled = UIManager.getColor("Label.disabledForeground");
            if (disabled != null)
                label.setForeground(disabled);
        }
        return label;
    }

    // visible for testing
    static String createToolTip(MapsforgeMapSet mapSet) {
        return mapSet.getMaps().stream().map(LocalMap::description).collect(Collectors.joining("<br>", "<html>", ""));
    }

    /**
     * @return " (needs key)" or " (watermark)" for a tile server without a key, else an empty string
     */
    public static String keyStateSuffix(KeyState keyState, ResourceBundle bundle) {
        return switch (keyState) {
            case MISSING -> " (" + bundle.getString("needs-key") + ")";
            case WATERMARK -> " (" + bundle.getString("watermark") + ")";
            default -> "";
        };
    }
}
