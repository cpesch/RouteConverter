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
package slash.navigation.maps.mapsforge.models;

import net.andreinc.aleph.AlephFormatter;
import org.mapsforge.core.model.Tile;
import org.mapsforge.map.layer.download.tilesource.AbstractTileSource;
import org.mapsforge.map.layer.download.tilesource.OnlineTileSource;
import slash.common.helpers.APIKeyRegistry;
import slash.navigation.maps.tileserver.ApiKeyResolver;
import slash.navigation.maps.tileserver.ApiKeyResolver.ResolvedKey;
import slash.navigation.maps.tileserver.TileServer;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

import static java.lang.String.format;
import static java.net.URLEncoder.encode;
import static slash.common.helpers.APIKeyRegistry.isPlainAPIKey;
import static slash.navigation.maps.tileserver.ApiKeyResolver.PLACEMENT_BASIC;
import static slash.navigation.maps.tileserver.ApiKeyResolver.PLACEMENT_HEADER;
import static slash.navigation.maps.tileserver.ApiKeyResolver.PLACEMENT_QUERY;
import static slash.navigation.maps.tileserver.ApiKeyResolver.PLACEMENT_TEMPLATE;
import static slash.navigation.maps.tileserver.ApiKeyResolver.appendApiKey;

/**
 * A {@link OnlineTileSource} that is configured from a {@link TileServer}.
 *
 * @author Christian Pesch
 */

public class TileServerMapSource extends AbstractTileSource {
    private static final Logger log = Logger.getLogger(TileServerMapSource.class.getName());
    private static final Preferences preferences = Preferences.userNodeForPackage(TileServerMapSource.class);
    private static final String PARALLEL_REQUEST_LIMIT_PREFERENCE = "parallelRequestLimit";
    private final TileServer tileServer;
    // the key stored for a provider id, read on every tile so a key entered in the options works after the map
    // view restarts, without restarting RouteConverter
    private final Function<String, String> keyLookup;
    // set when the tile layer is created, read by the TileDownloadThreads
    private volatile boolean alpha = false;
    // set when the tile layer is created: download the tiles at twice the pixel size
    private volatile boolean hiDpi = false;
    // getTileUrl() runs on several TileDownloadThreads at once; separate flags so one cause
    // logging first doesn't permanently suppress a later, unrelated cause
    private final AtomicBoolean loggedNonPlainApiKeyWarning = new AtomicBoolean(false);
    private final AtomicBoolean loggedInvalidUrlPatternWarning = new AtomicBoolean(false);

    private static String[] getHostNames(TileServer tileServer) {
        String[] hostNames = tileServer.hosts().toArray(new String[0]);
        if (hostNames.length == 0)
            hostNames = new String[]{"not.existing.tile.server"};
        return hostNames;
    }

    public TileServerMapSource(TileServer tileServer) {
        this(tileServer, APIKeyRegistry.getInstance()::peekAPIKey);
    }

    // visible for testing
    TileServerMapSource(TileServer tileServer, Function<String, String> keyLookup) {
        this(tileServer, getHostNames(tileServer), keyLookup);
    }

    private TileServerMapSource(TileServer tileServer, String[] hostNames, Function<String, String> keyLookup) {
        super(hostNames, 80);
        this.tileServer = tileServer;
        this.keyLookup = keyLookup;
        setTimeoutConnect(30 * 1000);
        setTimeoutRead(120 * 1000);
    }

    /**
     * Identify compliantly to tile providers (esp. OpenStreetMap's usage policy); never masquerade as a browser.
     */
    public static String userAgent() {
        return ApiKeyResolver.userAgent();
    }

    /**
     * Resolved on every request instead of once in the constructor: the version comes from the
     * "rest" system property, which is set during startup and must not be frozen as the fallback.
     */
    public String getUserAgent() {
        return userAgent();
    }

    /**
     * Whether the tile server is run by the OpenStreetMap community (openstreetmap.org, .de, .fr, CyclOSM,
     * HOT and the overlays with OpenStreetMap copyright). Their tile usage policies ask clients to keep
     * tiles in a local cache across sessions instead of downloading them again.
     */
    public static boolean isOpenStreetMapTileServer(TileServer tileServer) {
        return tileServer.copyright() != null && tileServer.copyright().toLowerCase(Locale.ROOT).contains("openstreetmap");
    }

    public boolean isOpenStreetMapTileServer() {
        return isOpenStreetMapTileServer(tileServer);
    }

    public int getParallelRequestsLimit() {
        return preferences.getInt(PARALLEL_REQUEST_LIMIT_PREFERENCE, 8);
    }

    public byte getZoomLevelMin() {
        return (byte)tileServer.minZoom();
    }

    public byte getZoomLevelMax() {
        return (byte)tileServer.maxZoom();
    }

    public boolean hasAlpha() {
        return alpha;
    }

    public void setAlpha(boolean alpha) {
        this.alpha = alpha;
    }

    public TileServer getTileServer() {
        return tileServer;
    }

    /**
     * Computed on every call, so a key entered in the options shows without a restart.
     */
    public ApiKeyResolver.KeyState getKeyState() {
        return ApiKeyResolver.keyState(tileServer, keyLookup);
    }

    public String getProviderId() {
        return ApiKeyResolver.providerId(tileServer);
    }

    public boolean hasHiDpiPattern() {
        return tileServer.hidpiUrlPattern() != null && !tileServer.hidpiUrlPattern().isBlank();
    }

    public boolean isHiDpi() {
        return hiDpi;
    }

    public void setHiDpi(boolean hiDpi) {
        this.hiDpi = hiDpi;
    }

    private ResolvedKey resolveKey() {
        return ApiKeyResolver.resolve(tileServer, keyLookup);
    }

    /**
     * The value of the Authorization header for keys sent in a header or as basic auth, else null.
     */
    public String getAuthorization() {
        ResolvedKey key = resolveKey();
        if (key == null)
            return null;
        return switch (key.placement()) {
            case PLACEMENT_HEADER -> (key.headerPrefix() != null ? key.headerPrefix() : "") + key.key();
            case PLACEMENT_BASIC -> "Basic " + Base64.getEncoder().encodeToString((key.key() + ":").getBytes(StandardCharsets.UTF_8));
            default -> null;
        };
    }

    private static void warnOnce(AtomicBoolean logged, String message) {
        if (logged.compareAndSet(false, true))
            log.warning(message);
    }

    public URL getTileUrl(Tile tile) throws MalformedURLException {
        // Integer.toString() avoids points that group digits
        String urlPattern = hiDpi && hasHiDpiPattern() ? tileServer.hidpiUrlPattern() : tileServer.urlPattern();
        ResolvedKey key = resolveKey();
        String placement = key != null ? key.placement() : null;
        String bareUrl = AlephFormatter.str(urlPattern)
                .arg("apikey", PLACEMENT_TEMPLATE.equals(placement) ? encode(key.key(), StandardCharsets.UTF_8) : "")
                .arg("host", getHostName())
                .arg("language", Locale.getDefault().getLanguage())
                .arg("tilex", Integer.toString(tile.tileX))
                .arg("tiley", Integer.toString(tile.tileY))
                .arg("zoom", Integer.toString(tile.zoomLevel))
                .fmt();

        String apiKey = key != null ? key.key() : null;
        if (!isPlainAPIKey(apiKey))
            warnOnce(loggedNonPlainApiKeyWarning, format("Tile server '%s' has an API key that is not a plain token; URL-encoding it for the tile URL",
                    tileServer.description()));

        String url = PLACEMENT_QUERY.equals(placement) ? appendApiKey(bareUrl, apiKey, key.parameter()) : bareUrl;
        try {
            return URI.create(url).toURL();
        } catch (IllegalArgumentException e) {
            // With the key URL-encoded, only a broken URL pattern gets here. The unchecked exception escaped
            // mapsforge's TileDownloadThread and became one crash report per tile; a MalformedURLException is an
            // IOException that the thread just logs. Its message and the warning name the reason only: the
            // IllegalArgumentException quotes the whole URL, API key included, so it is neither logged nor chained.
            String reason = e.getCause() instanceof URISyntaxException syntax ?
                    format("%s at index %d", syntax.getReason(), syntax.getIndex()) : e.getClass().getSimpleName();
            String message = format("Tile server '%s' has an invalid tile URL pattern: %s", tileServer.description(), reason);
            warnOnce(loggedInvalidUrlPatternWarning, message);
            throw new MalformedURLException(message);
        }
    }
}
