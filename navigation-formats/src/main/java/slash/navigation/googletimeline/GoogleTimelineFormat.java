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
package slash.navigation.googletimeline;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import slash.common.type.CompactCalendar;
import slash.common.type.ISO8601;
import slash.navigation.base.*;
import slash.navigation.common.NavigationPosition;

import java.io.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.Calendar.DAY_OF_MONTH;
import static java.util.Calendar.MONTH;
import static java.util.Calendar.YEAR;
import static java.util.Collections.sort;
import static java.util.Locale.ROOT;
import static slash.common.io.Transfer.UTF8_ENCODING;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;

/**
 * Reads Google Maps Timeline on-device exports (location-history.json / Timeline.json)
 * as well as Google Takeout Location History exports (Records.json / Semantic Location
 * History). Supports the iOS (bare array), Android (semanticSegments wrapper), Takeout
 * Records (locations array) and Takeout Semantic Location History (timelineObjects array)
 * shapes.
 *
 * @author Christian Pesch
 */
public class GoogleTimelineFormat extends SimpleFormat<Wgs84Route> {
    private static final Logger log = Logger.getLogger(GoogleTimelineFormat.class.getName());
    private static final Preferences preferences = Preferences.userNodeForPackage(GoogleTimelineFormat.class);

    private static final String GEO_PREFIX = "geo:";
    private static final Pattern COORDINATE_PATTERN = Pattern.compile("(-?\\d+\\.\\d+)°?,?\\s*(-?\\d+\\.\\d+)°?");

    // Calendar-day grouping is an artifact of the export, not of the trip: an overnight
    // stay splits one continuous track at midnight even though the last point of one day
    // and the first point of the next are (almost) the same place. Bridge that gap instead
    // of emitting two routes that visibly touch. Hidden preference, no Options dialog UI:
    // set with Preferences.userNodeForPackage(GoogleTimelineFormat.class).putDouble(
    //   "adjacentDayMergeThresholdMeters", <meters>) to override.
    private static final double ADJACENT_DAY_MERGE_THRESHOLD_METERS_DEFAULT = 500.0;

    // Wi-Fi/cell fixes in Records.json carry accuracy radii of 100 m to several km and
    // spike otherwise-clean GPS tracks. Skip a record whose accuracy exceeds this, keep
    // records that don't report accuracy at all. Hidden preference, no Options dialog UI:
    // set with Preferences.userNodeForPackage(GoogleTimelineFormat.class).putDouble(
    //   "maximumAccuracyMeters", <meters>) to override.
    private static final double MAXIMUM_ACCURACY_METERS_DEFAULT = 200.0;

    // Jackson streams Records.json instead of building a full JsonNode tree for it: the
    // file can be hundreds of MB to several GB. The probe below needs to look ahead far
    // enough to read the first object's first field name without losing the ability to
    // reset back to the start of the content.
    private static final int PROBE_MARK_LIMIT = 1 << 16;

    private static final Comparator<CompactCalendar> DAY_COMPARATOR = (a, b) -> {
        if (a.before(b)) return -1;
        if (a.after(b)) return 1;
        return 0;
    };

    private static final Comparator<Wgs84Position> POSITION_TIME_COMPARATOR = (a, b) -> {
        if (a.getTime() == null && b.getTime() == null) return 0;
        if (a.getTime() == null) return 1;
        if (b.getTime() == null) return -1;
        if (a.getTime().before(b.getTime())) return -1;
        if (a.getTime().after(b.getTime())) return 1;
        return 0;
    };

    public String getExtension() {
        return ".json";
    }

    public String getName() {
        return "Google Timeline (*" + getExtension() + ")";
    }

    public int getMaximumPositionCount() {
        return UNLIMITED_MAXIMUM_POSITION_COUNT;
    }

    public boolean isSupportsReading() {
        return true;
    }

    public boolean isSupportsWriting() {
        return false;
    }

    public boolean isSupportsMultipleRoutes() {
        return true;
    }

    @SuppressWarnings("unchecked")
    public <P extends NavigationPosition> Wgs84Route createRoute(RouteCharacteristics characteristics, String name, List<P> positions) {
        return new Wgs84Route(this, characteristics, name, (List<Wgs84Position>) positions);
    }

    public void read(BufferedReader reader, String encoding, ParserContext<Wgs84Route> context) throws IOException {
        // A leading U+FEFF (files re-saved by Windows editors) makes Jackson throw;
        // skip it before handing the reader to Jackson.
        reader.mark(1);
        if (reader.read() != BYTE_ORDER_MARK) {
            reader.reset();
        }

        // Records.json can be hundreds of MB to several GB: probe just the first field
        // name so that shape can be streamed instead of loaded into one JsonNode tree.
        reader.mark(PROBE_MARK_LIMIT);
        String firstFieldName = probeFirstObjectFieldName(reader);
        reader.reset();

        if ("locations".equals(firstFieldName)) {
            log.fine("Detected Google Takeout Records.json format (locations wrapper), streaming");
            readTakeoutRecordsStreaming(reader, context);
            return;
        }

        JsonNode root = new ObjectMapper().readTree(reader);

        if (root == null) {
            return;
        }

        if (root.isArray()) {
            // iOS shape: bare array
            log.fine("Detected iOS Google Timeline format (bare array)");
            readOnDevice((ArrayNode) root, true, context);
        } else if (root.isObject() && root.has("semanticSegments") && root.get("semanticSegments").isArray()) {
            // Android shape: object with semanticSegments array
            log.fine("Detected Android Google Timeline format (semanticSegments wrapper)");
            readOnDevice((ArrayNode) root.get("semanticSegments"), false, context);
        } else if (root.isObject() && root.has("locations") && root.get("locations").isArray()) {
            // Google Takeout shape: Records.json, "locations" was not the first key so the
            // streaming probe above missed it; fall back to the already-parsed tree.
            log.fine("Detected Google Takeout Records.json format (locations wrapper), fallback");
            readTakeoutRecords((ArrayNode) root.get("locations"), context);
        } else if (root.isObject() && root.has("timelineObjects") && root.get("timelineObjects").isArray()) {
            // Google Takeout shape: Semantic Location History
            log.fine("Detected Google Takeout Semantic Location History format (timelineObjects wrapper)");
            readTakeoutSemanticLocationHistory((ArrayNode) root.get("timelineObjects"), context);
        } else {
            // An unknown JSON file is not an error of this format
            log.fine("GoogleTimelineFormat: unsupported root node type " + root.getNodeType() + ", not a recognized Google Timeline shape");
        }
    }

    /**
     * Peeks at the first field name of a JSON object without consuming it: the caller
     * must reset the (marked) reader afterwards. Returns null for anything that is not
     * an object with at least one field (e.g. a bare array).
     */
    private String probeFirstObjectFieldName(BufferedReader reader) throws IOException {
        JsonParser parser = new ObjectMapper().getFactory().createParser(reader);
        parser.disable(JsonParser.Feature.AUTO_CLOSE_SOURCE);
        try {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                return null;
            }
            if (parser.nextToken() != JsonToken.FIELD_NAME) {
                return null;
            }
            return parser.currentName();
        } finally {
            parser.close();
        }
    }

    /**
     * Streams Records.json's "locations" array instead of reading the whole file into a
     * JsonNode tree: maps and keeps only the resulting position for each record.
     */
    private void readTakeoutRecordsStreaming(BufferedReader reader, ParserContext<Wgs84Route> context) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        JsonParser parser = mapper.getFactory().createParser(reader);
        parser.disable(JsonParser.Feature.AUTO_CLOSE_SOURCE);
        try {
            JsonToken token;
            while ((token = parser.nextToken()) != null) {
                if (token == JsonToken.FIELD_NAME && "locations".equals(parser.currentName())) {
                    parser.nextToken();
                    break;
                }
            }

            DeviceRegistry registry = new DeviceRegistry();
            List<RecordPoint> recordPoints = new ArrayList<>();
            if (parser.currentToken() == JsonToken.START_ARRAY) {
                while (parser.nextToken() != JsonToken.END_ARRAY) {
                    JsonNode location = parser.readValueAsTree();
                    RecordPoint recordPoint = parseTakeoutLocationRecord(location, registry);
                    if (recordPoint != null) {
                        recordPoints.add(recordPoint);
                    }
                }
            }
            emitRecordTracks(recordPoints, context);
        } finally {
            parser.close();
        }
    }

    private void readOnDevice(ArrayNode segments, boolean isIOS, ParserContext<Wgs84Route> context) {
        boolean isAndroid = !isIOS;

        if (segments.size() == 0) {
            log.fine("GoogleTimelineFormat: empty segments array");
            return;
        }

        // Parse all segments, tracking each timelinePath segment's immediately preceding
        // activity segment: semantic segments are sequential, non-overlapping slices of the
        // day, so a path segment's own point timestamps never fall inside a *different*
        // activity segment's [startTime, endTime] window - the activity that applies to a
        // path segment is whichever one came right before it, not whichever one's window
        // happens to contain a given point's timestamp. A segment that is none of visit,
        // activity or timelinePath (e.g. Android's timelineMemory trip segments) is skipped.
        List<JsonNode> pathSegments = new ArrayList<>();
        List<Activity> precedingActivityForPathSegment = new ArrayList<>();
        List<JsonNode> visitSegments = new ArrayList<>();

        Activity currentActivity = null;
        for (JsonNode segment : segments) {
            if (segment == null) continue;

            if (segment.has("timelinePath")) {
                pathSegments.add(segment);
                precedingActivityForPathSegment.add(currentActivity);
            } else if (segment.has("visit")) {
                visitSegments.add(segment);
            } else if (segment.has("activity")) {
                Activity activity = parseActivity(segment, isAndroid);
                if (activity != null) {
                    currentActivity = activity;
                }
            }
        }

        List<Wgs84Position> points = new ArrayList<>();
        for (int i = 0; i < pathSegments.size(); i++) {
            JsonNode segment = pathSegments.get(i);
            Activity activity = precedingActivityForPathSegment.get(i);
            points.addAll(parseTimelinePath(segment, activity, isIOS, isAndroid));
        }
        groupAndEmitTracks(points, context);

        // Process visits into a single Waypoints route
        List<Wgs84Position> visitPositions = new ArrayList<>();
        for (JsonNode segment : visitSegments) {
            Wgs84Position position = parseVisit(segment, isIOS, isAndroid);
            if (position != null) {
                visitPositions.add(position);
            }
        }

        if (!visitPositions.isEmpty()) {
            context.appendRoute(new Wgs84Route(this, Waypoints, "Visits", visitPositions));
        }
    }

    private void readTakeoutRecords(ArrayNode locations, ParserContext<Wgs84Route> context) {
        DeviceRegistry registry = new DeviceRegistry();
        List<RecordPoint> recordPoints = new ArrayList<>();
        for (JsonNode location : locations) {
            RecordPoint recordPoint = parseTakeoutLocationRecord(location, registry);
            if (recordPoint != null) {
                recordPoints.add(recordPoint);
            }
        }
        emitRecordTracks(recordPoints, context);
    }

    private void readTakeoutSemanticLocationHistory(ArrayNode timelineObjects, ParserContext<Wgs84Route> context) {
        List<Wgs84Position> visitPositions = new ArrayList<>();

        for (JsonNode timelineObject : timelineObjects) {
            if (timelineObject == null || !timelineObject.isObject()) continue;

            if (timelineObject.has("placeVisit")) {
                Wgs84Position position = parsePlaceVisit(timelineObject.path("placeVisit"));
                if (position != null) {
                    visitPositions.add(position);
                }
            } else if (timelineObject.has("activitySegment")) {
                JsonNode segment = timelineObject.path("activitySegment");
                List<Wgs84Position> points = parseActivitySegment(segment);
                if (!points.isEmpty()) {
                    CompactCalendar startTime = parseTimeField(segment.path("duration"), "startTimestamp", "startTimestampMs");
                    String activityType = segment.path("activityType").asText(null);
                    context.appendRoute(new Wgs84Route(this, Track, createSegmentName(startTime, activityType), points));
                }
            }
        }

        if (!visitPositions.isEmpty()) {
            context.appendRoute(new Wgs84Route(this, Waypoints, "Visits", visitPositions));
        }
    }

    /**
     * Groups Records.json positions by calendar day and device (see DeviceRegistry) and
     * emits one Track route per day, or one per device on a day with points from more
     * than one device - no adjacent-day merge, unlike the on-device groupAndEmitTracks.
     */
    private void emitRecordTracks(List<RecordPoint> recordPoints, ParserContext<Wgs84Route> context) {
        // CompactCalendar is not Comparable, so a natural-ordering TreeMap would throw
        // ClassCastException as soon as a second key needs to be compared
        Map<CompactCalendar, Map<Integer, List<Wgs84Position>>> pointsByDayAndDevice = new TreeMap<>(DAY_COMPARATOR);
        for (RecordPoint recordPoint : recordPoints) {
            Wgs84Position position = recordPoint.position;
            if (position.getTime() == null) continue;

            CompactCalendar day = getStartOfDay(position.getTime());
            pointsByDayAndDevice.computeIfAbsent(day, k -> new TreeMap<>())
                    .computeIfAbsent(recordPoint.device, k -> new ArrayList<>())
                    .add(position);
        }

        for (Map.Entry<CompactCalendar, Map<Integer, List<Wgs84Position>>> dayEntry : pointsByDayAndDevice.entrySet()) {
            String dayName = formatDateName(dayEntry.getKey());
            Map<Integer, List<Wgs84Position>> byDevice = dayEntry.getValue();
            boolean multipleDevices = byDevice.size() > 1;

            for (Map.Entry<Integer, List<Wgs84Position>> deviceEntry : byDevice.entrySet()) {
                List<Wgs84Position> dayPoints = deviceEntry.getValue();
                sort(dayPoints, POSITION_TIME_COMPARATOR);

                String name = multipleDevices ? dayName + " (device " + deviceEntry.getKey() + ")" : dayName;
                context.appendRoute(new Wgs84Route(this, Track, name, dayPoints));
            }
        }
    }

    /**
     * Groups positions by calendar day and emits one Track route per day, merging a day
     * into the still-open previous track when its first point is (almost) the same place
     * as the previous track's last point - see ADJACENT_DAY_MERGE_THRESHOLD_METERS above.
     * Used only by the on-device timelinePath points (iOS/Android exports); Takeout
     * Records.json and Semantic Location History use their own grouping (above).
     */
    private void groupAndEmitTracks(List<Wgs84Position> points, ParserContext<Wgs84Route> context) {
        // CompactCalendar is not Comparable, so a natural-ordering TreeMap would throw
        // ClassCastException as soon as a second key needs to be compared
        Map<CompactCalendar, List<Wgs84Position>> pointsByDay = new TreeMap<>(DAY_COMPARATOR);
        for (Wgs84Position point : points) {
            if (point.getTime() == null) continue;

            CompactCalendar day = getStartOfDay(point.getTime());
            pointsByDay.computeIfAbsent(day, k -> new ArrayList<>()).add(point);
        }

        List<Wgs84Position> pendingPoints = null;
        CompactCalendar pendingFirstDay = null;
        CompactCalendar pendingLastDay = null;

        for (Map.Entry<CompactCalendar, List<Wgs84Position>> entry : pointsByDay.entrySet()) {
            List<Wgs84Position> dayPoints = entry.getValue();
            // Sort by timestamp, stable for ties
            sort(dayPoints, POSITION_TIME_COMPARATOR);

            if (pendingPoints != null && isSameLocation(pendingPoints.get(pendingPoints.size() - 1), dayPoints.get(0))) {
                pendingPoints.addAll(dayPoints);
                pendingLastDay = entry.getKey();
            } else {
                if (pendingPoints != null)
                    context.appendRoute(new Wgs84Route(this, Track, formatRouteName(pendingFirstDay, pendingLastDay), pendingPoints));
                pendingPoints = dayPoints;
                pendingFirstDay = entry.getKey();
                pendingLastDay = entry.getKey();
            }
        }
        if (pendingPoints != null)
            context.appendRoute(new Wgs84Route(this, Track, formatRouteName(pendingFirstDay, pendingLastDay), pendingPoints));
    }

    public void read(InputStream source, ParserContext<Wgs84Route> context) throws IOException {
        read(source, UTF8_ENCODING, context);
    }

    protected void read(InputStream source, String encoding, ParserContext<Wgs84Route> context) throws IOException {
        super.read(source, encoding, context);
    }

    /**
     * Parse coordinate string from either "geo:lat,lng" or "lat°, lng°" format.
     * Returns {longitude, latitude} or null if unparseable.
     */
    static Double[] parseCoordinates(String coordinateString) {
        if (coordinateString == null || coordinateString.trim().isEmpty()) {
            return null;
        }

        String cleaned = coordinateString.trim();

        // Handle geo: prefix
        if (cleaned.startsWith(GEO_PREFIX)) {
            cleaned = cleaned.substring(GEO_PREFIX.length());
        }

        Matcher matcher = COORDINATE_PATTERN.matcher(cleaned);
        if (matcher.find()) {
            try {
                double latitude = Double.parseDouble(matcher.group(1));
                double longitude = Double.parseDouble(matcher.group(2));
                return new Double[]{longitude, latitude}; // Wgs84Position takes longitude first
            } catch (NumberFormatException e) {
                return null;
            }
        }

        return null;
    }

    /**
     * Calculate point time from segment start time and minute offset (iOS) or absolute time (Android).
     */
    static CompactCalendar pointTime(CompactCalendar segmentStart, String minuteOffset) {
        if (segmentStart == null) {
            return null;
        }

        // Android: minuteOffset is null, use segmentStart directly
        if (minuteOffset == null) {
            return segmentStart;
        }

        // iOS: add minute offset to segment start
        try {
            int minutes = Integer.parseInt(minuteOffset);
            Calendar calendar = segmentStart.getCalendar();
            calendar.add(Calendar.MINUTE, minutes);
            return CompactCalendar.fromCalendar(calendar);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private CompactCalendar getStartOfDay(CompactCalendar time) {
        Calendar day = time.getCalendar();
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        return CompactCalendar.fromCalendar(day);
    }

    private String formatDateName(CompactCalendar day) {
        Calendar calendar = day.getCalendar();
        int year = calendar.get(YEAR);
        int month = calendar.get(MONTH) + 1; // Calendar.MONTH is 0-based
        int dayOfMonth = calendar.get(DAY_OF_MONTH);
        return String.format(ROOT, "%04d-%02d-%02d", year, month, dayOfMonth);
    }

    private String formatRouteName(CompactCalendar firstDay, CompactCalendar lastDay) {
        String firstName = formatDateName(firstDay);
        String lastName = formatDateName(lastDay);
        return firstName.equals(lastName) ? firstName : firstName + " – " + lastName;
    }

    private boolean isSameLocation(Wgs84Position a, Wgs84Position b) {
        double threshold = preferences.getDouble("adjacentDayMergeThresholdMeters", ADJACENT_DAY_MERGE_THRESHOLD_METERS_DEFAULT);
        Double distance = b.calculateDistance(a);
        return distance != null && distance <= threshold;
    }

    private Activity parseActivity(JsonNode segment, boolean isAndroid) {
        JsonNode activityNode = segment.path("activity");
        if (activityNode == null || activityNode.isMissingNode()) {
            return null;
        }

        JsonNode topCandidate = activityNode.path("topCandidate");
        if (topCandidate == null || topCandidate.isMissingNode()) {
            return null;
        }

        String type = topCandidate.path("type").asText();
        return new Activity(type);
    }

    private List<Wgs84Position> parseTimelinePath(JsonNode segment, Activity precedingActivity,
                                                   boolean isIOS, boolean isAndroid) {
        List<Wgs84Position> positions = new ArrayList<>();

        JsonNode timelinePathNode = segment.path("timelinePath");
        if (timelinePathNode == null || timelinePathNode.isMissingNode()) {
            return positions;
        }

        CompactCalendar segmentStart = parseTime(segment.path("startTime").asText(null));
        if (segmentStart == null) {
            return positions;
        }

        // distanceMeters can be string (iOS) or number (Android), we don't use it

        JsonNode pointsArray = timelinePathNode.has("points") ? timelinePathNode.path("points") :
                               (timelinePathNode.isArray() ? timelinePathNode : null);
        if (pointsArray == null || !pointsArray.isArray()) {
            return positions;
        }

        for (JsonNode point : pointsArray) {
            if (point == null || !point.isObject()) {
                continue;
            }

            Wgs84Position position = parsePathPoint(point, segmentStart, precedingActivity, isIOS);
            if (position != null) {
                positions.add(position);
            }
        }

        return positions;
    }

    private Wgs84Position parsePathPoint(JsonNode point, CompactCalendar segmentStart,
                                        Activity precedingActivity, boolean isIOS) {
        JsonNode locationNode = point.path("location");
        if (locationNode == null || locationNode.isMissingNode()) {
            // on-device export shape: bare "point": "geo:lat,lng" instead of "location"
            locationNode = point.path("point");
        }
        if (locationNode == null || locationNode.isMissingNode()) {
            return null;
        }

        String locationText = null;
        if (locationNode.isTextual()) {
            locationText = locationNode.asText();
        } else if (locationNode.isObject() && locationNode.has("latLng")) {
            locationText = locationNode.path("latLng").asText(null);
        }

        if (locationText == null) {
            return null;
        }

        Double[] coords = parseCoordinates(locationText);
        if (coords == null) {
            log.fine("Failed to parse coordinates: " + locationText);
            return null;
        }

        CompactCalendar time;
        if (isIOS) {
            // iOS: use durationMinutesOffsetFromStartTime
            String minuteOffset = point.path("durationMinutesOffsetFromStartTime").asText(null);
            time = pointTime(segmentStart, minuteOffset);
        } else {
            // Android: use absolute time
            time = parseTime(point.path("time").asText(null));
        }

        if (time == null) {
            return null;
        }

        // Points inherit the type of whichever activity segment immediately precedes
        // this path segment (see the comment where precedingActivityForPathSegment is built)
        String description = precedingActivity != null ? precedingActivity.type : null;

        return new Wgs84Position(coords[0], coords[1], null, null, time, description);
    }

    private Wgs84Position parseVisit(JsonNode segment, boolean isIOS, boolean isAndroid) {
        JsonNode visitNode = segment.path("visit");
        if (visitNode == null || visitNode.isMissingNode()) {
            return null;
        }

        JsonNode topCandidate = visitNode.path("topCandidate");
        if (topCandidate == null || topCandidate.isMissingNode()) {
            return null;
        }

        JsonNode locationNode = topCandidate.path("placeLocation");
        if (locationNode == null || locationNode.isMissingNode()) {
            return null;
        }

        String locationText = null;
        if (locationNode.isTextual()) {
            locationText = locationNode.asText();
        } else if (locationNode.isObject() && locationNode.has("latLng")) {
            locationText = locationNode.path("latLng").asText(null);
        }

        if (locationText == null || locationText.isEmpty()) {
            log.fine("Visit has missing or empty placeLocation");
            return null;
        }

        Double[] coords = parseCoordinates(locationText);
        if (coords == null) {
            log.fine("Failed to parse visit coordinates: " + locationText);
            return null;
        }

        CompactCalendar time = parseTime(segment.path("startTime").asText(null));
        String semanticType = topCandidate.path("semanticType").asText(null);
        String description = (semanticType != null && !semanticType.isEmpty()) ? semanticType : null;

        return new Wgs84Position(coords[0], coords[1], null, null, time, description);
    }

    private Wgs84Position parseTakeoutLocation(JsonNode location) {
        if (location == null || !location.isObject()) {
            return null;
        }

        Double[] coords = parseE7Coordinates(location, "latitudeE7", "longitudeE7");
        if (coords == null) {
            return null;
        }

        JsonNode accuracyNode = location.path("accuracy");
        if (accuracyNode.isNumber()) {
            double maximumAccuracyMeters = preferences.getDouble("maximumAccuracyMeters", MAXIMUM_ACCURACY_METERS_DEFAULT);
            if (accuracyNode.asDouble() > maximumAccuracyMeters) {
                return null;
            }
        }

        CompactCalendar time = parseTimeField(location, "timestamp", "timestampMs");
        if (time == null) {
            return null;
        }

        Double elevation = location.path("altitude").isNumber() ? location.path("altitude").asDouble() : null;

        Wgs84Position position = new Wgs84Position(coords[0], coords[1], elevation, null, time, null);

        JsonNode velocityNode = location.path("velocity");
        if (velocityNode.isNumber()) {
            position.setSpeed(velocityNode.asDouble() * 3.6);
        }

        JsonNode headingNode = location.path("heading");
        if (headingNode.isNumber()) {
            position.setHeading(headingNode.asDouble());
        }

        return position;
    }

    /**
     * Maps a single Records.json location to a position tagged with its device number
     * (see DeviceRegistry), or null when the record is filtered out or unparseable.
     */
    private RecordPoint parseTakeoutLocationRecord(JsonNode location, DeviceRegistry registry) {
        // Register the deviceTag's first-appearance slot before filtering, so a record that
        // is later dropped (accuracy filter, bad E7 coordinates, missing timestamp) still
        // reserves its device's number in file order.
        int device = registry.numberFor(location);
        Wgs84Position position = parseTakeoutLocation(location);
        if (position == null) {
            return null;
        }
        return new RecordPoint(position, device);
    }

    private Wgs84Position parsePlaceVisit(JsonNode placeVisit) {
        if (placeVisit == null || placeVisit.isMissingNode()) {
            return null;
        }

        JsonNode location = placeVisit.path("location");
        CompactCalendar time = parseTimeField(placeVisit.path("duration"), "startTimestamp", "startTimestampMs");

        String name = location.path("name").asText(null);
        String address = location.path("address").asText(null);
        String semanticType = location.path("semanticType").asText(null);
        String description = (name != null && !name.isEmpty()) ? name :
                (address != null && !address.isEmpty()) ? address :
                (semanticType != null && !semanticType.isEmpty()) ? semanticType : null;

        Wgs84Position position = parseE7Position(location, "latitudeE7", "longitudeE7", time, description);
        if (position == null) {
            position = parseE7Position(placeVisit, "centerLatE7", "centerLngE7", time, description);
        }
        return position;
    }

    private List<Wgs84Position> parseActivitySegment(JsonNode segment) {
        List<Wgs84Position> points = new ArrayList<>();
        if (segment == null || segment.isMissingNode()) {
            return points;
        }

        JsonNode duration = segment.path("duration");
        CompactCalendar startTime = parseTimeField(duration, "startTimestamp", "startTimestampMs");
        CompactCalendar endTime = parseTimeField(duration, "endTimestamp", "endTimestampMs");
        String activityType = segment.path("activityType").asText(null);

        Wgs84Position start = parseE7Position(segment.path("startLocation"), "latitudeE7", "longitudeE7", startTime, activityType);
        if (start != null) {
            points.add(start);
        }

        JsonNode rawPoints = segment.path("simplifiedRawPath").path("points");
        if (rawPoints.isArray() && rawPoints.size() > 0) {
            for (JsonNode point : rawPoints) {
                CompactCalendar time = parseTimeField(point, "timestamp", "timestampMs");
                Wgs84Position position = parseE7Position(point, "latE7", "lngE7", time, activityType);
                if (position != null) {
                    points.add(position);
                }
            }
        } else {
            JsonNode waypoints = segment.path("waypointPath").path("waypoints");
            if (waypoints.isArray()) {
                for (JsonNode point : waypoints) {
                    Wgs84Position position = parseE7Position(point, "latE7", "lngE7", startTime, activityType);
                    if (position != null) {
                        points.add(position);
                    }
                }
            }
        }

        Wgs84Position end = parseE7Position(segment.path("endLocation"), "latitudeE7", "longitudeE7", endTime, activityType);
        if (end != null) {
            points.add(end);
        }

        return points;
    }

    /**
     * Extracts a {longitude, latitude} pair from E7-scaled fields (fixed-point degrees * 1e7),
     * rejecting a missing field or a value outside the valid coordinate range.
     */
    private Double[] parseE7Coordinates(JsonNode node, String latField, String lngField) {
        if (node == null || !node.has(latField) || !node.has(lngField)) {
            return null;
        }

        Double latitude = e7ToDegrees(node.path(latField).asLong(), true);
        Double longitude = e7ToDegrees(node.path(lngField).asLong(), false);
        if (latitude == null || longitude == null) {
            return null;
        }

        return new Double[]{longitude, latitude};
    }

    /**
     * Converts an E7-scaled fixed-point value (degrees * 1e7) to degrees, rejecting a
     * value outside the valid coordinate range. Some old Takeout exports store a negative
     * E7 value as an unsigned 32-bit integer (e.g. latitude 4294967295 for -1); undo that
     * wrap-around before the range check whenever the raw value is above the valid range's
     * positive end.
     */
    static Double e7ToDegrees(long e7, boolean latitude) {
        long maximumValidE7 = latitude ? 900000000L : 1800000000L;
        if (e7 > maximumValidE7) {
            e7 -= 4294967296L;
        }

        double degrees = e7 / 1e7;
        double maximumDegrees = latitude ? 90.0 : 180.0;
        if (Math.abs(degrees) > maximumDegrees) {
            return null;
        }

        return degrees;
    }

    private Wgs84Position parseE7Position(JsonNode node, String latField, String lngField, CompactCalendar time, String description) {
        Double[] coords = parseE7Coordinates(node, latField, lngField);
        if (coords == null) {
            return null;
        }

        return new Wgs84Position(coords[0], coords[1], null, null, time, description);
    }

    /**
     * Reads a time from an ISO 8601 field, falling back to a sibling epoch-milliseconds
     * field (string or number) when the ISO field is absent, as Takeout exports use both.
     */
    private CompactCalendar parseTimeField(JsonNode node, String isoFieldName, String millisFieldName) {
        CompactCalendar time = parseTime(node.path(isoFieldName).asText(null));
        if (time != null) {
            return time;
        }

        JsonNode millisNode = node.path(millisFieldName);
        if (millisNode.isMissingNode() || millisNode.isNull()) {
            return null;
        }

        try {
            long millis = millisNode.isTextual() ? Long.parseLong(millisNode.asText()) : millisNode.asLong();
            return CompactCalendar.fromMillis(millis);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private CompactCalendar parseTime(String timeString) {
        if (timeString == null || timeString.isEmpty()) {
            return null;
        }

        Calendar calendar = ISO8601.parseDate(timeString);
        return calendar != null ? CompactCalendar.fromCalendar(calendar) : null;
    }

    public void write(Wgs84Route route, PrintWriter writer, int startIndex, int endIndex) throws IOException {
        throw new UnsupportedOperationException("GoogleTimelineFormat is read-only");
    }

    /**
     * Names a Semantic Location History activitySegment track: "yyyy-MM-dd HH:mm <activityType>"
     * from the UTC start of its duration, falling back to just the timestamp, just the
     * activity type, or finally "Activity" when neither is available.
     */
    static String createSegmentName(CompactCalendar start, String activityType) {
        boolean hasActivityType = activityType != null && !activityType.isEmpty();

        if (start == null) {
            return hasActivityType ? activityType : "Activity";
        }

        Calendar calendar = start.getCalendar();
        String timestamp = String.format(ROOT, "%04d-%02d-%02d %02d:%02d",
                calendar.get(YEAR), calendar.get(MONTH) + 1, calendar.get(DAY_OF_MONTH),
                calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE));
        return hasActivityType ? timestamp + " " + activityType : timestamp;
    }

    private static class Activity {
        final String type;

        Activity(String type) {
            this.type = type;
        }
    }

    /**
     * Numbers distinct Records.json deviceTag values in order of first appearance in the
     * file, starting at 1. A record without a deviceTag field is its own distinct device,
     * numbered the same way (null is a valid HashMap/LinkedHashMap key).
     */
    private static class DeviceRegistry {
        private final Map<String, Integer> numbersByDeviceTag = new LinkedHashMap<>();
        private int nextNumber = 1;

        int numberFor(JsonNode location) {
            JsonNode deviceTagNode = location.path("deviceTag");
            String deviceTag = (deviceTagNode.isMissingNode() || deviceTagNode.isNull()) ? null : deviceTagNode.asText();
            return numbersByDeviceTag.computeIfAbsent(deviceTag, k -> nextNumber++);
        }
    }

    /**
     * A Records.json position tagged with its device number (see DeviceRegistry), so that
     * emitRecordTracks can group by calendar day and device without re-reading the source node.
     */
    private static class RecordPoint {
        final Wgs84Position position;
        final int device;

        RecordPoint(Wgs84Position position, int device) {
            this.position = position;
            this.device = device;
        }
    }
}
