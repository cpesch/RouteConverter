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

package slash.navigation.converter.gui.renderer;

import org.junit.jupiter.api.Test;
import slash.common.helpers.TimeZoneAndId;

import javax.swing.JLabel;
import javax.swing.JList;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests for {@link TimeZoneAndIdListCellRenderer}.
 *
 * @author Christian Pesch
 */
public class TimeZoneAndIdListCellRendererTest {

    private final TimeZoneAndIdListCellRenderer renderer = new TimeZoneAndIdListCellRenderer();

    @Test
    public void rendersNullAsEmptyText() {
        JLabel label = (JLabel) renderer.getListCellRendererComponent(new JList<>(), null, -1, false, false);
        assertEquals("", label.getText());
    }

    @Test
    public void rendersTimeZoneAndIdAsIdAndDisplayName() {
        TimeZone timeZone = TimeZone.getTimeZone("Europe/Berlin");
        TimeZoneAndId timeZoneAndId = new TimeZoneAndId("Europe/Berlin", timeZone);
        JLabel label = (JLabel) renderer.getListCellRendererComponent(new JList<>(), timeZoneAndId, -1, false, false);
        assertEquals("Europe/Berlin (" + timeZone.getDisplayName() + ")", label.getText());
    }
}
