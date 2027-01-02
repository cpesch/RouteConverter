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
package slash.navigation.maps.vectortiles;

import slash.navigation.maps.vectortiles.java2d.JavaTileRenderer;

import java.io.IOException;

/**
 * Creates {@link VectorTileRenderer}s: the one written in Java, which needs nothing but Java.
 *
 * @author Christian Pesch
 */

public class VectorTileRenderers {
    // to be raised when the renderer draws tiles differently, so that stored tiles are not used any more
    private static final int VERSION = 5;

    private VectorTileRenderers() {
    }

    /**
     * @return the renderer and the version of what it draws, to tell stored tiles apart
     */
    public static String getRendererVersion() {
        return "java" + VERSION;
    }

    /**
     * Creates a renderer. The caller closes it.
     *
     * @param displayScale the pixels per logical pixel, in which the style measures texts, icons and lines:
     *                     it determines their size, the tile size determines the scale of the map
     * @throws IOException if the style cannot be drawn
     */
    public static VectorTileRenderer createRenderer(VectorMapStyle style, double displayScale) throws IOException {
        return new JavaTileRenderer(style, displayScale);
    }
}
