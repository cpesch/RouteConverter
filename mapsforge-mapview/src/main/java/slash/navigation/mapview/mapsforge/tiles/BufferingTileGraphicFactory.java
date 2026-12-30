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
package slash.navigation.mapview.mapsforge.tiles;

import org.mapsforge.core.graphics.Bitmap;
import org.mapsforge.core.graphics.Canvas;
import org.mapsforge.core.graphics.Color;
import org.mapsforge.core.graphics.Display;
import org.mapsforge.core.graphics.GraphicFactory;
import org.mapsforge.core.graphics.HillshadingBitmap;
import org.mapsforge.core.graphics.Matrix;
import org.mapsforge.core.graphics.Paint;
import org.mapsforge.core.graphics.Path;
import org.mapsforge.core.graphics.Position;
import org.mapsforge.core.graphics.ResourceBitmap;
import org.mapsforge.core.graphics.TileBitmap;
import org.mapsforge.core.mapelements.PointTextContainer;
import org.mapsforge.core.mapelements.SymbolContainer;
import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.core.model.Point;
import slash.navigation.maps.tileserver.helpers.TileUsage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * A {@link GraphicFactory} for tile download layers that reads a downloaded tile completely before
 * decoding it, and counts the tiles that could be decoded.
 * <p>
 * The ImageIO stream provider that comes with the WebP reader wraps the stream it decodes from in
 * an interruptible channel. Decoding straight from the HTTP stream then ties interrupting the
 * download thread to that stream: mapsforge interrupts it inside a synchronized method of the
 * thread when a tile layer is destroyed (switching the map, removing an overlay), the interrupt
 * closes the HTTP stream, and closing waits for the lock the download thread holds while it
 * reads from a slow connection. The download thread in turn re-asserts its interrupt status through
 * the same synchronized method, so both wait for each other and the user interface freezes for good.
 * Reading the bytes first leaves no channel on the network stream: an interrupt only sets the flag
 * and the read ends with the connection's read timeout at the latest.
 *
 * @author Christian Pesch
 */

public class BufferingTileGraphicFactory implements GraphicFactory {
    private final GraphicFactory delegate;
    private final TileUsage.Counter counter;

    public BufferingTileGraphicFactory(GraphicFactory delegate, TileUsage.Counter counter) {
        this.delegate = delegate;
        this.counter = counter;
    }

    public TileBitmap createTileBitmap(InputStream inputStream, int tileSize, boolean isTransparent) throws IOException {
        byte[] bytes = inputStream.readAllBytes();
        TileBitmap bitmap = delegate.createTileBitmap(new ByteArrayInputStream(bytes), tileSize, isTransparent);
        counter.downloaded(bytes.length);
        return bitmap;
    }

    public TileBitmap createTileBitmap(int tileSize, boolean isTransparent) {
        return delegate.createTileBitmap(tileSize, isTransparent);
    }

    public Bitmap createBitmap(int width, int height) {
        return delegate.createBitmap(width, height);
    }

    public Bitmap createBitmap(int width, int height, boolean isTransparent) {
        return delegate.createBitmap(width, height, isTransparent);
    }

    public Canvas createCanvas() {
        return delegate.createCanvas();
    }

    public int createColor(Color color) {
        return delegate.createColor(color);
    }

    public int createColor(int alpha, int red, int green, int blue) {
        return delegate.createColor(alpha, red, green, blue);
    }

    public Matrix createMatrix() {
        return delegate.createMatrix();
    }

    public HillshadingBitmap createMonoBitmap(int width, int height, byte[] buffer, int padding, BoundingBox area, int color) {
        return delegate.createMonoBitmap(width, height, buffer, padding, area, color);
    }

    public Paint createPaint() {
        return delegate.createPaint();
    }

    public Paint createPaint(Paint paint) {
        return delegate.createPaint(paint);
    }

    public Path createPath() {
        return delegate.createPath();
    }

    public PointTextContainer createPointTextContainer(Point xy, double horizontalOffset, double verticalOffset,
                                                       Display display, int priority, String text, Paint paintFront,
                                                       Paint paintBack, SymbolContainer symbolContainer,
                                                       Position position, int maxTextWidth) {
        return delegate.createPointTextContainer(xy, horizontalOffset, verticalOffset, display, priority, text,
                paintFront, paintBack, symbolContainer, position, maxTextWidth);
    }

    public ResourceBitmap createResourceBitmap(InputStream inputStream, float scaleFactor, int width, int height,
                                               int percent, int hash) throws IOException {
        return delegate.createResourceBitmap(inputStream, scaleFactor, width, height, percent, hash);
    }

    public InputStream platformSpecificSources(String relativePathPrefix, String src) throws IOException {
        return delegate.platformSpecificSources(relativePathPrefix, src);
    }

    public ResourceBitmap renderSvg(InputStream inputStream, float scaleFactor, int width, int height,
                                    int percent, int hash) throws IOException {
        return delegate.renderSvg(inputStream, scaleFactor, width, height, percent, hash);
    }
}
