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
import java.awt.geom.Path2D;

import static java.awt.BasicStroke.CAP_ROUND;
import static java.awt.BasicStroke.JOIN_ROUND;
import static java.awt.RenderingHints.KEY_ANTIALIASING;
import static java.awt.RenderingHints.KEY_STROKE_CONTROL;
import static java.awt.RenderingHints.VALUE_ANTIALIAS_ON;
import static java.awt.RenderingHints.VALUE_STROKE_PURE;

/**
 * A green check mark or a red cross. Drawn rather than loaded, to be sharp on every display scale.
 *
 * @author Christian Pesch
 */

public record MarkIcon(boolean valid, int size, Color color) implements Icon {
    // readable on light and dark backgrounds
    static final Color GREEN = new Color(46, 160, 67);
    static final Color RED = new Color(218, 54, 51);

    public MarkIcon(boolean valid, int size) {
        this(valid, size, valid ? GREEN : RED);
    }

    public int getIconWidth() {
        return size;
    }

    public int getIconHeight() {
        return size;
    }

    public void paintIcon(Component c, Graphics g, int x, int y) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(KEY_ANTIALIASING, VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(KEY_STROKE_CONTROL, VALUE_STROKE_PURE);
            g2.setColor(color);
            g2.setStroke(new BasicStroke(size * 0.17f, CAP_ROUND, JOIN_ROUND));
            Path2D path = new Path2D.Double();
            if (valid) {
                path.moveTo(x + size * 0.14, y + size * 0.55);
                path.lineTo(x + size * 0.39, y + size * 0.80);
                path.lineTo(x + size * 0.86, y + size * 0.22);
            } else {
                path.moveTo(x + size * 0.20, y + size * 0.20);
                path.lineTo(x + size * 0.80, y + size * 0.80);
                path.moveTo(x + size * 0.80, y + size * 0.20);
                path.lineTo(x + size * 0.20, y + size * 0.80);
            }
            g2.draw(path);
        } finally {
            g2.dispose();
        }
    }
}
