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
package slash.navigation.converter.gui.renderer;

import org.junit.jupiter.api.Test;
import slash.navigation.converter.gui.helpers.DisplayedMapIcon;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

import static java.awt.image.BufferedImage.TYPE_INT_ARGB;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LocalMapTableCellRendererTest {
    private final LocalMap displayed = map("a.map");
    private final LocalMapTableCellRenderer renderer = new LocalMapTableCellRenderer(displayed::equals);

    private static LocalMap map(String name) {
        return new MapsforgeFileMap(name, "file:/" + name, new File(name), "mapsforge5", null);
    }

    private JLabel render(LocalMap map, boolean isSelected) {
        JTable table = new JTable();
        table.setSelectionForeground(Color.WHITE);
        return (JLabel) renderer.getTableCellRendererComponent(table, map, isSelected, false, 0, 0);
    }

    private DisplayedMapIcon iconFor(LocalMap map) {
        JLabel label = render(map, false);
        assertEquals(map.description(), label.getText());
        return assertInstanceOf(DisplayedMapIcon.class, label.getIcon());
    }

    @Test
    public void marksDisplayedMapsAndAlignsTheOthers() {
        DisplayedMapIcon marked = iconFor(displayed);
        DisplayedMapIcon other = iconFor(map("b.map"));
        assertTrue(marked.displayed());
        assertFalse(other.displayed());
        assertEquals(marked.getIconWidth(), other.getIconWidth());
    }

    // the stroke crosses the lower corner of the check mark
    private int paintedColor(JLabel label) {
        BufferedImage image = new BufferedImage(100, 100, TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        new DisplayedMapIcon(true, ((DisplayedMapIcon) label.getIcon()).selected(), 100).paintIcon(label, graphics, 0, 0);
        graphics.dispose();
        return image.getRGB(39, 80);
    }

    @Test
    public void marksSelectedMapsInTheColorOfTheirText() {
        assertEquals(Color.WHITE.getRGB(), paintedColor(render(displayed, true)));
        assertNotEquals(Color.WHITE.getRGB(), paintedColor(render(displayed, false)));
    }
}
