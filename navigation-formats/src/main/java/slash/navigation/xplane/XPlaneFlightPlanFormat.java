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

    Copyright (C) 2027 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.xplane;

import slash.navigation.base.*;
import slash.navigation.common.NavigationPosition;

import java.io.*;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static java.lang.String.format;
import static java.util.Locale.US;
import static slash.common.io.Transfer.UTF8_ENCODING;
import static slash.common.io.Transfer.trim;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.WaypointType.*;
import static slash.navigation.common.UnitConversion.feetToMeters;
import static slash.navigation.common.UnitConversion.meterToFeets;

/**
 * Reads and writes X-Plane Flight Plan (.fms) files. Reads version 1100 and the legacy version 3,
 * writes version 1100. Procedures and runways are not supported.
 *
 * @author Christian Pesch
 */

public class XPlaneFlightPlanFormat extends SimpleFormat<Wgs84Route> {
    private static final Pattern VERSION_PATTERN = Pattern.compile("(1100|3)\\s+version", Pattern.CASE_INSENSITIVE);
    private static final Pattern CYCLE_PATTERN = Pattern.compile("CYCLE\\s+(\\d{4})");
    private static final Pattern TYPE_PATTERN = Pattern.compile("\\d{1,4}");
    private static final Pattern WHITE_SPACES = Pattern.compile("\\s+");

    private static final String DEPARTURE_AIRPORT = "ADEP";
    private static final String DESTINATION_AIRPORT = "ADES";
    private static final String DIRECT = "DRCT";

    private final Clock clock;

    public XPlaneFlightPlanFormat() {
        this(Clock.systemUTC());
    }

    XPlaneFlightPlanFormat(Clock clock) {
        this.clock = clock;
    }

    public String getExtension() {
        return ".fms";
    }

    public String getName() {
        return "X-Plane Flight Plan (*" + getExtension() + ")";
    }

    public int getMaximumPositionCount() {
        return UNLIMITED_MAXIMUM_POSITION_COUNT;
    }

    @SuppressWarnings("unchecked")
    public <P extends NavigationPosition> Wgs84Route createRoute(RouteCharacteristics characteristics, String name, List<P> positions) {
        return new Wgs84Route(this, characteristics, name, (List<Wgs84Position>) positions);
    }

    /**
     * Returns the identifier of a waypoint: its description without white space, or its
     * coordinates in the form of X-Plane for unnamed waypoints.
     */
    public static String createIdentifier(Wgs84Position position) {
        String description = trim(position.getDescription());
        if (description != null)
            return WHITE_SPACES.matcher(description).replaceAll("_");
        return format(US, "%+07.3f_%+08.3f", position.getLatitude(), position.getLongitude());
    }

    public void read(InputStream source, ParserContext<Wgs84Route> context) throws IOException {
        read(source, UTF8_ENCODING, context);
    }

    public void read(BufferedReader reader, String encoding, ParserContext<Wgs84Route> context) throws IOException {
        String line = readNonBlankLine(reader);
        if (line != null && !line.isEmpty() && line.charAt(0) == BYTE_ORDER_MARK) {
            line = line.substring(1).trim();
            if (line.isEmpty())
                line = readNonBlankLine(reader);
        }
        if (!"I".equals(line) && !"A".equals(line))
            return;

        line = readNonBlankLine(reader);
        if (line == null || !VERSION_PATTERN.matcher(line).matches())
            return;
        int fieldCount = line.startsWith("3") ? 5 : 6;

        String cycle = null;
        List<Wgs84Position> positions = new ArrayList<>();
        while ((line = readNonBlankLine(reader)) != null) {
            var matcher = CYCLE_PATTERN.matcher(line);
            if (matcher.matches())
                cycle = matcher.group(1);
            else {
                Wgs84Position position = parsePosition(WHITE_SPACES.split(line), fieldCount, cycle);
                if (position != null)
                    positions.add(position);
            }
        }

        if (!positions.isEmpty())
            context.appendRoute(createRoute(Track, null, positions));
    }

    private static String readNonBlankLine(BufferedReader reader) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            line = line.trim();
            if (!line.isEmpty())
                return line;
        }
        return null;
    }

    /**
     * Returns the position of a waypoint line "type identifier [via] altitude latitude longitude",
     * or null for other lines and for the padding lines of type 0.
     */
    private static Wgs84Position parsePosition(String[] fields, int fieldCount, String cycle) {
        if (fields.length != fieldCount || !TYPE_PATTERN.matcher(fields[0]).matches())
            return null;
        int type = Integer.parseInt(fields[0]);
        if (type == 0)
            return null;

        Double latitude = parseNumber(fields[fieldCount - 2]);
        Double longitude = parseNumber(fields[fieldCount - 1]);
        if (latitude == null || longitude == null || Math.abs(latitude) > 90.0 || Math.abs(longitude) > 180.0)
            return null;

        // an altitude of 0 means that there is none
        Double feet = parseNumber(fields[fieldCount - 3]);
        Double elevation = feet == null || feet == 0.0 ? null : feetToMeters(feet);

        String via = fieldCount == 6 ? fields[2] : null;
        Wgs84Position position = new Wgs84Position(longitude, latitude, elevation, null, null, fields[1],
                new XPlaneFlightPlanOrigin(via, cycle));
        position.setWaypointType(parseWaypointType(type));
        return position;
    }

    private static Double parseNumber(String string) {
        try {
            double result = Double.parseDouble(string);
            return Double.isFinite(result) ? result : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static WaypointType parseWaypointType(int type) {
        return switch (type) {
            case 1 -> Airport;
            case 2 -> NonDirectionalBeacon;
            case 3 -> VHFOmnidirectionalRadioRange;
            case 11 -> Intersection;
            case 28 -> UserWaypoint;
            default -> null;
        };
    }

    private static int formatWaypointType(WaypointType type) {
        if (type == null)
            return 28;
        return switch (type) {
            case Airport -> 1;
            case NonDirectionalBeacon -> 2;
            case VHFOmnidirectionalRadioRange -> 3;
            case Intersection -> 11;
            default -> 28;
        };
    }

    private static String formatNumber(double number) {
        return format(US, "%.6f", number);
    }

    // keeps the cycle of a read file, as the waypoints have been picked from its navigation data
    private String findCycle(List<Wgs84Position> positions) {
        for (Wgs84Position position : positions) {
            XPlaneFlightPlanOrigin origin = position.getOrigin(XPlaneFlightPlanOrigin.class);
            if (origin != null && origin.cycle() != null)
                return origin.cycle();
        }
        return Airac.cycle(LocalDate.now(clock));
    }

    public void write(Wgs84Route route, OutputStream target, int startIndex, int endIndex) throws IOException {
        write(route, target, UTF8_ENCODING, startIndex, endIndex);
    }

    public void write(Wgs84Route route, PrintWriter writer, int startIndex, int endIndex) {
        List<Wgs84Position> selected = route.getPositions().subList(startIndex, endIndex);
        List<Wgs84Position> positions = selected.stream()
                .filter(Wgs84Position::hasCoordinates)
                .toList();

        writer.println("I");
        writer.println("1100 Version");
        writer.println("CYCLE " + findCycle(selected));
        if (!positions.isEmpty()) {
            Wgs84Position first = positions.get(0);
            writer.println((first.getWaypointType() == Airport ? DEPARTURE_AIRPORT : "DEP") + " " + createIdentifier(first));
            Wgs84Position last = positions.get(positions.size() - 1);
            writer.println((last.getWaypointType() == Airport ? DESTINATION_AIRPORT : "DES") + " " + createIdentifier(last));
        }
        writer.println("NUMENR " + positions.size());

        for (int i = 0; i < positions.size(); i++) {
            Wgs84Position position = positions.get(i);
            String via = DIRECT;
            if (position.getWaypointType() == Airport) {
                if (i == 0)
                    via = DEPARTURE_AIRPORT;
                else if (i == positions.size() - 1)
                    via = DESTINATION_AIRPORT;
            }
            Double elevation = position.getElevation();
            double feet = elevation == null || !Double.isFinite(elevation) ? 0.0 : meterToFeets(elevation);
            writer.println(formatWaypointType(position.getWaypointType()) + " " + createIdentifier(position) + " " + via + " " +
                    formatNumber(feet) + " " + formatNumber(position.getLatitude()) + " " + formatNumber(position.getLongitude()));
        }
    }
}
