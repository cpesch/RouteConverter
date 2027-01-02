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
package slash.navigation.maps.vectortiles.java2d;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.DefaultRequestRetryStrategy;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.impl.routing.DefaultRoutePlanner;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.NoHttpResponseException;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.util.TimeValue;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketException;
import java.net.URI;
import java.util.logging.Logger;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.apache.hc.core5.util.TimeValue.ZERO_MILLISECONDS;

/**
 * Downloads tiles over connections that stay open: a map asks the same server for many small files, and
 * opening a secure connection takes longer than most of the downloads. {@link slash.navigation.rest.Get}
 * opens one for every request.
 *
 * @author Christian Pesch
 */

class TileDownloader implements TileStore.Fetcher {
    private static final Logger log = Logger.getLogger(TileDownloader.class.getName());

    // as many as a browser opens to one server
    static final int CONNECTIONS_PER_SERVER = 6;
    private static final int MAXIMUM_CONNECTIONS = 20;
    private static final int IDLE_SECONDS = 30;
    // the default of three minutes would leave the map empty for that long
    private static final int CONNECT_SECONDS = 10;
    // far more than a tile or the images of a style have
    private static final int MAXIMUM_BYTES = 64 * 1024 * 1024;

    private final CloseableHttpClient client = HttpClientBuilder.create()
            .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                    .setMaxConnPerRoute(CONNECTIONS_PER_SERVER)
                    .setMaxConnTotal(MAXIMUM_CONNECTIONS)
                    .setDefaultConnectionConfig(ConnectionConfig.custom()
                            .setConnectTimeout(CONNECT_SECONDS, SECONDS)
                            .setValidateAfterInactivity(TimeValue.ofSeconds(2))
                            .build())
                    .build())
            .setDefaultRequestConfig(RequestConfig.custom()
                    .setConnectionRequestTimeout(30, SECONDS)
                    .setResponseTimeout(30, SECONDS)
                    .setConnectionKeepAlive(TimeValue.ofSeconds(IDLE_SECONDS))
                    .build())
            .setRoutePlanner(new ProxyRoutePlanner())
            .setRequestRetryStrategy(new DefaultRequestRetryStrategy(0, ZERO_MILLISECONDS))
            .setUserAgent("RouteConverter REST Client/" + System.getProperty("rest", "3.0"))
            .evictExpiredConnections()
            .build();

    public byte[] fetch(String url) throws IOException {
        try {
            return download(url);
        } catch (ConnectException e) {
            throw e;
        } catch (NoHttpResponseException | SocketException e) {
            // the server has closed the connection in the moment it was used again
            return download(url);
        }
    }

    private byte[] download(String url) throws IOException {
        return client.execute(new HttpGet(url), response -> {
            if (response.getCode() != HttpStatus.SC_OK)
                throw new IOException("Status " + response.getCode() + " for " + url);
            HttpEntity entity = response.getEntity();
            return entity != null ? EntityUtils.toByteArray(entity, MAXIMUM_BYTES) : null;
        });
    }

    /**
     * Uses the proxy of the system like {@link slash.navigation.rest.HttpRequest}: only HTTP proxies, and
     * none if the system fails to tell.
     */
    private static class ProxyRoutePlanner extends DefaultRoutePlanner {
        private ProxyRoutePlanner() {
            super(null);
        }

        protected HttpHost determineProxy(HttpHost target, HttpContext context) {
            try {
                ProxySelector selector = ProxySelector.getDefault();
                if (selector == null)
                    return null;
                for (Proxy proxy : selector.select(URI.create(target.toURI()))) {
                    if (proxy.type() == Proxy.Type.HTTP && proxy.address() instanceof InetSocketAddress address)
                        return new HttpHost(address.getHostName(), address.getPort());
                }
            } catch (RuntimeException e) {
                log.warning("Cannot find the proxy for " + target + ": " + e);
            }
            return null;
        }
    }
}
