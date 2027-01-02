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
package slash.navigation.maps.tileserver;

import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.tileserver.bindingmap.MapServerType;
import slash.navigation.maps.tileserver.bindingoverlay.OverlayServerType;
import slash.navigation.maps.tileserver.helpers.ItemPreferencesMediator;
import slash.navigation.maps.tileserver.helpers.TileServerService;

import java.io.File;
import java.util.Comparator;
import java.util.List;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

import static java.util.Locale.ROOT;
import static slash.common.helpers.ThreadHelper.invokeInAwtEventQueue;
import static slash.common.io.Transfer.formatBoolean;
import static slash.common.io.Transfer.formatInt;
import static slash.common.io.Transfer.trim;

/**
 * Manages {@link TileServer}s
 *
 * @author Christian Pesch
 */

public class TileServerMapManager {
    private static final String APPLIED_OVERLAY_PREFERENCE = "appliedOverlay";
    private final TileServerService tileServerService;
    private final ItemTableModel<TileServer> availableMapsModel = new ItemTableModel<>(1);
    private final ItemTableModel<TileServer> availableVectorMapsModel = new ItemTableModel<>(1);
    // sorted by the id, since that's the text of the overlays menu
    private final ItemTableModel<TileServer> availableOverlaysModel = new ItemTableModel<>(1,
            Comparator.comparing(TileServer::id, String.CASE_INSENSITIVE_ORDER));
    private final ItemTableModel<TileServer> appliedOverlaysModel = new ItemTableModel<>(1);
    private ItemPreferencesMediator<TileServer> itemPreferencesMediator;

    public TileServerMapManager(File tileServerDirectory) {
        this.tileServerService = new TileServerService(tileServerDirectory);
        initializeOnlineMaps();
        itemPreferencesMediator = new ItemPreferencesMediator<TileServer>(availableOverlaysModel, appliedOverlaysModel, APPLIED_OVERLAY_PREFERENCE) {
            protected String itemToString(TileServer tileServer) {
                return tileServer.id();
            }
        };
    }

    public void dispose() {
        itemPreferencesMediator.dispose();
        itemPreferencesMediator = null;
    }

    public ItemTableModel<TileServer> getAvailableMapsModel() {
        return availableMapsModel;
    }

    /**
     * @return the servers of vector tiles, which cannot be displayed like those of the available maps
     */
    public ItemTableModel<TileServer> getAvailableVectorMapsModel() {
        return availableVectorMapsModel;
    }

    public ItemTableModel<TileServer> getAvailableOverlaysModel() {
        return availableOverlaysModel;
    }

    public ItemTableModel<TileServer> getAppliedOverlaysModel() {
        return appliedOverlaysModel;
    }

    private void initializeOnlineMaps() {
        availableMapsModel.clear();
        availableVectorMapsModel.clear();
        availableOverlaysModel.clear();
    }

    public static String retrieveCopyrightText(String copyrightKey) {
        ResourceBundle bundle = ResourceBundle.getBundle("slash/navigation/maps/tileserver/copyright");
        try {
            return bundle.getString(copyrightKey.toLowerCase(ROOT) + "-copyright-text");

        }
        catch (MissingResourceException e) {
            return String.format(bundle.getString("missing-copyright-text"), copyrightKey);
        }
    }

    public static String resolveCopyrightText(String copyrightKey, String attribution) {
        if (attribution != null && !attribution.isBlank())
            return attribution.strip().replaceAll("\\s+", " ");
        return retrieveCopyrightText(copyrightKey);
    }

    // not trimmed: the prefix ends with the space before the key, as in "Stadia-Auth "
    private static String headerPrefix(String headerPrefix) {
        return headerPrefix != null && !headerPrefix.isBlank() ? headerPrefix : null;
    }

    public static ApiKeyProvider toApiKeyProvider(slash.navigation.maps.tileserver.bindingmap.ApiKeyType type) {
        if (type == null)
            return null;
        return new ApiKeyProvider(trim(type.getProvider()), type.getName(), trim(type.getParameter()), type.getPlacement().value(),
                headerPrefix(type.getHeaderPrefix()), trim(type.getSignupUrl()), trim(type.getTermsUrl()), trim(type.getTestUrl()),
                type.isKeyOptional());
    }

    public static ApiKeyProvider toApiKeyProvider(slash.navigation.maps.tileserver.bindingoverlay.ApiKeyType type) {
        if (type == null)
            return null;
        return new ApiKeyProvider(trim(type.getProvider()), type.getName(), trim(type.getParameter()), type.getPlacement().value(),
                headerPrefix(type.getHeaderPrefix()), trim(type.getSignupUrl()), trim(type.getTermsUrl()), trim(type.getTestUrl()),
                type.isKeyOptional());
    }

    public void scanTileServers() {
        tileServerService.initialize();
        // the next scan may clear the lists of the service while the event queue still works on these
        List<MapServerType> maps = List.copyOf(tileServerService.getMaps());
        List<OverlayServerType> overlays = List.copyOf(tileServerService.getOverlays());

        invokeInAwtEventQueue(() -> {
            for (MapServerType type : maps)
                addOrReplaceMap(type.isVector() ? availableVectorMapsModel : availableMapsModel, new TileServer(type.getId(), type.getName(),
                        type.getUrlPattern(), trim(type.getHidpiUrlPattern()), type.getHost(), formatBoolean(type.isActive()),
                        formatInt(type.getMinZoom()), formatInt(type.getMaxZoom()),
                        type.getCopyright(), resolveCopyrightText(type.getCopyright(), type.getAttribution()),
                        toApiKeyProvider(type.getApiKey())));

            for (OverlayServerType type : overlays) {
                // inactive overlays are dead tile servers: neither offer them nor restore them as applied
                boolean active = formatBoolean(type.isActive());
                if (!active)
                    continue;

                addOverlay(new TileServer(type.getId(), type.getName(),
                        type.getUrlPattern(), trim(type.getHidpiUrlPattern()), type.getHost(), active,
                        formatInt(type.getMinZoom()), formatInt(type.getMaxZoom()),
                        type.getCopyright(), resolveCopyrightText(type.getCopyright(), type.getAttribution()),
                        toApiKeyProvider(type.getApiKey())));
            }
        });
    }

    // tile servers are equal if all of their fields are: a map whose catalog entry has changed since the last
    // scan has to replace the old one, or both would be listed
    private static void addOrReplaceMap(ItemTableModel<TileServer> model, TileServer tileServer) {
        int index = indexOf(model, tileServer.id());
        if (index == -1)
            model.addOrUpdateItem(tileServer);
        else if (!tileServer.equals(model.getItem(index)))
            model.update(index, tileServer);
    }

    // the overlays menu and the applied overlays hold on to the tile server they got first: a changed overlay
    // takes effect with the next start
    private void addOverlay(TileServer tileServer) {
        if (indexOf(availableOverlaysModel, tileServer.id()) == -1)
            availableOverlaysModel.addOrUpdateItem(tileServer);
    }

    private static int indexOf(ItemTableModel<TileServer> model, String id) {
        for (int i = 0; i < model.getRowCount(); i++) {
            if (model.getItem(i).id().equals(id))
                return i;
        }
        return -1;
    }
}
