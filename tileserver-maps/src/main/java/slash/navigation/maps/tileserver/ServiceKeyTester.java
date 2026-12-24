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

import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;
import slash.common.helpers.SecureXml;
import slash.navigation.maps.tileserver.ApiKeyTester.Fetcher;
import slash.navigation.maps.tileserver.ApiKeyTester.GooglePoster;
import slash.navigation.maps.tileserver.ApiKeyTester.HttpFetcher;
import slash.navigation.maps.tileserver.ApiKeyTester.Response;
import slash.navigation.maps.tileserver.ApiKeyTester.Result;
import slash.navigation.maps.tileserver.ApiKeyTester.Status;

import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static slash.common.io.Transfer.trim;
import static slash.navigation.maps.tileserver.ApiKeyTester.classify;
import static slash.navigation.maps.tileserver.ApiKeyTester.logResult;

/**
 * Checks the Google API key and the GeoNames user name, which look up elevations and addresses and calculate routes. Both services
 * report a wrong key within the XML of an otherwise successful response, unlike the map providers that
 * {@link ApiKeyTester} checks and unlike Google's Routes, Roads and Places APIs, which report it as HTTP status.
 *
 * @author Christian Pesch
 */

public final class ServiceKeyTester {
    private static final String POSITION = "52.52,13.405";
    private static final String ROUTES_URL = "https://routes.googleapis.com/directions/v2:computeRoutes";
    private static final String ROADS_URL = "https://roads.googleapis.com/v1/nearestRoads?points=";
    // the example of Google's documentation; asking for nothing but the id is free
    private static final String PLACES_URL = "https://places.googleapis.com/v1/places/ChIJN1t_tDeuEmsRUsoyG83frY4?fields=id";
    private static final String ROUTES_REQUEST = """
            {"origin": {"location": {"latLng": {"latitude": 52.52, "longitude": 13.405}}},
             "destination": {"location": {"latLng": {"latitude": 52.521, "longitude": 13.41}}},
             "travelMode": "DRIVE"}""";
    // the first message is the one of the error, followed by those of its details
    private static final Pattern JSON_MESSAGE = Pattern.compile("\"message\"\\s*:\\s*\"([^\"\\\\]+)\"");

    private ServiceKeyTester() {
    }

    /**
     * Tests the key over the network; blocks, so never call it on the EDT. A Google key can be valid for only some
     * of the APIs, so this asks all that RouteConverter uses and returns the first failure.
     *
     * @param apiUrl the scheme and host of the Google Maps API
     */
    public static Result testGoogle(String apiUrl, String key) {
        HttpFetcher fetcher = new HttpFetcher();
        return testGoogle(apiUrl, key, fetcher, fetcher);
    }

    static Result testGoogle(String apiUrl, String key, Fetcher fetcher, GooglePoster poster) {
        String suffix = "&key=" + URLEncoder.encode(key, UTF_8);
        Result result = null;
        for (String request : List.of("elevation/xml?locations=", "geocode/xml?latlng=")) {
            String url = apiUrl + "/maps/api/" + request + POSITION + suffix;
            String apiType = request.substring(0, request.indexOf('/'));
            result = fetch(url, key, fetcher, response -> classifyGoogle(apiType, response));
            if (result.status() != Status.OK)
                break;
        }
        if (result.status() == Status.OK)
            result = fetch(key, () -> poster.post(ROUTES_URL, key, "routes.distanceMeters", ROUTES_REQUEST), response -> classifyJson("routes", response));
        if (result.status() == Status.OK)
            result = fetch(key, () -> poster.get(ROADS_URL + POSITION, key), response -> classifyJson("roads", response));
        if (result.status() == Status.OK)
            result = fetch(key, () -> poster.get(PLACES_URL, key), ServiceKeyTester::classifyPlaces);
        logResult("google", result);
        return result;
    }

    /**
     * Tests the user name over the network; blocks, so never call it on the EDT.
     */
    public static Result testGeoNames(String userName) {
        return testGeoNames(userName, new HttpFetcher());
    }

    static Result testGeoNames(String userName, Fetcher fetcher) {
        String url = "http://api.geonames.org/findNearbyPlaceName?lat=52.52&lng=13.405&username=" + URLEncoder.encode(userName, UTF_8);
        Result result = fetch(url, userName, fetcher, ServiceKeyTester::classifyGeoNames);
        logResult("geonames", result);
        return result;
    }

    private interface Classifier {
        Result classify(Response response);
    }

    private interface Request {
        Response execute() throws IOException, InterruptedException;
    }

    private static Result fetch(String url, String key, Fetcher fetcher, Classifier classifier) {
        return fetch(key, () -> fetcher.fetch(url, null), classifier);
    }

    private static Result fetch(String key, Request request, Classifier classifier) {
        try {
            Result result = classifier.classify(request.execute());
            return new Result(result.status(), result.statusCode(), withoutKey(result.message(), key));
        } catch (IOException e) {
            return new Result(Status.NETWORK_ERROR, -1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(Status.NETWORK_ERROR, -1);
        }
    }

    // Google quotes the key in some messages; they are shown to the user, who may share a screenshot
    private static String withoutKey(String message, String key) {
        return message != null ? message.replace(key, "\u2026").replace(URLEncoder.encode(key, UTF_8), "\u2026") : null;
    }

    // a failure without a status in the XML, for example an HTML error page
    private static Result classifyHttp(String prefix, Response response) {
        Result result = classify(response.statusCode(), false, null, null);
        return new Result(result.status(), result.statusCode(), prefix + "HTTP " + response.statusCode());
    }

    static Result classifyGoogle(String apiType, Response response) {
        StatusHandler xml = parse(response.body());
        if (xml == null || xml.status == null)
            return classifyHttp(apiType + ": ", response);

        String message = apiType + ": " + (xml.errorMessage != null ? xml.errorMessage : xml.status);
        return switch (xml.status) {
            case "OK", "ZERO_RESULTS" -> new Result(Status.OK, response.statusCode());
            case "REQUEST_DENIED" -> new Result(Status.REJECTED, response.statusCode(), message);
            case "OVER_QUERY_LIMIT", "OVER_DAILY_LIMIT" -> new Result(Status.OVER_QUOTA, response.statusCode(), message);
            default -> new Result(Status.ERROR, response.statusCode(), message);
        };
    }

    static Result classifyPlaces(Response response) {
        // Google accepted the key even if it retires the place of the test one day
        return response.statusCode() == 404 ? new Result(Status.OK, 404) : classifyJson("places", response);
    }

    static Result classifyJson(String apiType, Response response) {
        if (response.statusCode() == 200)
            return new Result(Status.OK, 200);
        Result result = classifyHttp(apiType + ": ", response);
        Matcher matcher = JSON_MESSAGE.matcher(new String(response.body(), UTF_8));
        return matcher.find() ? new Result(result.status(), result.statusCode(), apiType + ": " + matcher.group(1)) : result;
    }

    // the codes are listed at https://www.geonames.org/export/webservice-exception.html
    static Result classifyGeoNames(Response response) {
        StatusHandler xml = parse(response.body());
        if (xml != null && xml.code == null && response.statusCode() == 200 && "geonames".equals(xml.root))
            return new Result(Status.OK, 200);
        if (xml == null || xml.code == null)
            return classifyHttp("", response);

        return switch (xml.code) {
            // unknown user, or the user has not enabled the web services on the GeoNames account page
            case "10" -> new Result(Status.REJECTED, 10, xml.message);
            // the daily, hourly and weekly limit
            case "18", "19", "20" -> new Result(Status.OVER_QUOTA, Integer.parseInt(xml.code), xml.message);
            default -> new Result(Status.ERROR, parseCode(xml.code, response.statusCode()), xml.message);
        };
    }

    private static int parseCode(String code, int defaultCode) {
        try {
            return Integer.parseInt(code);
        } catch (NumberFormatException e) {
            return defaultCode;
        }
    }

    /**
     * @return the status within the XML, or null if the body is not XML
     */
    private static StatusHandler parse(byte[] body) {
        if (body == null)
            return null;
        StatusHandler handler = new StatusHandler();
        try {
            SecureXml.newSaxParser().parse(new ByteArrayInputStream(body), handler);
            return handler;
        } catch (IOException | ParserConfigurationException | SAXException e) {
            return null;
        }
    }

    /**
     * Collects Google's status and error_message elements below the root, and the attributes of GeoNames' status element.
     */
    private static class StatusHandler extends DefaultHandler {
        private final StringBuilder text = new StringBuilder();
        private int depth;
        private String root, status, errorMessage, code, message;

        public void startElement(String uri, String localName, String qName, Attributes attributes) {
            if (depth++ == 0)
                root = qName;
            else if (depth == 2 && "status".equals(qName)) {
                code = trim(attributes.getValue("value"));
                message = trim(attributes.getValue("message"));
            }
            text.setLength(0);
        }

        public void characters(char[] ch, int start, int length) {
            text.append(ch, start, length);
        }

        public void endElement(String uri, String localName, String qName) {
            if (depth-- == 2) {
                if ("status".equals(qName))
                    status = trim(text.toString());
                else if ("error_message".equals(qName))
                    errorMessage = trim(text.toString());
            }
        }

        // the default prints to System.err
        public void fatalError(SAXParseException e) throws SAXException {
            throw e;
        }
    }
}
