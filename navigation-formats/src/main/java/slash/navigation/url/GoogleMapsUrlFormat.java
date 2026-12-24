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

package slash.navigation.url;

import slash.navigation.base.BaseUrlParsingFormat;
import slash.navigation.base.ParserContext;
import slash.navigation.base.RouteComments;
import slash.navigation.base.Wgs84Position;
import slash.navigation.base.Wgs84Route;
import slash.navigation.rest.Head;

import java.io.IOException;
import java.io.PrintWriter;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.StringTokenizer;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.lang.Math.max;
import static java.util.Collections.singletonList;
import static slash.common.io.Transfer.*;
import static slash.navigation.base.RouteCalculations.asWgs84Position;
import static slash.navigation.base.RouteCharacteristics.Route;

/**
 * Reads and writes Google Maps URLs from/to files.
 *
 * @author Christian Pesch
 */

public class GoogleMapsUrlFormat extends BaseUrlParsingFormat {
    private static final Logger log = Logger.getLogger(GoogleMapsUrlFormat.class.getName());
    private static final Preferences preferences = Preferences.userNodeForPackage(GoogleMapsUrlFormat.class);
    private static final Pattern URL_PATTERN = Pattern.compile(".*http[s]?://.+\\.google\\..+/maps([^\\s]+).*");
    private static final LinearUrlFinder URL_FINDER = new LinearUrlFinder(URL_PATTERN, ".google.", 1, "/maps");
    private static final Pattern BOOKMARK_PATTERN = Pattern.compile(".*InternetShortcut(.+)IconFile.*");
    private static final Pattern PLAIN_POSITION_PATTERN = Pattern.compile("(\\s*[-|\\d|\\.]+\\s*),(\\s*[-|\\d|\\.]+\\s*)");
    private static final Pattern COMMENT_POSITION_PATTERN = Pattern.
            compile("(" + WHITE_SPACE + ".*?" + WHITE_SPACE + ")" +
                    "(@?(" + WHITE_SPACE + "[-|\\d|\\.]+" + WHITE_SPACE + ")," +
                    "(" + WHITE_SPACE + "[-|\\d|\\.]+" + WHITE_SPACE + "))?");
    private static final String DESTINATION_SEPARATOR = "to:";
    private static final Pattern SHORT_URL_PATTERN = Pattern.compile(".*(http[s]?://(?:maps\\.app\\.goo\\.gl|goo\\.gl/maps)/[^\\s]+).*");
    private static final int MAX_REDIRECT_HOPS = 5;
    private static final Pattern PLACE_COORDINATE_PATTERN = Pattern.compile(".*?!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+).*");
    private static final Pattern DATA_TOKEN_PATTERN = Pattern.compile("(\\d+)([a-z])(.*)", Pattern.DOTALL);

    interface RedirectResolver {
        String resolveLocation(String url) throws IOException;
    }

    private static final RedirectResolver HTTP_HEAD_REDIRECT_RESOLVER = url -> {
        Head head = new Head(url);
        head.disableRedirectHandling();
        head.executeAsString();
        int status = head.getStatusCode();
        return status >= 300 && status < 400 ? head.getLocationHeader() : null;
    };

    interface ListFetcher {
        Wgs84Route fetch(String listId);
    }

    private ListFetcher listFetcher = listId -> GoogleMapsListClient.fetchList(listId, this);

    void setListFetcher(ListFetcher listFetcher) {
        this.listFetcher = listFetcher;
    }

    public String getExtension() {
        return ".url";
    }

    public String getName() {
        return "Google Maps URL (*" + getExtension() + ")";
    }

    public int getMaximumPositionCount() {
        return preferences.getInt("maximumGoogleMapsUrlPositionCount", 15);
    }

    public boolean isParseableUrl(String url) {
        String found = internalFindUrl(url);
        return found != null && (found.startsWith("?") || found.startsWith("/dir/") ||
                found.startsWith("/place/") || found.startsWith("SHORTLINK:") ||
                GoogleMapsListClient.extractListId(found) != null);
    }

    public static boolean isGoogleMapsProfileUrl(URL url) {
        String found = internalFindUrl(url.toExternalForm());
        return found != null && found.startsWith("/ms?");
    }

    private static String internalFindUrl(String text) {
        text = replaceLineFeeds(text, "&");
        Matcher shortUrlMatcher = SHORT_URL_PATTERN.matcher(text);
        if (shortUrlMatcher.matches())
            return "SHORTLINK:" + shortUrlMatcher.group(1);
        Matcher bookmarkMatcher = BOOKMARK_PATTERN.matcher(text);
        if (bookmarkMatcher.matches())
            text = bookmarkMatcher.group(1);
        String path = URL_FINDER.find(text);
        return path == null ? null : trim(path);
    }

    protected void processURL(String url, String encoding, ParserContext<Wgs84Route> context) {
        if (url.startsWith("SHORTLINK:")) {
            String shortUrl = url.substring(10);
            String resolved = resolveShortUrl(shortUrl, HTTP_HEAD_REDIRECT_RESOLVER);
            if (resolved == null || resolved.equals(shortUrl))
                return;
            String innerFound = internalFindUrl(resolved);
            if (innerFound != null)
                processURL(innerFound, encoding, context);
        } else {
            String listId = GoogleMapsListClient.extractListId(url);
            if (listId != null) {
                Wgs84Route route = listFetcher.fetch(listId);
                if (route != null)
                    context.appendRoute(route);
            } else if (url.startsWith("/dir/")) {
                String path = url.substring(5);
                List<Wgs84Position> positions = parsePositions(path);
                if (!positions.isEmpty())
                    context.appendRoute(createRoute(Route, createRouteName(positions, parseTravelMode(path)), positions));
            } else if (url.startsWith("/place/")) {
                Wgs84Position position = parsePlacePosition(url.substring(7));
                if (position != null)
                    context.appendRoute(createRoute(Route, null, singletonList(position)));
            } else
                super.processURL(url, encoding, context);
        }
    }

    String resolveShortUrl(String url, RedirectResolver resolver) {
        String current = url;
        for (int hop = 0; hop < MAX_REDIRECT_HOPS; hop++) {
            String location;
            try {
                location = resolver.resolveLocation(current);
            } catch (IOException e) {
                log.warning("Cannot resolve redirect for " + current + ": " + e);
                return null;
            }
            if (location == null)
                return current;
            current = location;
        }
        log.warning("Too many redirects resolving " + url);
        return null;
    }

    Wgs84Position parsePlacePosition(String url) {
        int slash = url.indexOf('/');
        String namePart = slash == -1 ? url : url.substring(0, slash);
        String name = trim(decodeUri(namePart));
        Matcher matcher = PLACE_COORDINATE_PATTERN.matcher(url);
        Double latitude = null, longitude = null;
        if (matcher.matches()) {
            latitude = parseDouble(matcher.group(1));
            longitude = parseDouble(matcher.group(2));
        }
        Wgs84Position position = asWgs84Position(longitude, latitude, name);
        if (!position.hasCoordinates())
            position.setOrigin(GoogleMapsPlace.fromUrl(url));
        return position;
    }

    List<Wgs84Position> parsePositions(String url) {
        List<String> segments = pathStopSegments(url);
        DirectionsData directions = parseDirectionsData(url, segments.size());

        List<Wgs84Position> result = new ArrayList<>();
        for (int i = 0; i < segments.size(); i++) {
            String segment = segments.get(i);
            Double longitude = null, latitude = null;
            String description = decodeUri(segment);

            if (PLAIN_POSITION_PATTERN.matcher(segment).matches()) {
                Wgs84Position plainPosition = parsePlainPosition(segment);
                longitude = plainPosition.getLongitude();
                latitude = plainPosition.getLatitude();
                description = null;
            }

            Stop stop = directions != null ? directions.stops.get(i) : null;
            if (stop != null && stop.longitude != null && stop.latitude != null) {
                longitude = stop.longitude;
                latitude = stop.latitude;
            }

            result.add(asWgs84Position(longitude, latitude, description));

            if (stop != null) {
                for (double[] via : stop.vias)
                    result.add(asWgs84Position(via[0], via[1], null));
            }
        }
        return result;
    }

    String parseTravelMode(String url) {
        List<String> segments = pathStopSegments(url);
        DirectionsData directions = parseDirectionsData(url, segments.size());
        return directions != null ? directions.travelMode : null;
    }

    static String createRouteName(List<Wgs84Position> positions, String travelMode) {
        return travelMode != null ? RouteComments.createRouteName(positions) + " (" + travelMode + ")" : null;
    }

    private static List<String> pathStopSegments(String url) {
        List<String> result = new ArrayList<>();
        for (String segment : url.split("/")) {
            if (segment.startsWith("@") || segment.startsWith("data"))
                break;
            result.add(segment);
        }
        return result;
    }

    private static String extractDataSection(String url) {
        for (String segment : url.split("/")) {
            if (segment.startsWith("data=")) {
                String data = segment.substring(5);
                int questionMark = data.indexOf('?');
                return questionMark != -1 ? data.substring(0, questionMark) : data;
            }
        }
        return null;
    }

    private static DirectionsData parseDirectionsData(String url, int pathStopCount) {
        String data = extractDataSection(url);
        if (data == null)
            return null;

        List<DataToken> topLevel = parseDataTokens(data);
        if (topLevel == null)
            return null;

        DataToken directionsBlock = findDirectionsBlock(topLevel);
        if (directionsBlock == null) {
            log.fine("No directions block found in Google Maps data= blob '" + data + "'");
            return null;
        }

        List<Stop> stops = new ArrayList<>();
        String travelMode = null;
        for (DataToken child : directionsBlock.children) {
            if (child.field == 1 && child.type == 'm')
                stops.add(toStop(child));
            else if (child.field == 3 && child.type == 'e')
                travelMode = parseTravelModeName(child.value);
        }

        if (stops.size() != pathStopCount) {
            log.fine("Google Maps data= blob '" + data + "' has " + stops.size() +
                    " stops, but path has " + pathStopCount + " segments");
            return null;
        }

        DirectionsData result = new DirectionsData();
        result.stops = stops;
        result.travelMode = travelMode;
        return result;
    }

    private static DataToken findDirectionsBlock(List<DataToken> topLevel) {
        for (DataToken token : topLevel) {
            if (token.field == 4 && token.type == 'm' && !token.children.isEmpty()) {
                DataToken first = token.children.get(0);
                if (first.field == 4 && first.type == 'm')
                    return first;
            }
        }
        return null;
    }

    private static Stop toStop(DataToken stopToken) {
        Stop stop = new Stop();
        for (DataToken child : stopToken.children) {
            if (child.field == 2 && child.type == 'm') {
                double[] coordinate = toCoordinate(child);
                if (coordinate != null) {
                    stop.longitude = coordinate[0];
                    stop.latitude = coordinate[1];
                }
            } else if (child.field == 3 && child.type == 'm') {
                for (DataToken viaChild : child.children) {
                    if (viaChild.field == 1 && viaChild.type == 'm') {
                        double[] coordinate = toCoordinate(viaChild);
                        if (coordinate != null)
                            stop.vias.add(coordinate);
                    }
                }
            }
        }
        return stop;
    }

    private static double[] toCoordinate(DataToken coordinateBlock) {
        Double longitude = null, latitude = null;
        for (DataToken child : coordinateBlock.children) {
            if (child.field == 1 && child.type == 'd')
                longitude = parseDouble(child.value, false);
            else if (child.field == 2 && child.type == 'd')
                latitude = parseDouble(child.value, false);
        }
        return longitude != null && latitude != null ? new double[]{longitude, latitude} : null;
    }

    private static String parseTravelModeName(String code) {
        switch (code) {
            case "0":
                return "car";
            case "1":
                return "bicycle";
            case "2":
                return "walking";
            case "3":
                return "transit";
            default:
                return null;
        }
    }

    private static List<DataToken> parseDataTokens(String data) {
        List<String> raw = new ArrayList<>();
        for (String part : data.split("!")) {
            if (!part.isEmpty())
                raw.add(part);
        }
        try {
            int[] index = {0};
            List<DataToken> result = parseDataTokenSiblings(raw, index, raw.size());
            if (index[0] != raw.size())
                throw new IllegalStateException("leftover tokens in " + data);
            return result;
        } catch (IllegalStateException e) {
            log.fine("Cannot parse Google Maps data= blob '" + data + "': " + e);
            return null;
        }
    }

    private static List<DataToken> parseDataTokenSiblings(List<String> raw, int[] index, int end) {
        List<DataToken> result = new ArrayList<>();
        while (index[0] < end)
            result.add(parseDataToken(raw, index));
        if (index[0] != end)
            throw new IllegalStateException("malformed token nesting");
        return result;
    }

    private static DataToken parseDataToken(List<String> raw, int[] index) {
        String rawToken = raw.get(index[0]);
        Matcher matcher = DATA_TOKEN_PATTERN.matcher(rawToken);
        if (!matcher.matches())
            throw new IllegalStateException("malformed token '" + rawToken + "'");

        int field;
        try {
            field = Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            throw new IllegalStateException("field number out of range in '" + rawToken + "'");
        }
        char type = matcher.group(2).charAt(0);
        String value = matcher.group(3);
        index[0]++;

        DataToken token = new DataToken(field, type, value);
        if (type == 'm') {
            int count;
            try {
                count = Integer.parseInt(value);
            } catch (NumberFormatException e) {
                throw new IllegalStateException("non-numeric m count in '" + rawToken + "'");
            }
            int childEnd = index[0] + count;
            if (count < 0 || childEnd > raw.size())
                throw new IllegalStateException("m count runs past end in '" + rawToken + "'");
            token.children.addAll(parseDataTokenSiblings(raw, index, childEnd));
        }
        return token;
    }

    private static final class DataToken {
        final int field;
        final char type;
        final String value;
        final List<DataToken> children = new ArrayList<>();

        DataToken(int field, char type, String value) {
            this.field = field;
            this.type = type;
            this.value = value;
        }
    }

    private static final class Stop {
        Double longitude;
        Double latitude;
        final List<double[]> vias = new ArrayList<>();
    }

    private static final class DirectionsData {
        List<Stop> stops;
        String travelMode;
    }

    protected String findURL(String text) {
        return internalFindUrl(text);
    }

    Wgs84Position parsePlainPosition(String coordinates) {
        Matcher matcher = PLAIN_POSITION_PATTERN.matcher(coordinates);
        if (!matcher.matches())
            throw new IllegalArgumentException("'" + coordinates + "' does not match");
        Double latitude = parseDouble(matcher.group(1));
        Double longitude = parseDouble(matcher.group(2));
        return asWgs84Position(longitude, latitude);
    }

    Wgs84Position parseCommentPosition(String position) {
        Matcher matcher = COMMENT_POSITION_PATTERN.matcher(position);
        if (!matcher.matches())
            throw new IllegalArgumentException("'" + position + "' does not match");
        String comment = trim(matcher.group(1));
        Double latitude = parseDouble(matcher.group(3));
        Double longitude = parseDouble(matcher.group(4));
        return asWgs84Position(longitude, latitude, comment);
    }

    List<Wgs84Position> parseDestinationPositions(String destinationComments) {
        List<Wgs84Position> result = new ArrayList<>();
        int startIndex = 0;
        while (startIndex < destinationComments.length()) {
            int endIndex = destinationComments.indexOf(DESTINATION_SEPARATOR, startIndex);
            if (endIndex == -1)
                endIndex = destinationComments.length();
            String position = destinationComments.substring(startIndex, endIndex);
            result.add(parseCommentPosition(position));
            startIndex = endIndex + 3 /* DESTINATION_SEPARATOR */;
        }
        return result;
    }

    List<Wgs84Position> extractGeocodePositions(List<Wgs84Position> positions) {
        List<Wgs84Position> result = new ArrayList<>(positions);
        for (int i = result.size() - 1; i >= 0; i--) {
            Wgs84Position position = result.get(i);
            if (trim(position.getDescription()) == null)
                result.remove(i);
        }
        return result;
    }

    protected List<Wgs84Position> parsePositions(Map<String, List<String>> parameters) {
        List<Wgs84Position> result = new ArrayList<>();
        if (parameters == null)
            return result;

        // ignore ll and sll parameters as they contain positions far off the route

        List<String> startPositions = parameters.get("saddr");
        if (startPositions != null) {
            for (String startComment : startPositions) {
                result.add(parseCommentPosition(startComment));
            }
        }

        List<String> destinationPositions = parameters.get("daddr");
        if(destinationPositions != null) {
            for (String destinationPosition : destinationPositions) {
                result.addAll(parseDestinationPositions(destinationPosition));
            }

            List<String> geocode = parameters.get("geocode");
            if(geocode != null && !geocode.isEmpty() && !result.isEmpty()) {
                List<Wgs84Position> geocodePositions = extractGeocodePositions(result);
                StringTokenizer tokenizer = new StringTokenizer(geocode.get(0), ",;");
                int positionIndex = 0;
                while(tokenizer.hasMoreTokens() && positionIndex < geocodePositions.size()) {
                    tokenizer.nextToken();
                    if (tokenizer.hasMoreTokens()) {
                        try {
                            Double latitude = parseDouble(tokenizer.nextToken());
                            if (tokenizer.hasMoreTokens()) {
                                Double longitude = parseDouble(tokenizer.nextToken());
                                Wgs84Position position = geocodePositions.get(positionIndex++);
                                position.setLongitude(longitude);
                                position.setLatitude(latitude);
                            }
                        }
                        catch (NumberFormatException e) {
                           log.warning("Cannot parse tokens from " + geocode.get(0));
                        }
                    }
                }
            }
        }

        if (result.isEmpty()) {
            List<String> queryPositions = parameters.get("q");
            if (queryPositions != null) {
                for (String q : queryPositions) {
                    result.add(parseQueryPosition(q));
                }
            }
        }
        return result;
    }

    Wgs84Position parseQueryPosition(String q) {
        String trimmed = trim(q);
        if (PLAIN_POSITION_PATTERN.matcher(trimmed).matches())
            return parsePlainPosition(trimmed);
        return asWgs84Position(null, null, trimmed);
    }

    String createURL(List<Wgs84Position> positions, int startIndex, int endIndex) {
        StringBuilder buffer = new StringBuilder("https://maps.google.com/maps?ie=UTF8&");
        for (int i = startIndex; i < endIndex; i++) {
            Wgs84Position position = positions.get(i);
            String longitude = position.getLongitude() != null ? formatDoubleAsString(position.getLongitude(), 6) : null;
            String latitude = position.getLatitude() != null ? formatDoubleAsString(position.getLatitude(), 6) : null;
            String comment = encodeDescription(trim(position.getDescription()));
            if (i == startIndex) {
                buffer.append("saddr=").append(comment);
                if(longitude != null && latitude != null)
                    buffer.append("%40").append(latitude).append(",").append(longitude);
                if (endIndex > startIndex + 1)
                    buffer.append("&daddr=");
            } else {
                if (i > startIndex + 1 && i < endIndex)
                    buffer.append("+").append(DESTINATION_SEPARATOR);
                buffer.append(comment);
                if(longitude != null && latitude != null)
                    buffer.append("%40").append(latitude).append(",").append(longitude);
            }
        }
        return buffer.toString();
    }

    public void write(Wgs84Route route, PrintWriter writer, int startIndex, int endIndex) {
        List<Wgs84Position> positions = route.getPositions();
        writer.println("[InternetShortcut]");
        // idea from forum: add start point from previous route section since your not at the
        // last position of the previous segment heading for the first position of the next segment
        startIndex = max(startIndex - 1, 0);
        writer.println("URL=" + createURL(positions, startIndex, endIndex));
        writer.println();
    }
}
