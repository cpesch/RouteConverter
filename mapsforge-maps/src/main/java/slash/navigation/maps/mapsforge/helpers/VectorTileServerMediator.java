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
package slash.navigation.maps.mapsforge.helpers;

import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.maps.mapsforge.impl.VectorTileMap;
import slash.navigation.maps.tileserver.TileServer;
import slash.navigation.maps.vectortiles.VectorMapStyle;

import javax.swing.event.TableModelListener;
import java.util.function.BiFunction;
import java.util.logging.Logger;

import static java.lang.Math.clamp;
import static javax.swing.event.TableModelEvent.DELETE;
import static slash.navigation.maps.tileserver.TileServerMapManager.retrieveCopyrightText;

/**
 * Gives the built-in {@link VectorTileMap}s the address, name, zoom levels, attribution and state their
 * {@link TileServer} has in the catalog. A server without a built-in map is ignored, as there is no style to draw
 * its tiles with.
 *
 * @author Christian Pesch
 */

public class VectorTileServerMediator {
    private static final Logger log = Logger.getLogger(VectorTileServerMediator.class.getName());
    private final ItemTableModel<TileServer> sourceModel;
    private final ItemTableModel<TileDownloadMap> destinationModel;
    private final BiFunction<String, String, VectorMapStyle> styles;
    private final TableModelListener listener;

    /**
     * @param styles returns the style for the id and the address of the tiles of a server, or null
     */
    public VectorTileServerMediator(ItemTableModel<TileServer> sourceModel, ItemTableModel<TileDownloadMap> destinationModel,
                                    BiFunction<String, String, VectorMapStyle> styles) {
        this.sourceModel = sourceModel;
        this.destinationModel = destinationModel;
        this.styles = styles;

        listener = e -> {
            if (e.getType() != DELETE)
                update(e.getFirstRow(), e.getLastRow());
        };
        sourceModel.addTableModelListener(listener);
        update(0, sourceModel.getRowCount() - 1);
    }

    public void dispose() {
        sourceModel.removeTableModelListener(listener);
    }

    private void update(int firstRow, int lastRow) {
        for (int i = firstRow; i <= Math.min(lastRow, sourceModel.getRowCount() - 1); i++)
            update(sourceModel.getItem(i));
    }

    private void update(TileServer server) {
        if (!(destinationModel.getItemByUrl(server.id()) instanceof VectorTileMap map)) {
            log.info("Ignoring vector tile server '" + server.id() + "': there is no style for it");
            return;
        }

        String tileUrl = server.hosts().isEmpty() ? server.urlPattern() : server.urlPattern().replace("#{host}", server.hosts().get(0));
        VectorMapStyle style = styles.apply(server.id(), tileUrl.trim());
        if (style == null) {
            log.warning("Ignoring the address of vector tile server '" + server.id() + "': " + tileUrl);
            style = map.getStyle();
        } else
            style = describe(style, server);
        // a new map is drawn from scratch, so only replace it if there is something new
        if (!style.equals(map.getStyle()) || server.active() != map.isActiveByDefault())
            replace(map, new VectorTileMap(style, server.active()));
    }

    private void replace(VectorTileMap map, VectorTileMap replacement) {
        // keep the row in place unless its sort key has changed
        if (map.description().equals(replacement.description()))
            destinationModel.update(destinationModel.getIndex(map), replacement);
        else {
            destinationModel.removeItem(map);
            destinationModel.addOrUpdateItem(replacement);
        }
    }

    private static VectorMapStyle describe(VectorMapStyle style, TileServer server) {
        // the style is not made for other zoom levels
        int minimumZoom = clamp(server.minZoom(), style.minimumZoom(), style.maximumZoom());
        int maximumZoom = clamp(server.maxZoom(), minimumZoom, style.maximumZoom());
        // without an attribution the server has the text of its copyright key, which says less than the built-in one
        boolean attributed = !server.copyrightText().equals(retrieveCopyrightText(server.copyright()));
        return new VectorMapStyle(style.id(), server.description(), minimumZoom, maximumZoom,
                attributed ? server.copyrightText() : style.attribution(), style.styleJson());
    }
}
