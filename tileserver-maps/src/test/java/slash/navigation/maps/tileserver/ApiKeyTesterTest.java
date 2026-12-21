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

import org.junit.jupiter.api.Test;
import slash.navigation.maps.tileserver.ApiKeyTester.Fetcher;
import slash.navigation.maps.tileserver.ApiKeyTester.Response;
import slash.navigation.maps.tileserver.ApiKeyTester.Result;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.ERROR;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.NETWORK_ERROR;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.NOT_ACCEPTED;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.OK;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.OVER_QUOTA;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.REJECTED;
import static slash.navigation.maps.tileserver.ApiKeyTester.authorization;
import static slash.navigation.maps.tileserver.ApiKeyTester.classify;
import static slash.navigation.maps.tileserver.ApiKeyTester.isDecodable;
import static slash.navigation.maps.tileserver.ApiKeyTester.keyedUrl;
import static slash.navigation.maps.tileserver.ApiKeyTester.keylessUrl;

public class ApiKeyTesterTest {
    private static final byte[] TILE = {1, 2, 3};
    private static final byte[] OTHER_TILE = {4, 5, 6};
    private static final String KEY = "fake+key";

    private static ApiKeyProvider provider(String placement, String parameter, String headerPrefix, String testUrl, boolean keyOptional) {
        return new ApiKeyProvider("p", "P", parameter, placement, headerPrefix, null, null, testUrl, keyOptional);
    }

    private static byte[] png() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    @Test
    public void testDecodableDifferentTilesAreOk() {
        assertEquals(new Result(OK, 200), classify(200, true, TILE, OTHER_TILE));
    }

    @Test
    public void testDecodableEqualTilesAreNotAccepted() {
        assertEquals(new Result(NOT_ACCEPTED, 200), classify(200, true, TILE, TILE.clone()));
    }

    @Test
    public void testDecodableWithoutKeylessTileIsOk() {
        assertEquals(new Result(OK, 200), classify(200, true, TILE, null));
    }

    @Test
    public void testUndecodableTileIsError() {
        assertEquals(new Result(ERROR, 200), classify(200, false, TILE, null));
    }

    @Test
    public void testClientErrorsAreRejected() {
        assertEquals(REJECTED, classify(400, false, null, null).status());
        assertEquals(REJECTED, classify(401, false, null, null).status());
        assertEquals(REJECTED, classify(403, false, null, null).status());
    }

    @Test
    public void testTooManyRequestsIsOverQuota() {
        assertEquals(OVER_QUOTA, classify(429, false, null, null).status());
    }

    @Test
    public void testOtherStatusIsErrorWithStatusCode() {
        assertEquals(new Result(ERROR, 500), classify(500, false, null, null));
        assertEquals(new Result(ERROR, 404), classify(404, false, null, null));
    }

    @Test
    public void testQueryPlacementAppendsEncodedKey() {
        ApiKeyProvider provider = provider("query", "apikey", null, "https://tiles.example.org/1/2/3.png", false);
        assertEquals("https://tiles.example.org/1/2/3.png?apikey=fake%2Bkey", keyedUrl(provider, KEY));
        assertNull(authorization(provider, KEY));
    }

    @Test
    public void testMissingPlacementDefaultsToQuery() {
        ApiKeyProvider provider = provider(null, "key", null, "https://tiles.example.org/1/2/3.png?style=x", false);
        assertEquals("https://tiles.example.org/1/2/3.png?style=x&key=fake%2Bkey", keyedUrl(provider, KEY));
    }

    @Test
    public void testTemplatePlacementReplacesPlaceholder() {
        ApiKeyProvider provider = provider("template", "apikey", null, "https://tiles.example.org/#{apikey}/1/2/3.png", true);
        assertEquals("https://tiles.example.org/fake%2Bkey/1/2/3.png", keyedUrl(provider, KEY));
        assertEquals("https://tiles.example.org//1/2/3.png", keylessUrl(provider));
        assertNull(authorization(provider, KEY));
    }

    @Test
    public void testHeaderPlacementSendsPrefixedKey() {
        ApiKeyProvider provider = provider("header", "Authorization", "Stadia-Auth ", "https://tiles.example.org/1/2/3.png", false);
        assertEquals("https://tiles.example.org/1/2/3.png", keyedUrl(provider, KEY));
        assertEquals("Stadia-Auth fake+key", authorization(provider, KEY));
    }

    @Test
    public void testBasicPlacementSendsKeyAsUser() {
        ApiKeyProvider provider = provider("basic", "user", null, "https://tiles.example.org/1/2/3.png", false);
        assertEquals("https://tiles.example.org/1/2/3.png", keyedUrl(provider, KEY));
        assertEquals("Basic " + Base64.getEncoder().encodeToString("fake+key:".getBytes(StandardCharsets.UTF_8)),
                authorization(provider, KEY));
    }

    @Test
    public void testIsDecodable() throws IOException {
        assertTrue(isDecodable(png()));
        assertFalse(isDecodable("<html>no</html>".getBytes(StandardCharsets.UTF_8)));
        assertFalse(isDecodable(new byte[0]));
        assertFalse(isDecodable(null));
    }

    private static class RecordingFetcher implements Fetcher {
        private final List<String> urls = new ArrayList<>();
        private final List<Response> responses;

        RecordingFetcher(Response... responses) {
            this.responses = new ArrayList<>(List.of(responses));
        }

        public Response fetch(String url, String authorization) {
            urls.add(url);
            return responses.removeFirst();
        }
    }

    @Test
    public void testKeyOptionalProviderComparesWithKeylessTile() throws IOException {
        byte[] tile = png();
        RecordingFetcher fetcher = new RecordingFetcher(new Response(200, tile), new Response(200, tile.clone()));
        ApiKeyProvider provider = provider("query", "apikey", null, "https://tiles.example.org/1/2/3.png", true);
        assertEquals(NOT_ACCEPTED, ApiKeyTester.test(provider, KEY, fetcher).status());
        assertEquals(List.of("https://tiles.example.org/1/2/3.png?apikey=fake%2Bkey", "https://tiles.example.org/1/2/3.png"), fetcher.urls);
    }

    @Test
    public void testKeyRequiredProviderFetchesOnlyKeyedTile() throws IOException {
        RecordingFetcher fetcher = new RecordingFetcher(new Response(200, png()));
        ApiKeyProvider provider = provider("query", "apikey", null, "https://tiles.example.org/1/2/3.png", false);
        assertEquals(OK, ApiKeyTester.test(provider, KEY, fetcher).status());
        assertEquals(1, fetcher.urls.size());
    }

    @Test
    public void testFailedKeylessFetchStillOk() throws IOException {
        RecordingFetcher fetcher = new RecordingFetcher(new Response(200, png()), new Response(503, new byte[0]));
        ApiKeyProvider provider = provider("query", "apikey", null, "https://tiles.example.org/1/2/3.png", true);
        assertEquals(OK, ApiKeyTester.test(provider, KEY, fetcher).status());
    }

    @Test
    public void testRejectedKeySkipsKeylessFetch() {
        RecordingFetcher fetcher = new RecordingFetcher(new Response(401, new byte[0]));
        ApiKeyProvider provider = provider("query", "apikey", null, "https://tiles.example.org/1/2/3.png", true);
        assertEquals(new Result(REJECTED, 401), ApiKeyTester.test(provider, KEY, fetcher));
        assertEquals(1, fetcher.urls.size());
    }

    @Test
    public void testNetworkFailureIsNetworkError() {
        Fetcher failing = (url, authorization) -> {
            throw new IOException("connect timed out");
        };
        ApiKeyProvider provider = provider("query", "apikey", null, "https://tiles.example.org/1/2/3.png", false);
        assertEquals(new Result(NETWORK_ERROR, -1), ApiKeyTester.test(provider, KEY, failing));
    }
}
