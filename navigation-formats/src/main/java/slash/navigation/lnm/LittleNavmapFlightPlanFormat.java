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

package slash.navigation.lnm;

import slash.navigation.base.*;
import slash.navigation.common.NavigationPosition;
import slash.navigation.lnm.binding.LittleNavmap;
import slash.navigation.lnm.binding.ObjectFactory;

import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static java.lang.String.format;
import static java.util.Locale.US;
import static slash.common.io.Transfer.trim;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.WaypointType.*;
import static slash.navigation.common.UnitConversion.feetToMeters;
import static slash.navigation.common.UnitConversion.meterToFeets;
import static slash.navigation.xplane.XPlaneFlightPlanFormat.createIdentifier;

/**
 * Reads and writes Little Navmap Flight Plan (.lnmpln) files. Procedures, airways, alternates
 * and the aircraft performance are not supported.
 * <p>
 * The files are XML, but this is a {@link SimpleFormat} to be able to use {@link Wgs84Route}.
 *
 * @author Christian Pesch
 */

public class LittleNavmapFlightPlanFormat extends SimpleFormat<Wgs84Route> {
    private static final String USER = "USER";

    public String getExtension() {
        return ".lnmpln";
    }

    public String getName() {
        return "Little Navmap Flight Plan (*" + getExtension() + ")";
    }

    public int getMaximumPositionCount() {
        return UNLIMITED_MAXIMUM_POSITION_COUNT;
    }

    @SuppressWarnings("unchecked")
    public <P extends NavigationPosition> Wgs84Route createRoute(RouteCharacteristics characteristics, String name, List<P> positions) {
        return new Wgs84Route(this, characteristics, name, (List<Wgs84Position>) positions);
    }

    public void read(InputStream source, ParserContext<Wgs84Route> context) throws IOException {
        LittleNavmap littleNavmap = LittleNavmapUtil.unmarshal(source);
        LittleNavmap.Flightplan flightplan = littleNavmap.getFlightplan();
        // aircraft performance files (.lnmperf) have the same root element
        if (flightplan == null || flightplan.getWaypoints() == null)
            return;

        List<Wgs84Position> positions = new ArrayList<>();
        for (LittleNavmap.Flightplan.Waypoints.Waypoint waypoint : flightplan.getWaypoints().getWaypoint())
            positions.add(parsePosition(waypoint));

        if (positions.stream().anyMatch(Wgs84Position::hasCoordinates))
            context.appendRoute(createRoute(Track, null, positions));
    }

    public void read(BufferedReader reader, String encoding, ParserContext<Wgs84Route> context) {
        throw new UnsupportedOperationException("LittleNavmapFlightPlanFormat reads XML");
    }

    private static Wgs84Position parsePosition(LittleNavmap.Flightplan.Waypoints.Waypoint waypoint) {
        Double longitude = null, latitude = null, elevation = null;
        LittleNavmap.Flightplan.Waypoints.Waypoint.Pos pos = waypoint.getPos();
        if (pos != null) {
            if (pos.getLon() != null && pos.getLat() != null &&
                    Math.abs(pos.getLon()) <= 180.0 && Math.abs(pos.getLat()) <= 90.0) {
                longitude = pos.getLon();
                latitude = pos.getLat();
            }
            if (pos.getAlt() != null && Double.isFinite(pos.getAlt()))
                elevation = feetToMeters(pos.getAlt());
        }
        Wgs84Position position = new Wgs84Position(longitude, latitude, elevation, null, null,
                describe(waypoint), waypoint);
        position.setWaypointType(parseWaypointType(waypoint.getType()));
        return position;
    }

    // user waypoints are known by their name, all others by their identifier
    private static String describe(LittleNavmap.Flightplan.Waypoints.Waypoint waypoint) {
        String name = trim(waypoint.getName());
        return isUser(waypoint) && name != null ? name : trim(waypoint.getIdent());
    }

    private static boolean isUser(LittleNavmap.Flightplan.Waypoints.Waypoint waypoint) {
        return USER.equalsIgnoreCase(trim(waypoint.getType()));
    }

    private static WaypointType parseWaypointType(String type) {
        if (type == null)
            return null;
        return switch (type.trim().toUpperCase(US)) {
            case "AIRPORT" -> Airport;
            case "NDB" -> NonDirectionalBeacon;
            case "VOR" -> VHFOmnidirectionalRadioRange;
            case "WAYPOINT" -> Intersection;
            case USER -> UserWaypoint;
            default -> null;
        };
    }

    private static String formatWaypointType(WaypointType type) {
        if (type == null)
            return USER;
        return switch (type) {
            case Airport -> "AIRPORT";
            case NonDirectionalBeacon -> "NDB";
            case VHFOmnidirectionalRadioRange -> "VOR";
            case Intersection -> "WAYPOINT";
            default -> USER;
        };
    }

    private LittleNavmap.Flightplan.Waypoints.Waypoint createWaypoint(Wgs84Position position) {
        ObjectFactory objectFactory = new ObjectFactory();
        LittleNavmap.Flightplan.Waypoints.Waypoint result = objectFactory.createLittleNavmapFlightplanWaypointsWaypoint();
        LittleNavmap.Flightplan.Waypoints.Waypoint origin = position.getOrigin(LittleNavmap.Flightplan.Waypoints.Waypoint.class);
        String type = formatWaypointType(position.getWaypointType());
        String description = trim(position.getDescription());
        boolean unchanged = origin != null && Objects.equals(description, describe(origin));

        result.setType(type);
        result.setIdent(unchanged && trim(origin.getIdent()) != null ? origin.getIdent() : createIdentifier(position));
        if (USER.equals(type))
            result.setName(unchanged && isUser(origin) ? origin.getName() : description);
        else
            result.setName(origin != null ? origin.getName() : description);
        if (origin != null) {
            result.setRegion(origin.getRegion());
            result.setComment(origin.getComment());
            result.setDescription(origin.getDescription());
        }

        LittleNavmap.Flightplan.Waypoints.Waypoint.Pos pos = objectFactory.createLittleNavmapFlightplanWaypointsWaypointPos();
        pos.setLon(position.getLongitude());
        pos.setLat(position.getLatitude());
        Double elevation = position.getElevation();
        if (elevation != null && Double.isFinite(elevation))
            // two decimals as in the files of Little Navmap
            pos.setAlt(Double.parseDouble(format(US, "%.2f", meterToFeets(elevation))));
        result.setPos(pos);
        return result;
    }

    private LittleNavmap createLittleNavmap(List<Wgs84Position> positions) {
        ObjectFactory objectFactory = new ObjectFactory();

        LittleNavmap.Flightplan.Header header = objectFactory.createLittleNavmapFlightplanHeader();
        header.setCruisingAlt("0");
        header.setCruisingAltF("0");
        header.setFileVersion("1.0");
        header.setProgramName("RouteConverter");

        LittleNavmap.Flightplan.Waypoints waypoints = objectFactory.createLittleNavmapFlightplanWaypoints();
        for (Wgs84Position position : positions) {
            if (position.hasCoordinates())
                waypoints.getWaypoint().add(createWaypoint(position));
        }

        LittleNavmap.Flightplan flightplan = objectFactory.createLittleNavmapFlightplan();
        flightplan.setHeader(header);
        flightplan.setWaypoints(waypoints);
        LittleNavmap result = objectFactory.createLittleNavmap();
        result.setFlightplan(flightplan);
        return result;
    }

    public void write(Wgs84Route route, OutputStream target, int startIndex, int endIndex) throws IOException {
        LittleNavmapUtil.marshal(createLittleNavmap(route.getPositions().subList(startIndex, endIndex)), target);
    }

    public void write(Wgs84Route route, PrintWriter writer, int startIndex, int endIndex) {
        throw new UnsupportedOperationException("LittleNavmapFlightPlanFormat writes XML");
    }
}
