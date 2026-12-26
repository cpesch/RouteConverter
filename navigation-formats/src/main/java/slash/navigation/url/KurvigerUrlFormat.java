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
import slash.navigation.base.Wgs84Position;
import slash.navigation.base.Wgs84Route;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.lang.Math.max;
import static slash.common.io.Transfer.*;
import static slash.navigation.base.RouteCalculations.asWgs84Position;
import static slash.navigation.base.RouteCharacteristics.Route;

/**
 * Reads and writes Kurviger URLs from/to files.
 *
 * @author Christian Pesch
 */

public class KurvigerUrlFormat extends BaseUrlParsingFormat {
    private static final Logger log = Logger.getLogger(KurvigerUrlFormat.class.getName());
    private static final Preferences preferences = Preferences.userNodeForPackage(KurvigerUrlFormat.class);
    private static final Pattern URL_PATTERN = Pattern.compile(
            ".*https?://(?:www\\.)?kurviger\\.(?:de|com)/(?:[a-z]{2}/)?(?:plan/?)?\\?(?=(?:\\S*&)?point=)(\\S+).*");
    private static final Pattern SHORTCUT_URL_LINE_PATTERN = Pattern.compile("(?im)^URL=(.*)$");
    private static final Pattern SHORT_URL_PATTERN = Pattern.compile("https?://(?:www\\.)?kurv\\.gr/([A-Za-z0-9]+)");
    private static final Pattern POSITION_PATTERN = Pattern.compile("\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)");

    private GoogleMapsUrlFormat.RedirectResolver redirectResolver = GoogleMapsUrlFormat.HTTP_HEAD_REDIRECT_RESOLVER;

    void setRedirectResolver(GoogleMapsUrlFormat.RedirectResolver redirectResolver) {
        this.redirectResolver = redirectResolver;
    }

    public String getExtension() {
        return ".url";
    }

    public String getName() {
        return "Kurviger URL (*" + getExtension() + ")";
    }

    public int getMaximumPositionCount() {
        return preferences.getInt("maximumKurvigerUrlPositionCount", 100);
    }

    protected List<Wgs84Position> parsePositions(Map<String, List<String>> parameters) {
        List<Wgs84Position> result = new ArrayList<>();
        if (parameters == null)
            return result;

        List<String> points = parameters.get("point");
        if (points == null)
            return result;

        for (int i = 0; i < points.size(); i++) {
            Wgs84Position position = parsePosition(points.get(i), parseDescription(parameters, i));
            if (position != null)
                result.add(position);
        }
        return result;
    }

    private Wgs84Position parsePosition(String data, String description) {
        Matcher matcher = POSITION_PATTERN.matcher(data);
        if (!matcher.lookingAt())
            return null;

        Double latitude = parseDouble(matcher.group(1));
        Double longitude = parseDouble(matcher.group(2));
        return asWgs84Position(longitude, latitude, description);
    }

    private static String parseDescription(Map<String, List<String>> parameters, int index) {
        String name = trim(getParameter(parameters, "pname." + index));
        if (name != null)
            return name;
        return trim(getParameter(parameters, "padr." + index));
    }

    private static String parseRouteName(Map<String, List<String>> parameters) {
        return trim(getParameter(parameters, "document_title"));
    }

    private static String getParameter(Map<String, List<String>> parameters, String key) {
        List<String> values = parameters.get(key);
        return values != null && !values.isEmpty() ? values.get(0) : null;
    }

    protected void processURL(String url, String encoding, ParserContext<Wgs84Route> context) {
        if (url.startsWith("SHORTLINK:")) {
            String shortUrl = url.substring(10);
            String location;
            try {
                location = redirectResolver.resolveLocation(shortUrl);
            } catch (IOException e) {
                log.warning("Cannot resolve redirect for " + shortUrl + ": " + e);
                return;
            }
            if (location == null)
                return;

            String query = findFullLinkQuery(location);
            if (query != null)
                processURL(query, encoding, context);
            return;
        }

        Map<String, List<String>> parameters = parseURLParameters(url, encoding);
        if (parameters == null)
            return;

        List<Wgs84Position> positions = parsePositions(parameters);
        if (!positions.isEmpty())
            context.appendRoute(createRoute(Route, parseRouteName(parameters), positions));
    }

    private static String findFullLinkQuery(String url) {
        Matcher matcher = URL_PATTERN.matcher(url);
        return matcher.matches() ? trim(matcher.group(1)) : null;
    }

    protected String findURL(String text) {
        // the URL= line of a .url file ends the link: joining it with the next line would corrupt the last name
        Matcher lineMatcher = SHORTCUT_URL_LINE_PATTERN.matcher(text);
        if (lineMatcher.find()) {
            String query = findFullLinkQuery(replaceLineFeeds(lineMatcher.group(1), ""));
            if (query != null)
                return query;
        }

        String query = findFullLinkQuery(replaceLineFeeds(text, ""));
        if (query != null)
            return query;

        Matcher shortUrlMatcher = SHORT_URL_PATTERN.matcher(text);
        if (shortUrlMatcher.find())
            return "SHORTLINK:" + shortUrlMatcher.group(0);

        return null;
    }

    String createURL(List<Wgs84Position> positions, int startIndex, int endIndex) {
        StringBuilder buffer = new StringBuilder("https://kurviger.com/?");
        for (int i = startIndex; i < endIndex; i++) {
            Wgs84Position position = positions.get(i);
            String longitude = position.getLongitude() != null ? formatDoubleAsString(position.getLongitude(), 6) : null;
            String latitude = position.getLatitude() != null ? formatDoubleAsString(position.getLatitude(), 6) : null;
            if (longitude != null && latitude != null)
                buffer.append("point=").append(latitude).append(",").append(longitude);
            if (i < endIndex - 1)
                buffer.append("&");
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
