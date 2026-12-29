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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;

import javax.swing.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static javax.swing.SwingUtilities.invokeAndWait;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static slash.navigation.converter.gui.actions.DisplayMapAction.getSelectedMaps;

public class TableSelectionKeeperTest {
    private final ItemTableModel<LocalMap> model = new ItemTableModel<>(1);
    private final JTable table = new JTable();
    private TableSelectionKeeper keeper;

    private static LocalMap map(String name) {
        return new MapsforgeFileMap(name, "file:/" + name, new File(name), "mapsforge5", null);
    }

    @BeforeEach
    public void setUp() throws Exception {
        invokeAndWait(() -> {
            model.setItems(List.of(map("a"), map("b"), map("c")));
            table.setModel(model);
            table.setAutoCreateRowSorter(true);
            keeper = new TableSelectionKeeper(table, map -> ((LocalMap) map).getUrl());
        });
    }

    private List<String> replaceWith(String... names) throws Exception {
        invokeAndWait(() -> model.setItems(List.of(names).stream().map(TableSelectionKeeperTest::map).toList()));
        return getSelected();
    }

    private List<String> getSelected() throws Exception {
        List<String> result = new ArrayList<>();
        invokeAndWait(() -> getSelectedMaps(table).forEach(map -> result.add(map.description())));
        return result;
    }

    @Test
    public void keepsTheSelectionIfAllRowsAreReplaced() throws Exception {
        invokeAndWait(() -> {
            table.addRowSelectionInterval(0, 0);
            table.addRowSelectionInterval(2, 2);
        });
        assertEquals(List.of("a", "c"), replaceWith("0", "a", "b", "bb", "c"));
        assertEquals(List.of("a", "c"), replaceWith("a", "c"));
        assertEquals(List.of("c"), replaceWith("b", "c"));
        assertEquals(List.of(), replaceWith("b"));
    }

    @Test
    public void keepsTheSelectionIfTheRowsAreReplacedTwice() throws Exception {
        invokeAndWait(() -> {
            table.setRowSelectionInterval(1, 1);
            model.setItems(List.of(map("0"), map("a"), map("b")));
            model.setItems(List.of(map("0"), map("a"), map("aa"), map("b")));
        });
        assertEquals(List.of("b"), getSelected());
    }

    @Test
    public void doesNotReplaceANewSelection() throws Exception {
        invokeAndWait(() -> {
            table.setRowSelectionInterval(0, 0);
            model.setItems(List.of(map("a"), map("b")));
            table.setRowSelectionInterval(1, 1);
        });
        assertEquals(List.of("b"), getSelected());
    }

    @Test
    public void saysThatItRestoresTheSelection() throws Exception {
        List<Boolean> restoring = new ArrayList<>();
        invokeAndWait(() -> {
            table.setRowSelectionInterval(0, 0);
            table.getSelectionModel().addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting() && table.getSelectedRowCount() > 0)
                    restoring.add(keeper.isRestoring());
            });
        });
        replaceWith("a", "b");
        invokeAndWait(() -> table.setRowSelectionInterval(1, 1));
        assertEquals(List.of(true, false), restoring);
    }

    @Test
    public void ignoresASelectionThatIsCleared() throws Exception {
        invokeAndWait(() -> {
            table.setRowSelectionInterval(0, 0);
            table.clearSelection();
        });
        assertEquals(List.of(), replaceWith("a", "b"));
    }

    @Test
    public void doesNothingAfterDispose() throws Exception {
        invokeAndWait(() -> {
            table.setRowSelectionInterval(0, 0);
            keeper.dispose();
        });
        assertEquals(List.of(), replaceWith("a", "b"));
    }
}
