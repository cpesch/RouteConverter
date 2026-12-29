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
import java.awt.*;

/**
 * A check mark in front of a displayed map: green or, since that is hard to see on a selected row, in the color of its
 * text. Leaves the same space blank for every other map to align the texts.
 *
 * @author Christian Pesch
 */

public record DisplayedMapIcon(boolean displayed, boolean selected, int size) implements Icon {
    public int getIconWidth() {
        return size;
    }

    public int getIconHeight() {
        return size;
    }

    public void paintIcon(Component c, Graphics g, int x, int y) {
        if (displayed)
            (selected ? new MarkIcon(true, size, c.getForeground()) : new MarkIcon(true, size)).paintIcon(c, g, x, y);
    }
}
