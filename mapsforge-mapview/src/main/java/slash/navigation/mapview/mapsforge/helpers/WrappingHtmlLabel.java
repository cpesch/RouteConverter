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
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.Position;
import javax.swing.text.StyledDocument;
import javax.swing.text.View;
import javax.swing.text.html.HTML;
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

    /**
     * Returns the target of the link that is drawn at the given point.
     *
     * @param point a point in the coordinates of this label
     * @return the target of the link or null, if there is no link at the point
     */
    public String getLinkAt(Point point) {
        View view = (View) getClientProperty(BasicHTML.propertyKey);
        if (view == null)
            return null;

        Rectangle textBounds = getTextBounds();
        if (!textBounds.contains(point))
            return null;

        // the closest position is before or after the character at the point, or far away, if there is no text at the point
        int position = view.viewToModel(point.x, point.y, textBounds, new Position.Bias[1]);
        for (int offset = Math.max(0, position - 1); offset <= position; offset++) {
            String link = getLink(view, offset);
            if (link != null && isCharacterAt(view, offset, textBounds, point))
                return link;
        }
        return null;
    }

    private Rectangle getTextBounds() {
        Insets insets = getInsets();
        Rectangle available = new Rectangle(insets.left, insets.top,
                getWidth() - insets.left - insets.right, getHeight() - insets.top - insets.bottom);
        Rectangle textBounds = new Rectangle();
        // the same calculation the look and feel does to paint the text
        SwingUtilities.layoutCompoundLabel(this, getFontMetrics(getFont()), getText(), getIcon(),
                getVerticalAlignment(), getHorizontalAlignment(), getVerticalTextPosition(), getHorizontalTextPosition(),
                available, new Rectangle(), textBounds, getIconTextGap());
        return textBounds;
    }

    private static String getLink(View view, int offset) {
        AttributeSet attributes = ((StyledDocument) view.getDocument()).getCharacterElement(offset).getAttributes();
        return attributes.getAttribute(HTML.Tag.A) instanceof AttributeSet anchor &&
                anchor.getAttribute(HTML.Attribute.HREF) instanceof String href ? href : null;
    }

    private static boolean isCharacterAt(View view, int offset, Rectangle textBounds, Point point) {
        try {
            return view.modelToView(offset, Position.Bias.Forward, offset + 1, Position.Bias.Backward, textBounds)
                    .getBounds().contains(point);
        } catch (BadLocationException e) {
            return false;
        }
    }
}
