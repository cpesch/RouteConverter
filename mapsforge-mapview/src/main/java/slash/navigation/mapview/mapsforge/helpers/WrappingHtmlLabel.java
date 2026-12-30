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

import javax.swing.*;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import java.awt.*;

/**
 * A {@link JLabel} for HTML text that wraps at the width the layout gives it and asks for the height this takes.
 * A plain {@link JLabel} asks for the height of the unwrapped text and cuts off what does not fit.
 *
 * @author Christian Pesch
 */

public class WrappingHtmlLabel extends JLabel {
    public Dimension getPreferredSize() {
        View view = (View) getClientProperty(BasicHTML.propertyKey);
        if (isPreferredSizeSet() || view == null || getWidth() <= 0)
            return super.getPreferredSize();

        Insets insets = getInsets();
        view.setSize(Math.max(1, getWidth() - insets.left - insets.right), 0);
        int height = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS));
        return new Dimension(getWidth(), height + insets.top + insets.bottom);
    }

    public Dimension getMinimumSize() {
        // never keeps the map from getting narrower
        return new Dimension(0, getPreferredSize().height);
    }

    @SuppressWarnings("deprecation")
    public void reshape(int x, int y, int width, int height) {
        boolean widthChanged = width != getWidth();
        super.reshape(x, y, width, height);
        // the height depends on the width, which is only known now; later, since a layout is running
        // and marks the parents as valid when it is done, which would drop this request
        if (widthChanged)
            SwingUtilities.invokeLater(this::revalidate);
    }
}
