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

import java.util.prefs.Preferences;

import static java.util.Locale.ROOT;

/**
 * Preferences for tiles from tile servers, kept apart from the GUI that edits them.
 *
 * @author Christian Pesch
 */

public final class TileServerPreferences {
    private static final Preferences preferences = Preferences.userNodeForPackage(TileServerPreferences.class);
    public static final String HIDPI_TILES_PREFERENCE = "hidpiTiles";
    public static final String HIDPI_TILES_AUTO = "auto";
    public static final String HIDPI_TILES_ALWAYS = "always";
    public static final String HIDPI_TILES_NEVER = "never";
    /**
     * A display tile size from this on means a display scale of 1.5 and more: there 512 pixel tiles are sharper
     * than 256 pixel tiles upscaled.
     */
    static final int HIDPI_MINIMUM_TILE_SIZE = 384;

    private TileServerPreferences() {
    }

    public static String getHiDpiTiles() {
        return preferences.get(HIDPI_TILES_PREFERENCE, HIDPI_TILES_AUTO);
    }

    public static void setHiDpiTiles(String value) {
        preferences.put(HIDPI_TILES_PREFERENCE, value);
    }

    /**
     * Whether to download tiles with the tile server's URL pattern for tiles at twice the pixel size.
     *
     * @param hidpiUrlPattern the tile server's HiDPI URL pattern, null or blank if it has none
     * @param tileSize        the display's tile size in pixels, 256 at a display scale of 1
     * @param preference      the value of {@link #HIDPI_TILES_PREFERENCE}; unknown values count as {@link #HIDPI_TILES_AUTO}
     */
    public static boolean useHiDpiPattern(String hidpiUrlPattern, int tileSize, String preference) {
        if (hidpiUrlPattern == null || hidpiUrlPattern.isBlank())
            return false;
        String value = preference != null ? preference.strip().toLowerCase(ROOT) : HIDPI_TILES_AUTO;
        return switch (value) {
            case HIDPI_TILES_NEVER -> false;
            case HIDPI_TILES_ALWAYS -> true;
            default -> tileSize >= HIDPI_MINIMUM_TILE_SIZE;
        };
    }
}
