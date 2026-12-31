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

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.logging.Logger;

import static slash.common.io.Transfer.trim;
import static slash.navigation.maps.tileserver.ApiKeyResolver.PLACEMENT_BASIC;
import static slash.navigation.maps.tileserver.ApiKeyResolver.PLACEMENT_HEADER;
import static slash.navigation.maps.tileserver.ApiKeyResolver.PLACEMENT_QUERY;
import static slash.navigation.maps.tileserver.ApiKeyResolver.PLACEMENT_TEMPLATE;
import static slash.navigation.maps.tileserver.ApiKeyResolver.appendApiKey;
import static slash.navigation.maps.tileserver.ApiKeyResolver.userAgent;

/**
 * Checks an API key against the test URL of its {@link ApiKeyProvider}: fetches one tile with the key, and for
 * providers that serve a watermarked tile without a key, one without and one with a wrong key, and compares them.
 * Never goes through the tile cache. Never logs the key, and no exception message carries it.
 *
 * @author Christian Pesch
 */

public final class ApiKeyTester {
    private static final Logger log = Logger.getLogger(ApiKeyTester.class.getName());
    private static final int TIMEOUT = 15 * 1000;
    private static final String WRONG_KEY = "invalid";
    private static final String APIKEY_PLACEHOLDER = "#{apikey}";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    // the header Google's Routes, Roads and Places APIs take the key as, see GoogleJsonClient
    private static final String GOOGLE_API_KEY_HEADER = "X-Goog-Api-Key";

    public enum Status {OK, REJECTED, NOT_ACCEPTED, OVER_QUOTA, NETWORK_ERROR, ERROR}

    /**
     * @param statusCode the HTTP status or the error code of the service, or -1 for a network error
     * @param message    the reason the service gives, or null
     */
    public record Result(Status status, int statusCode, String message) {
        public Result(Status status, int statusCode) {
            this(status, statusCode, null);
        }
    }

    /**
     * The HTTP status and body of a fetch.
     */
    record Response(int statusCode, byte[] body) {
    }

    /**
     * Fetches a URL, with an optional Authorization header value.
     */
    interface Fetcher {
        Response fetch(String url, String authorization) throws IOException, InterruptedException;
    }

    /**
     * Talks to a Google API that takes the key as header, never as query parameter.
     */
    interface GooglePoster {
        Response post(String url, String key, String fieldMask, String json) throws IOException, InterruptedException;

        Response get(String url, String key) throws IOException, InterruptedException;
    }

    private ApiKeyTester() {
    }

    /**
     * Tests the key over the network; blocks for up to twice the timeout, so never call it on the EDT.
     */
    public static Result test(ApiKeyProvider provider, String key) {
        return test(provider, key, new HttpFetcher());
    }

    static Result test(ApiKeyProvider provider, String key, Fetcher fetcher) {
        Result result;
        try {
            Response keyed = fetcher.fetch(keyedUrl(provider, key), authorization(provider, key));
            boolean decodable = isDecodable(keyed.body());
            result = classify(keyed.statusCode(), decodable, keyed.body(), null);
            if (result.status() == Status.OK && provider.keyOptional())
                result = classify(200, decodable, keyed.body(), tile(fetcher.fetch(keylessUrl(provider), null)));
            // a server that ignores a wrong key may still send other bytes than without a key, for example if its
            // cache holds one tile for the plain URL and another for URLs with a query (Top-O-Map)
            if (result.status() == Status.OK && provider.keyOptional())
                result = classify(200, decodable, keyed.body(),
                        tile(fetcher.fetch(keyedUrl(provider, WRONG_KEY), authorization(provider, WRONG_KEY))));
        } catch (IOException e) {
            result = new Result(Status.NETWORK_ERROR, -1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result = new Result(Status.NETWORK_ERROR, -1);
        }
        logResult(provider.id(), result);
        return result;
    }

    private static byte[] tile(Response response) {
        return response.statusCode() == 200 ? response.body() : null;
    }

    // name the provider and the outcome only: the key, the URL and the messages may carry the key
    static void logResult(String providerId, Result result) {
        log.info("Tested API key of provider '" + providerId + "': " + result.status() +
                (result.status() == Status.ERROR ? " " + result.statusCode() : ""));
    }

    /**
     * Classifies the fetch of the keyed test tile.
     *
     * @param decodable whether the keyed body is an image
     * @param keyless   the body of the test tile without a key or with a wrong one, or null when there is none
     */
    public static Result classify(int status, boolean decodable, byte[] keyed, byte[] keyless) {
        if (status == 200) {
            if (!decodable)
                return new Result(Status.ERROR, status);
            if (keyless != null && Arrays.equals(keyed, keyless))
                return new Result(Status.NOT_ACCEPTED, status);
            return new Result(Status.OK, status);
        }
        return switch (status) {
            case 400, 401, 403 -> new Result(Status.REJECTED, status);
            case 429 -> new Result(Status.OVER_QUOTA, status);
            default -> new Result(Status.ERROR, status);
        };
    }

    static boolean isDecodable(byte[] body) {
        if (body == null || body.length == 0)
            return false;
        try {
            return ImageIO.read(new ByteArrayInputStream(body)) != null;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static String placement(ApiKeyProvider provider) {
        String placement = trim(provider.placement());
        return placement != null ? placement : PLACEMENT_QUERY;
    }

    static String keyedUrl(ApiKeyProvider provider, String key) {
        String testUrl = provider.testUrl();
        return switch (placement(provider)) {
            case PLACEMENT_QUERY -> appendApiKey(testUrl, key, provider.parameter());
            case PLACEMENT_TEMPLATE -> testUrl.replace(APIKEY_PLACEHOLDER, URLEncoder.encode(key, StandardCharsets.UTF_8));
            default -> testUrl;
        };
    }

    static String keylessUrl(ApiKeyProvider provider) {
        return provider.testUrl().replace(APIKEY_PLACEHOLDER, "");
    }

    static String authorization(ApiKeyProvider provider, String key) {
        return switch (placement(provider)) {
            case PLACEMENT_HEADER -> (provider.headerPrefix() != null ? provider.headerPrefix() : "") + key;
            case PLACEMENT_BASIC -> "Basic " + Base64.getEncoder().encodeToString((key + ":").getBytes(StandardCharsets.UTF_8));
            default -> null;
        };
    }

    // HttpURLConnection, since the Java that is bundled with RouteConverter has no java.net.http module
    static class HttpFetcher implements Fetcher, GooglePoster {
        public Response fetch(String url, String authorization) throws IOException {
            return execute(url, connection -> {
                if (authorization != null) {
                    connection.setRequestProperty(AUTHORIZATION_HEADER, authorization);
                    // a redirect must not carry the key to another host
                    connection.setInstanceFollowRedirects(false);
                }
            });
        }

        public Response post(String url, String key, String fieldMask, String json) throws IOException {
            return execute(url, connection -> {
                connection.setRequestMethod("POST");
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setRequestProperty(GOOGLE_API_KEY_HEADER, key);
                connection.setRequestProperty("X-Goog-FieldMask", fieldMask);
                connection.setDoOutput(true);
                try (OutputStream body = connection.getOutputStream()) {
                    body.write(json.getBytes(StandardCharsets.UTF_8));
                }
            });
        }

        public Response get(String url, String key) throws IOException {
            return execute(url, connection -> {
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty(GOOGLE_API_KEY_HEADER, key);
            });
        }

        private interface Preparation {
            void prepare(HttpURLConnection connection) throws IOException;
        }

        private Response execute(String url, Preparation preparation) throws IOException {
            HttpURLConnection connection;
            try {
                connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
            } catch (IllegalArgumentException | MalformedURLException | ClassCastException e) {
                // its message quotes the URL, which may carry the key
                throw new IOException("Invalid test URL");
            }
            try {
                connection.setConnectTimeout(TIMEOUT);
                connection.setReadTimeout(TIMEOUT);
                connection.setUseCaches(false);
                connection.setRequestProperty("User-Agent", userAgent());
                preparation.prepare(connection);
                int statusCode = connection.getResponseCode();
                try (InputStream body = statusCode < 400 ? connection.getInputStream() : connection.getErrorStream()) {
                    // there is no error stream when the server sends no body
                    return new Response(statusCode, body != null ? body.readAllBytes() : new byte[0]);
                }
            } finally {
                connection.disconnect();
            }
        }
    }
}
