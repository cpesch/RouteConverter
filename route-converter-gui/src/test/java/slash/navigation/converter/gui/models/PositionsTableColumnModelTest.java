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

package slash.navigation.converter.gui.models;

import org.junit.jupiter.api.Test;
import slash.navigation.converter.gui.renderer.CadenceColumnTableCellEditor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.mock;

public class PositionsTableColumnModelTest {
    @Test
    public void cadenceColumnFollowsHeartBeatColumn() {
        List<PositionTableColumn> columns = new PositionsTableColumnModel(mock(PositionsModelCallback.class)).getPreparedColumns();
        List<String> names = columns.stream().map(PositionTableColumn::getName).toList();

        PositionTableColumn cadence = columns.get(names.indexOf("heartbeat") + 1);
        assertEquals("cadence", cadence.getName());
        assertEquals(PositionColumns.CADENCE_COLUMN_INDEX, cadence.getModelIndex());
        assertInstanceOf(CadenceColumnTableCellEditor.class, cadence.getCellRenderer());
    }
}
