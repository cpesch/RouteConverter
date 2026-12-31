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

package slash.navigation.gpx;

import slash.common.type.CompactCalendar;
import slash.navigation.base.ExtendedSensorNavigationPosition;
import slash.navigation.base.WaypointType;
import slash.navigation.base.Wgs84Position;
import slash.navigation.fpl.GarminFlightPlanPosition;
import slash.navigation.gpx.binding11.WptType;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;
import java.util.regex.Matcher;

import static slash.common.io.Transfer.*;
import static slash.navigation.base.RouteComments.parseDescription;
import static slash.navigation.base.RouteComments.parseTripmasterHeading;
import static slash.navigation.gpx.GpxFormat.*;

/**
 * Represents a position in a GPS Exchange Format (.gpx) file.
 *
 * @author Christian Pesch
 */

public class GpxPosition extends Wgs84Position implements ExtendedSensorNavigationPosition {
    private String reason;
    private GpxPositionExtension positionExtension;
    // true if this position was the first point of a <trkseg> other than the track's first one;
    // lets Gpx10Format/Gpx11Format re-emit the original segment boundaries on write instead of
    // collapsing every <trkseg> of a <trk> into a single one (see issue #156)
    // NB: this flag travels with the position object through later route editing (reverse, split,
    // merge, splice from another route) with nothing clearing or re-deriving it - it assumes
    // positions aren't reordered/spliced across routes without recomputing segment boundaries
    private boolean startsNewSegment;

    public GpxPosition(Double longitude, Double latitude, Double elevation, Double speed, CompactCalendar time, String description) {
        this(longitude, latitude, elevation, speed, time, description, null);
    }

    public GpxPosition(Double longitude, Double latitude, Double elevation, Double speed, CompactCalendar time, String description, Object origin) {
        super(longitude, latitude, elevation, speed, time, description, origin);
    }

    // GPX 1.0
    public GpxPosition(BigDecimal longitude, BigDecimal latitude, BigDecimal elevation, Double speed, Double heading,
                       CompactCalendar time, String description, BigDecimal hdop, BigDecimal pdop, BigDecimal vdop,
                       BigInteger satellites, Object origin) {
        this(formatDouble(longitude), formatDouble(latitude), formatDouble(elevation), speed, time, description, origin);
        if (heading != null)
            this.heading = heading;
        super.setHdop(formatDouble(hdop));
        setPdop(formatDouble(pdop));
        setVdop(formatDouble(vdop));
        setSatellites(formatInt(satellites));
    }

    // GPX 1.1
    public GpxPosition(BigDecimal longitude, BigDecimal latitude, BigDecimal elevation, GpxPositionExtension positionExtension,
                       CompactCalendar time, String description, BigDecimal hdop, BigDecimal pdop, BigDecimal vdop,
                       BigInteger satellites, Object origin) {
        this(formatDouble(longitude), formatDouble(latitude), formatDouble(elevation), null, time, description, origin);
        this.positionExtension = positionExtension;
        // super, not setHdop(): reading a file must not write back into its extensions. The value
        // here is already the one Gpx11Format resolved from <trkpt><hdop> or the extension.
        super.setHdop(formatDouble(hdop));
        setPdop(formatDouble(pdop));
        setVdop(formatDouble(vdop));
        setSatellites(formatInt(satellites));
    }

    public void setDescription(String description) {
        this.description = description;
        this.reason = null;
        if (description == null)
            return;

        parseDescription(this, description);

        // TODO move this logic up
        Matcher matcher = TRIPMASTER_REASON_PATTERN.matcher(this.description);
        if (matcher.matches()) {
            this.reason = trim(matcher.group(1));
            this.description = trim(matcher.group(3));

            Double heading = parseTripmasterHeading(reason);
            if (heading != null)
                this.heading = heading;
        } /* TODO think about how to solve this with that much errors
          else {
            matcher = GpxFormat.TRIPMASTER_DESCRIPTION_PATTERN.matcher(description);
            if (matcher.matches()) {
                this.description = trim(matcher.group(1));
                this.reason = trim(matcher.group(2));
            }
        } */

        // TODO is this the correct place?
        if(isEmpty(getHeading()))
            setHeading(parseHeading(description));
        if(isEmpty(getSpeed()))
            setSpeed(parseSpeed(description));
        /*
        result = parseSpeed(wptType.getCmt());
        if (result == null)
            result = parseSpeed(wptType.getName());
        if (result == null)
            result = parseSpeed(wptType.getDesc());
        */
    }

    public String getCity() {
        return description;
    }

    public String getReason() {
        return reason;
    }

    GpxPositionExtension getPositionExtension() {
        return positionExtension;
    }

    void setPositionExtension(GpxPositionExtension positionExtension) {
        this.positionExtension = positionExtension;
    }

    public boolean isStartsNewSegment() {
        return startsNewSegment;
    }

    public void setStartsNewSegment(boolean startsNewSegment) {
        this.startsNewSegment = startsNewSegment;
    }

    // Unlike heading/speed/temperature, hdop also has a canonical home outside the extensions -
    // the <hdop> child of <trkpt>, which Gpx11Format writes from this field. Both are written, so
    // both must be updated or the file ends up contradicting itself.
    public void setHdop(Double hdop) {
        super.setHdop(hdop);
        if (getPositionExtension() != null)
            getPositionExtension().setHdop(hdop);
    }

    public Double getHeading() {
        return getPositionExtension() != null ? getPositionExtension().getHeading() : super.getHeading();
    }

    public void setHeading(Double heading) {
        if (getPositionExtension() != null)
            getPositionExtension().setHeading(heading);
        else
            super.setHeading(heading);
    }

    public Double getSpeed() {
        return getPositionExtension() != null ? getPositionExtension().getSpeed() : super.getSpeed();
    }

    public void setSpeed(Double speed) {
        if (getPositionExtension() != null)
            getPositionExtension().setSpeed(speed);
        else
            super.setSpeed(speed);
    }

    public Double getTemperature() {
        return getPositionExtension() != null ? getPositionExtension().getTemperature() : super.getTemperature();
    }

    public void setTemperature(Double temperature) {
        if (getPositionExtension() != null)
            getPositionExtension().setTemperature(temperature);
        else
            super.setTemperature(temperature);
    }

    public Short getHeartBeat() {
        return getPositionExtension() != null ? getPositionExtension().getHeartBeat() : super.getHeartBeat();
    }

    public void setHeartBeat(Short heartBeat) {
        if (getPositionExtension() != null)
            getPositionExtension().setHeartBeat(heartBeat);
        else
            super.setHeartBeat(heartBeat);
    }

    public Short getCadence() {
        return getPositionExtension() != null ? getPositionExtension().getCadence() : super.getCadence();
    }

    public void setCadence(Short cadence) {
        if (getPositionExtension() != null)
            getPositionExtension().setCadence(cadence);
        else
            super.setCadence(cadence);
    }

    public GarminFlightPlanPosition asGarminFlightPlanPosition() {
        GarminFlightPlanPosition position = new GarminFlightPlanPosition(getLongitude(), getLatitude(), getElevation(),
                asName(getDescription()), asDesc(getDescription()));
        WptType wptType = getOrigin(WptType.class);
        if (wptType != null) {
            String type = trim(wptType.getType());
            if (type != null) {
                WaypointType waypointType = WaypointType.fromValue(type);
                if (waypointType != null)
                    position.setWaypointType(waypointType);
            }
            if(getDescription() == null) {
                String description = trim(wptType.getCmt());
                if (description != null) {
                    position.setDescription(description);
                }
            }
        }
        return position;
    }

    public GpxPosition asGpxPosition() {
        return this;
    }

    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        GpxPosition that = (GpxPosition) o;

        return Objects.equals(description, that.description) &&
                !(getElevation() != null ? !getElevation().equals(that.getElevation()) : that.getElevation() != null) &&
                Objects.equals(heading, that.heading) &&
                Objects.equals(temperature, that.temperature) &&
                Objects.equals(latitude, that.latitude) &&
                Objects.equals(longitude, that.longitude) &&
                !(hasTime() ? !getTime().equals(that.getTime()) : that.hasTime()) &&
                Objects.equals(hdop, that.hdop) &&
                Objects.equals(pdop, that.pdop) &&
                Objects.equals(vdop, that.vdop) &&
                Objects.equals(satellites, that.satellites) &&
                Objects.equals(fixQuality, that.fixQuality) &&
                Objects.equals(accelerationX, that.accelerationX) &&
                Objects.equals(accelerationY, that.accelerationY) &&
                Objects.equals(accelerationZ, that.accelerationZ);
    }

    public int hashCode() {
        int result;
        result = (longitude != null ? longitude.hashCode() : 0);
        result = 31 * result + (latitude != null ? latitude.hashCode() : 0);
        result = 31 * result + (getElevation() != null ? getElevation().hashCode() : 0);
        result = 31 * result + (heading != null ? heading.hashCode() : 0);
        result = 31 * result + (description != null ? description.hashCode() : 0);
        result = 31 * result + (hasTime() ? getTime().hashCode() : 0);
        result = 31 * result + (hdop != null ? hdop.hashCode() : 0);
        result = 31 * result + (pdop != null ? pdop.hashCode() : 0);
        result = 31 * result + (vdop != null ? vdop.hashCode() : 0);
        result = 31 * result + (satellites != null ? satellites.hashCode() : 0);
        result = 31 * result + (fixQuality != null ? fixQuality.hashCode() : 0);
        result = 31 * result + (accelerationX != null ? accelerationX.hashCode() : 0);
        result = 31 * result + (accelerationY != null ? accelerationY.hashCode() : 0);
        result = 31 * result + (accelerationZ != null ? accelerationZ.hashCode() : 0);
        return result;
    }
}
