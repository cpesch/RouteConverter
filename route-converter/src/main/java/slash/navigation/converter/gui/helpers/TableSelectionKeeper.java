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
package slash.navigation.converter.gui.helpers;

import javax.swing.*;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static javax.swing.SwingUtilities.invokeLater;
import static slash.navigation.gui.helpers.JTableHelper.isFirstToLastRow;

/**
 * Keeps the selected rows of a {@link JTable} when all rows of its model are replaced, which clears the selection.
 *
 * @author Christian Pesch
 */

public class TableSelectionKeeper {
    private final JTable table;
    private final Function<Object, Object> toKey;
    private final TableModelListener modelListener = this::tableChanged;
    private List<Object> selectedKeys = List.of();
    private boolean restoring;

    /**
     * @param toKey returns what identifies the value in the first column of a row before and after the replacement
     */
    public TableSelectionKeeper(JTable table, Function<Object, Object> toKey) {
        this.table = table;
        this.toKey = toKey;
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                selectedKeys = getSelectedKeys();
        });
        // is called before the table, which was added to the model earlier, clears the selection
        table.getModel().addTableModelListener(modelListener);
    }

    /**
     * @return true while the selection is restored, i.e. not changed by the user
     */
    public boolean isRestoring() {
        return restoring;
    }

    public void dispose() {
        table.getModel().removeTableModelListener(modelListener);
    }

    private Object getKey(int row) {
        return toKey.apply(table.getValueAt(row, 0));
    }

    private List<Object> getSelectedKeys() {
        // while rows are removed the selection could still contain them
        return IntStream.of(table.getSelectedRows()).filter(row -> row < table.getRowCount()).mapToObj(this::getKey).toList();
    }

    private void tableChanged(TableModelEvent e) {
        if (!isFirstToLastRow(e) || selectedKeys.isEmpty())
            return;
        Set<Object> keys = selectedKeys.stream().collect(Collectors.toSet());
        invokeLater(() -> restore(keys));
    }

    private void restore(Set<Object> keys) {
        // don't replace what the user has selected in the meantime
        if (table.getSelectedRowCount() > 0)
            return;
        ListSelectionModel selection = table.getSelectionModel();
        restoring = true;
        try {
            selection.setValueIsAdjusting(true);
            for (int row = 0; row < table.getRowCount(); row++) {
                if (keys.contains(getKey(row)))
                    selection.addSelectionInterval(row, row);
            }
            selection.setValueIsAdjusting(false);
        } finally {
            restoring = false;
        }
    }
}
