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
package slash.navigation.maps.mapsforge.impl;

import org.mapsforge.core.model.Tile;
import org.mapsforge.map.layer.download.tilesource.AbstractTileSource;
import slash.navigation.maps.vectortiles.VectorMapStyle;
import slash.navigation.maps.mapsforge.MapType;

import java.net.URL;

import static slash.navigation.maps.mapsforge.MapType.Vector;

/**
 * An online map that is drawn from vector tiles according to a {@link VectorMapStyle}.
 * <p>
 * It is a {@link TileDownloadMap} to be listed and switched on and off like the other online maps.
 *
 * @author Christian Pesch
 */

public class VectorTileMap extends TileDownloadMap {
    private final VectorMapStyle style;
    private final boolean activeByDefault;

    public VectorTileMap(VectorMapStyle style) {
        this(style, true);
    }

    public VectorTileMap(VectorMapStyle style, boolean activeByDefault) {
        super(style.description(), style.id(), activeByDefault, new ZoomRangeTileSource(style), style.attribution());
        this.style = style;
        this.activeByDefault = activeByDefault;
    }

    /**
     * @return whether the map is offered unless the user has decided otherwise
     */
    public boolean isActiveByDefault() {
        return activeByDefault;
    }

    public MapType getType() {
        return Vector;
    }

    public VectorMapStyle getStyle() {
        return style;
    }

    /**
     * {@link TileDownloadMap} takes its identity and zoom range from a tile source. Nothing is ever downloaded
     * from this one: the renderer loads the vector tiles itself.
     */
    private static class ZoomRangeTileSource extends AbstractTileSource {
        private final VectorMapStyle style;

        ZoomRangeTileSource(VectorMapStyle style) {
            super(new String[]{style.id()}, 443);
            this.style = style;
        }

        public byte getZoomLevelMin() {
            return (byte) style.minimumZoom();
        }

        public byte getZoomLevelMax() {
            return (byte) style.maximumZoom();
        }

        public int getParallelRequestsLimit() {
            return 1;
        }

        public URL getTileUrl(Tile tile) {
            throw new UnsupportedOperationException("Vector tiles are not downloaded from a tile source");
        }

        public boolean hasAlpha() {
            return true;
        }
    }
}
