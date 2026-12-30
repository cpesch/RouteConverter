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

    Copyright (C) 2026 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.mapview.mapsforge.tiles;

import org.mapsforge.core.model.Tile;
import org.mapsforge.map.layer.download.tilesource.TileSource;
import slash.navigation.maps.tileserver.helpers.TileUsage;

import java.net.MalformedURLException;
import java.net.URL;

/**
 * A {@link TileSource} that counts the requested tiles: mapsforge asks for the URL of a tile once per download.
 *
 * @author Christian Pesch
 */

class CountingTileSource implements TileSource {
    private final TileSource delegate;
    private final TileUsage.Counter counter;

    CountingTileSource(TileSource delegate, TileUsage.Counter counter) {
        this.delegate = delegate;
        this.counter = counter;
    }

    public URL getTileUrl(Tile tile) throws MalformedURLException {
        counter.requested();
        return delegate.getTileUrl(tile);
    }

    public String getAuthorization() {
        return delegate.getAuthorization();
    }

    public long getDefaultTimeToLive() {
        return delegate.getDefaultTimeToLive();
    }

    public int getParallelRequestsLimit() {
        return delegate.getParallelRequestsLimit();
    }

    public String getReferer() {
        return delegate.getReferer();
    }

    public int getTimeoutConnect() {
        return delegate.getTimeoutConnect();
    }

    public int getTimeoutRead() {
        return delegate.getTimeoutRead();
    }

    public String getUserAgent() {
        return delegate.getUserAgent();
    }

    public byte getZoomLevelMax() {
        return delegate.getZoomLevelMax();
    }

    public byte getZoomLevelMin() {
        return delegate.getZoomLevelMin();
    }

    public boolean hasAlpha() {
        return delegate.hasAlpha();
    }

    public boolean isFollowRedirects() {
        return delegate.isFollowRedirects();
    }
}
