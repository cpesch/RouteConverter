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
package slash.navigation.csv;

import slash.common.type.CompactCalendar;
import slash.navigation.base.BaseNavigationPosition;
import slash.navigation.base.ExtendedSensorNavigationPosition;
import slash.navigation.base.Wgs84Position;
import slash.navigation.excel.ExcelPosition;
import slash.navigation.gpx.GpxPosition;

import java.util.*;

import static slash.common.io.Transfer.*;
import static slash.common.type.CompactCalendar.createDateFormat;
import static slash.navigation.base.ExtendedSensorNavigationPosition.transferExtendedSensorData;
import static slash.navigation.csv.ColumnType.*;

/**
 * A position from CSV (.csv) files.
 */

public class CsvPosition extends BaseNavigationPosition implements ExtendedSensorNavigationPosition {
    private static final String DATE_AND_TIME_FORMAT = "dd.MM.yy HH:mm:ss";

    private final Map<String, String> rowAsMap;
    private Double accelerationX, accelerationY, accelerationZ;

    public CsvPosition(Map<String, String> rowAsMap) {
        this.rowAsMap = rowAsMap;
    }

    public CsvPosition(Double longitude, Double latitude, Double elevation, Double speed, CompactCalendar time, String description) {
        this(new LinkedHashMap<>());
        setLongitude(longitude);
        setLatitude(latitude);
        setElevation(elevation);
        setSpeed(speed);
        setTime(time);
        setDescription(description);
    }

    Map<String, String> getRowAsMap() {
        return rowAsMap;
    }

    // the first non-blank value of a column of this type: writing a file whose column names differ
    // from the default names leaves blank cells in the columns that only new positions have
    private String getValueAsString(ColumnType type) {
        String value = rowAsMap.get(type.name());
        if (!isBlank(value))
            return value;

        for (String alternativeName : type.getAlternativeNames()) {
            value = rowAsMap.get(alternativeName);
            if (!isBlank(value))
                return value;
        }

        for (Map.Entry<String, String> entry : rowAsMap.entrySet())
            if (!isBlank(entry.getValue()) && type.matches(entry.getKey()))
                return entry.getValue();
        return null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private boolean hasColumn(ColumnType type) {
        for (String columnName : rowAsMap.keySet())
            if (type.matches(columnName))
                return true;
        return false;
    }

    private Double applyHemisphere(Double value, ColumnType hemisphereType, String negativeHemisphere) {
        if (value == null)
            return null;
        String hemisphere = trim(getValueAsString(hemisphereType));
        if (hemisphere != null && hemisphere.equalsIgnoreCase(negativeHemisphere))
            return -Math.abs(value);
        return value;
    }

    private void setValueWithHemisphere(ColumnType type, Double value, ColumnType hemisphereType,
                                        String positiveHemisphere, String negativeHemisphere) {
        if (value != null && hasColumn(hemisphereType)) {
            setValueAsDouble(type, Math.abs(value));
            setValueAsString(hemisphereType, value < 0.0 ? negativeHemisphere : positiveHemisphere);
        } else
            setValueAsDouble(type, value);
    }

    private Double getValueAsDouble(ColumnType type) {
        String value = getValueAsString(type);
        return parseDouble(value);
    }

    private Short getValueAsShort(ColumnType type) {
        String value = getValueAsString(type);
        return parseShort(value);
    }

    private CompactCalendar getValueAsTime(ColumnType type) {
        String value = getValueAsString(type);
        return parseCalendar(value);
    }

    private double[] getCombinedCoordinates() {
        return parseCombinedCoordinates(getValueAsString(Coordinates));
    }

    private void setValueAsString(ColumnType type, String value) {
        // Identify the existing columns of this column type.
        Collection<String> existingColumns = new HashSet<>();
        for (String columnName : rowAsMap.keySet()) {
            if (type.matches(columnName)) {
                existingColumns.add(columnName);
            }
        }

        // If columns of this type already exist, the value will be set there. Otherwise, the default type will be used and the value set accordingly.
        if (existingColumns.isEmpty()) {
            rowAsMap.put(type.name(), value);
        }
        else {
            // Set all columns of this type to ensure consistent values. Furthermore, the order can change during writing,
            // and otherwise an old value would still be present when loading the data.
            existingColumns.forEach(column -> rowAsMap.put(column, value));
        }
    }

    private void setValueAsDouble(ColumnType type, Double value) {
        setValueAsString(type, formatDoubleAsString(value));
    }

    private void setValueAsShort(ColumnType type, Short value) {
        setValueAsString(type, formatShortAsString(value));
    }

    private void setValueAsTime(ColumnType type, CompactCalendar calendar) {
        String value = calendar != null ? createDateFormat(DATE_AND_TIME_FORMAT).format(calendar.getTime().getTime()) : null;
        setValueAsString(type, value);
    }

    public Double getLongitude() {
        Double longitude = applyHemisphere(getValueAsDouble(Longitude), LongitudeHemisphere, "W");
        if (longitude == null) {
            double[] coordinates = getCombinedCoordinates();
            if (coordinates != null)
                longitude = coordinates[1];
        }
        return longitude;
    }

    public void setLongitude(Double longitude) {
        setValueWithHemisphere(Longitude, longitude, LongitudeHemisphere, "E", "W");
    }

    public Double getLatitude() {
        Double latitude = applyHemisphere(getValueAsDouble(Latitude), LatitudeHemisphere, "S");
        if (latitude == null) {
            double[] coordinates = getCombinedCoordinates();
            if (coordinates != null)
                latitude = coordinates[0];
        }
        return latitude;
    }

    public void setLatitude(Double latitude) {
        setValueWithHemisphere(Latitude, latitude, LatitudeHemisphere, "N", "S");
    }

    public Double getElevation() {
        return getValueAsDouble(Elevation);
    }

    public void setElevation(Double elevation) {
        setValueAsDouble(Elevation, elevation);
    }

    public CompactCalendar getTime() {
        return getValueAsTime(Time);
    }

    public void setTime(CompactCalendar time) {
        setValueAsTime(Time, time);
    }

    public Double getSpeed() {
        return getValueAsDouble(Speed);
    }

    public void setSpeed(Double speed) {
        setValueAsDouble(Speed, speed);
    }

    public Double getPressure() {
        return getValueAsDouble(Pressure);
    }

    public void setPressure(Double pressure) {
        setValueAsDouble(Pressure, pressure);
    }

    public Double getTemperature() {
        return getValueAsDouble(Temperature);
    }

    public void setTemperature(Double temperature) {
        setValueAsDouble(Temperature, temperature);
    }

    public Short getHeartBeat() {
        return getValueAsShort(Heartbeat);
    }

    public void setHeartBeat(Short heartBeat) {
        setValueAsShort(Heartbeat, heartBeat);
    }

    public Short getCadence() {
        Double cadence = parseDouble(getValueAsString(Cadence), false);
        return cadence != null ? cadence.shortValue() : null;
    }

    public void setCadence(Short cadence) {
        // don't add an empty column for a position without cadence
        if (cadence == null && !hasColumn(Cadence))
            return;
        setValueAsString(Cadence, cadence != null ? formatShortAsString(cadence) : null);
    }

    public Double getHeading() {
        return getValueAsDouble(Heading);
    }

    public void setHeading(Double heading) {
        setValueAsDouble(Heading, heading);
    }

    public Double getAccelerationX() {
        return accelerationX;
    }

    public void setAccelerationX(Double accelerationX) {
        this.accelerationX = accelerationX;
    }

    public Double getAccelerationY() {
        return accelerationY;
    }

    public void setAccelerationY(Double accelerationY) {
        this.accelerationY = accelerationY;
    }

    public Double getAccelerationZ() {
        return accelerationZ;
    }

    public void setAccelerationZ(Double accelerationZ) {
        this.accelerationZ = accelerationZ;
    }

    // a name column describes the position if there is no description column. It is no alternative name of
    // ColumnType.Description, since a name column alone would then claim any CSV file with one
    private String findNameColumn() {
        if (hasColumn(Description))
            return null;
        for (String columnName : rowAsMap.keySet())
            if ("name".equalsIgnoreCase(columnName))
                return columnName;
        return null;
    }

    public String getDescription() {
        String nameColumn = findNameColumn();
        if (nameColumn != null) {
            String name = rowAsMap.get(nameColumn);
            return isBlank(name) ? null : name;
        }
        return getValueAsString(Description);
    }

    public void setDescription(String description) {
        String nameColumn = findNameColumn();
        if (nameColumn != null)
            rowAsMap.put(nameColumn, description);
        else
            setValueAsString(Description, description);
    }

    public CsvPosition asCsvPosition() {
        return this;
    }

    // handled in CsvRoute#asExcelFormat
    public ExcelPosition asMicrosoftExcelPosition() {
        throw new UnsupportedOperationException();
    }

    public GpxPosition asGpxPosition() {
        GpxPosition position = super.asGpxPosition();
        transferExtendedSensorData(this, position);
        return position;
    }

    public Wgs84Position asWgs84Position() {
        Wgs84Position position = super.asWgs84Position();
        transferExtendedSensorData(this, position);
        return position;
    }
}
