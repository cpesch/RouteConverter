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
import slash.navigation.maps.tileserver.ApiKeyTester.GooglePoster;
import slash.navigation.maps.tileserver.ApiKeyTester.Response;
import slash.navigation.maps.tileserver.ApiKeyTester.Result;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.ERROR;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.NETWORK_ERROR;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.OK;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.OVER_QUOTA;
import static slash.navigation.maps.tileserver.ApiKeyTester.Status.REJECTED;
import static slash.navigation.maps.tileserver.ServiceKeyTester.testGeoNames;

public class ServiceKeyTesterTest {
    private static final String KEY = "fake+key";
    private static final String GOOGLE = "https://maps.example.org";

    private final List<String> urls = new ArrayList<>();

    private Fetcher fetcher(Response... responses) {
        List<Response> remaining = new ArrayList<>(List.of(responses));
        return (url, authorization) -> {
            urls.add(url);
            return remaining.removeFirst();
        };
    }

    private static Response response(int statusCode, String body) {
        return new Response(statusCode, body.getBytes(UTF_8));
    }

    private static Response google(String status, String errorMessage) {
        // the nested status must not be mistaken for the one of the response
        return response(200, "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<ElevationResponse>\n <status>" + status + "</status>\n" +
                (errorMessage != null ? " <error_message>" + errorMessage + "</error_message>\n" : "") +
                " <result><status>nested</status></result>\n</ElevationResponse>\n");
    }

    private static Response geoNames(int statusCode, String message, int code) {
        return response(statusCode, "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n<geonames>\n" +
                "    <status message=\"" + message + "\" value=\"" + code + "\"/>\n</geonames>\n");
    }

    private static final Response ROUTE = response(200, "{\"routes\": [{\"distanceMeters\": 420}]}");

    private static final Response ROAD = response(200, "{\"snappedPoints\": [{\"placeId\": \"invented\"}]}");

    private static final Response PLACE = response(200, "{\"id\": \"invented\"}");

    private static GooglePoster poster(Response response) {
        return new GooglePoster() {
            public Response post(String url, String key, String fieldMask, String json) {
                return response;
            }

            public Response get(String url, String key) {
                return response;
            }
        };
    }

    private static Result testGoogle(String apiUrl, String key, Fetcher fetcher) {
        return ServiceKeyTester.testGoogle(apiUrl, key, fetcher, poster(ROUTE));
    }

    private Result testRoutes(Response response) {
        return ServiceKeyTester.testGoogle(GOOGLE, KEY, fetcher(google("OK", null), google("OK", null)), poster(response));
    }

    private Result testPlaces(Response response) {
        return ServiceKeyTester.testGoogle(GOOGLE, KEY, fetcher(google("OK", null), google("OK", null)), new GooglePoster() {
            public Response post(String url, String key, String fieldMask, String json) {
                return ROUTE;
            }

            public Response get(String url, String key) {
                return url.contains("places") ? response : ROAD;
            }
        });
    }

    private Result testRoads(Response response) {
        return ServiceKeyTester.testGoogle(GOOGLE, KEY, fetcher(google("OK", null), google("OK", null)), new GooglePoster() {
            public Response post(String url, String key, String fieldMask, String json) {
                return ROUTE;
            }

            public Response get(String url, String key) {
                return response;
            }
        });
    }

    @Test
    public void googleKeyIsSentToTheNewerApisAsHeaderOnly() {
        List<String> posts = new ArrayList<>();
        List<String> gets = new ArrayList<>();
        assertEquals(new Result(OK, 200), ServiceKeyTester.testGoogle(GOOGLE, KEY,
                fetcher(google("OK", null), google("OK", null)), new GooglePoster() {
                    public Response post(String url, String key, String fieldMask, String json) {
                        posts.addAll(List.of(url, key));
                        assertFalse(json.contains(KEY));
                        return ROUTE;
                    }

                    public Response get(String url, String key) {
                        gets.addAll(List.of(url, key));
                        return url.contains("roads") ? ROAD : PLACE;
                    }
                }));
        assertEquals(List.of("https://routes.googleapis.com/directions/v2:computeRoutes", KEY), posts);
        // the key must not show up in the URL, only as the second, header-carried argument
        assertEquals(List.of("https://roads.googleapis.com/v1/nearestRoads?points=52.52,13.405", KEY,
                "https://places.googleapis.com/v1/places/ChIJN1t_tDeuEmsRUsoyG83frY4?fields=id", KEY), gets);
    }

    @Test
    public void googleKeyWithoutRoutesApiNamesIt() {
        assertEquals(new Result(REJECTED, 403, "routes: Routes API has not been used in project 1 before or it is disabled."),
                testRoutes(response(403, "{\n \"error\": {\n  \"code\": 403,\n  \"message\": \"Routes API has not been used in project 1 before or it is disabled.\",\n" +
                        "  \"details\": [{\"message\": \"another\"}]}}")));
        assertEquals(new Result(REJECTED, 400, "routes: API key not valid."),
                testRoutes(response(400, "{\"error\": {\"message\": \"API key not valid.\"}}")));
        assertEquals(new Result(REJECTED, 403, "routes: Consumer 'api_key:\u2026'"),
                testRoutes(response(403, "{\"error\": {\"message\": \"Consumer 'api_key:fake+key'\"}}")));
    }

    @Test
    public void googleRoutesLimitAndErrors() {
        assertEquals(new Result(OVER_QUOTA, 429, "routes: HTTP 429"), testRoutes(response(429, "")));
        assertEquals(new Result(ERROR, 500, "routes: HTTP 500"), testRoutes(response(500, "<html>")));
    }

    @Test
    public void googleKeyWithoutRoadsApiNamesIt() {
        assertEquals(new Result(REJECTED, 403, "roads: Permission denied on the service."),
                testRoads(response(403, "{\"error\": {\"message\": \"Permission denied on the service.\"}}")));
    }

    @Test
    public void googleKeyWithoutPlacesApiNamesIt() {
        assertEquals(new Result(REJECTED, 403, "places: Permission denied on the service."),
                testPlaces(response(403, "{\"error\": {\"message\": \"Permission denied on the service.\"}}")));
    }

    @Test
    public void googleKeyIsOkWhenThePlaceOfTheTestIsGone() {
        assertEquals(OK, testPlaces(response(404, "{}")).status());
    }

    @Test
    public void googleKeyIsOkWhenAllApisAcceptIt() {
        assertEquals(new Result(OK, 200), testGoogle(GOOGLE, KEY, fetcher(google("OK", null), google("ZERO_RESULTS", null))));
        assertEquals(List.of(
                "https://maps.example.org/maps/api/elevation/xml?locations=52.52,13.405&key=fake%2Bkey",
                "https://maps.example.org/maps/api/geocode/xml?latlng=52.52,13.405&key=fake%2Bkey"), urls);
    }

    @Test
    public void googleKeyIsRejectedWithinASuccessfulResponse() {
        assertEquals(new Result(REJECTED, 200, "elevation: The provided API key is invalid."),
                testGoogle(GOOGLE, KEY, fetcher(google("REQUEST_DENIED", "The provided API key is invalid. "))));
        assertEquals(1, urls.size());
    }

    @Test
    public void googleKeyForOnlyOneApiNamesTheOther() {
        assertEquals(new Result(REJECTED, 200, "geocode: This API is not activated"),
                testGoogle(GOOGLE, KEY, fetcher(google("OK", null), google("REQUEST_DENIED", "This API is not activated"))));
    }

    @Test
    public void googleLimitsAreOverQuota() {
        assertEquals(OVER_QUOTA, testGoogle(GOOGLE, KEY, fetcher(google("OVER_QUERY_LIMIT", null))).status());
        assertEquals(OVER_QUOTA, testGoogle(GOOGLE, KEY, fetcher(google("OVER_DAILY_LIMIT", null))).status());
    }

    @Test
    public void googleOtherAnswersAreErrors() {
        assertEquals(new Result(ERROR, 200, "elevation: UNKNOWN_ERROR"), testGoogle(GOOGLE, KEY, fetcher(google("UNKNOWN_ERROR", null))));
        assertEquals(new Result(ERROR, 500, "elevation: HTTP 500"), testGoogle(GOOGLE, KEY, fetcher(response(500, "<html><p>broken</html>"))));
        assertEquals(new Result(ERROR, 200, "elevation: HTTP 200"), testGoogle(GOOGLE, KEY, fetcher(response(200, ""))));
    }

    @Test
    public void messageNeverShowsTheKey() {
        assertEquals("elevation: Consumer 'api_key:\u2026' (\u2026) has been suspended", testGoogle(GOOGLE, KEY,
                fetcher(google("REQUEST_DENIED", "Consumer 'api_key:fake+key' (fake%2Bkey) has been suspended"))).message());
    }

    @Test
    public void googleRejectionWithoutXmlNamesTheHttpStatus() {
        assertEquals(new Result(REJECTED, 403, "elevation: HTTP 403"),
                testGoogle(GOOGLE, KEY, fetcher(response(403, "<html><p>Forbidden</html>"))));
    }

    @Test
    public void geoNamesUserIsOk() {
        assertEquals(new Result(OK, 200), testGeoNames("a user", fetcher(response(200,
                "<geonames><geoname><name>Berlin</name><status value=\"10\"/></geoname></geonames>"))));
        assertEquals(List.of("http://api.geonames.org/findNearbyPlaceName?lat=52.52&lng=13.405&username=a+user"), urls);
    }

    @Test
    public void geoNamesUnknownUserIsRejected() {
        assertEquals(new Result(REJECTED, 10, "invalid user"), testGeoNames("nobody", fetcher(geoNames(200, "invalid user", 10))));
        assertEquals(new Result(REJECTED, 10, "invalid user"), testGeoNames("nobody", fetcher(geoNames(401, "invalid user", 10))));
    }

    @Test
    public void geoNamesLimitsAreOverQuota() {
        for (int code : new int[]{18, 19, 20})
            assertEquals(new Result(OVER_QUOTA, code, "limit"), testGeoNames("user", fetcher(geoNames(200, "limit", code))));
    }

    @Test
    public void geoNamesOtherAnswersAreErrors() {
        assertEquals(new Result(ERROR, 22, "overloaded"), testGeoNames("user", fetcher(geoNames(200, "overloaded", 22))));
        // for example the login page of a hotel network
        assertEquals(new Result(ERROR, 200, "HTTP 200"), testGeoNames("user", fetcher(response(200, "<html><body>Login</body></html>"))));
        assertEquals(new Result(REJECTED, 401, "HTTP 401"), testGeoNames("user", fetcher(response(401, "ERR:10:invalid user"))));
    }

    @Test
    public void networkFailureIsNetworkError() {
        Fetcher failing = (url, authorization) -> {
            throw new IOException("connect timed out");
        };
        assertEquals(new Result(NETWORK_ERROR, -1), testGoogle(GOOGLE, KEY, failing));
        assertEquals(new Result(NETWORK_ERROR, -1), testGeoNames("user", failing));
    }
}
