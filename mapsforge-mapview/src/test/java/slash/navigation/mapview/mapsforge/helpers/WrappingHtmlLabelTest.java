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
package slash.navigation.mapview.mapsforge.helpers;

import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.*;

import static com.intellij.uiDesigner.core.GridConstraints.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class WrappingHtmlLabelTest {
    private static final String CREDITS = "<html>Map data: <a href=\"https://a.b\">OpenStreetMap</a> contributors | " +
            "Elevation data: <a href=\"https://c.d\">Copernicus, Sonny, Mapterhorn</a><br>Provided by: <a href=\"https://e.f\">Top-O-Map</a>";

    private static JLabel createLabel(String text) {
        JLabel label = new WrappingHtmlLabel();
        label.setText(text);
        return label;
    }

    private static void layout(JPanel panel, int width) {
        panel.setSize(width, 400);
        // the first pass sets the width, the second one uses the height for it
        for (int i = 0; i < 2; i++) {
            panel.invalidate();
            panel.doLayout();
        }
    }

    @Test
    public void narrowLabelIsHigher() {
        JLabel label = createLabel(CREDITS);
        label.setSize(2000, 10);
        int wide = label.getPreferredSize().height;
        label.setSize(120, 10);
        int narrow = label.getPreferredSize().height;
        assertTrue(narrow > wide, narrow + " > " + wide);

        label.setSize(2000, 10);
        assertEquals(wide, label.getPreferredSize().height);
    }

    @Test
    public void minimumWidthDoesNotKeepTheMapFromShrinking() {
        JLabel label = createLabel(CREDITS);
        label.setSize(800, 10);
        assertEquals(0, label.getMinimumSize().width);
    }

    @Test
    public void layoutGivesTheLabelTheHeightOfTheWrappedText() {
        JPanel map = new JPanel();
        JLabel label = createLabel(CREDITS);
        JPanel panel = new JPanel(new GridLayoutManager(2, 1, new Insets(0, 0, 0, 0), 0, 0));
        int shrinkAndGrow = SIZEPOLICY_CAN_SHRINK | SIZEPOLICY_WANT_GROW;
        panel.add(map, new GridConstraints(0, 0, 1, 1, ANCHOR_CENTER, FILL_BOTH, shrinkAndGrow, shrinkAndGrow, null, null, null, 0, false));
        panel.add(label, new GridConstraints(1, 0, 1, 1, ANCHOR_WEST, FILL_HORIZONTAL, SIZEPOLICY_CAN_SHRINK | SIZEPOLICY_CAN_GROW,
                SIZEPOLICY_FIXED, null, null, null, 0, false));

        for (int width : new int[]{2000, 150, 900}) {
            layout(panel, width);
            assertEquals(width, label.getWidth());
            assertEquals(label.getPreferredSize().height, label.getHeight());
            assertEquals(400, map.getHeight() + label.getHeight());
        }
    }
}
