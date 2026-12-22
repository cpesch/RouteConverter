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

import org.junit.jupiter.api.Test;

import java.awt.*;
import java.awt.image.BufferedImage;

import static java.awt.image.BufferedImage.TYPE_INT_ARGB;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MarkIconTest {
    private static final int SIZE = 16;
    private static final int MARGIN = 4;

    private static BufferedImage paint(boolean valid) {
        BufferedImage image = new BufferedImage(SIZE + 2 * MARGIN, SIZE + 2 * MARGIN, TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        new MarkIcon(valid, SIZE).paintIcon(null, graphics, MARGIN, MARGIN);
        graphics.dispose();
        return image;
    }

    @Test
    public void validIsAGreenCheckMark() {
        // the lowest point of the check mark
        assertEquals(MarkIcon.GREEN.getRGB(), paint(true).getRGB(MARGIN + 6, MARGIN + 12));
    }

    @Test
    public void invalidIsARedCross() {
        // where the two lines cross
        assertEquals(MarkIcon.RED.getRGB(), paint(false).getRGB(MARGIN + 8, MARGIN + 8));
    }

    @Test
    public void staysWithinItsSize() {
        assertStaysWithinItsSize(paint(true));
        assertStaysWithinItsSize(paint(false));
    }

    private static void assertStaysWithinItsSize(BufferedImage image) {
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++) {
                boolean inside = x >= MARGIN && x < MARGIN + SIZE && y >= MARGIN && y < MARGIN + SIZE;
                assertTrue(inside || image.getRGB(x, y) == 0, "painted outside at " + x + "," + y);
            }
    }
}
