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
import slash.navigation.gui.actions.DialogAction;
import slash.navigation.maps.mapsforge.LocalTheme;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;

import static java.text.MessageFormat.format;
import static javax.swing.JOptionPane.*;
import static javax.swing.SwingUtilities.invokeLater;
import static slash.navigation.gui.helpers.DialogStrings.asDialogString;
import static slash.navigation.gui.helpers.WindowHelper.showConfirm;
import static slash.navigation.gui.helpers.WindowHelper.showError;

/**
 * {@link Action} that deletes {@link LocalTheme}s.
 *
 * @author Christian Pesch
 */

public class DeleteThemesAction extends DialogAction {
    private final JTable table;
    private final MapsforgeMapManager mapManager;

    public DeleteThemesAction(JDialog dialog, JTable table, MapsforgeMapManager mapManager) {
        super(dialog);
        this.table = table;
        this.mapManager = mapManager;
    }

    private List<LocalTheme> getSelectedThemes() {
        List<LocalTheme> result = new ArrayList<>();
        for (int selectedRow : table.getSelectedRows())
            result.add(mapManager.getAvailableThemesModel().getItem(table.convertRowIndexToModel(selectedRow)));
        return result;
    }

    private static boolean areDeletable(List<LocalTheme> themes) {
        return !themes.isEmpty() && themes.stream().allMatch(MapsforgeMapManager::isDeletable);
    }

    public void updateEnabled() {
        setEnabled(areDeletable(getSelectedThemes()));
    }

    public void run() {
        List<LocalTheme> selectedThemes = getSelectedThemes();
        if (!areDeletable(selectedThemes))
            return;

        List<String> themeNames = selectedThemes.stream().map(LocalTheme::description).toList();
        int confirm = showConfirm(getDialog(), format(BaseRouteConverter.getBundle().getString("confirm-delete-themes"), asDialogString(themeNames)),
                getDialog().getTitle(), YES_NO_OPTION);
        if (confirm != YES_OPTION)
            return;

        try {
            mapManager.deleteThemes(selectedThemes);
        } catch (Exception e) {
            invokeLater(() ->
                    showError(getDialog(), format(BaseRouteConverter.getBundle().getString("cannot-delete-themes"), e), getDialog().getTitle()));
        }
    }
}
