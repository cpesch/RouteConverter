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
package slash.navigation.excel;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import slash.common.type.CompactCalendar;
import slash.navigation.base.BaseNavigationPosition;
import slash.navigation.base.ExtendedSensorNavigationPosition;
import slash.navigation.base.Wgs84Position;
import slash.navigation.csv.CsvPosition;
import slash.navigation.gpx.GpxPosition;

import static org.apache.poi.ss.usermodel.CellType.NUMERIC;
import static slash.common.io.Transfer.parseCalendar;
import static slash.common.io.Transfer.parseCombinedCoordinates;
import static slash.common.io.Transfer.parseDouble;
import static slash.common.io.Transfer.toDouble;
import static slash.common.type.CompactCalendar.fromDate;
import static slash.navigation.base.ExtendedSensorNavigationPosition.transferExtendedSensorData;
import static slash.navigation.excel.ColumnType.*;
import static slash.navigation.excel.ColumnTypeToRowIndexMapping.DEFAULT;

/**
 * A position from Excel 97-2008 (.xls) and Excel 2008 (.xlsx) files.
 */

public class ExcelPosition extends BaseNavigationPosition implements ExtendedSensorNavigationPosition {
    private ColumnTypeToRowIndexMapping mapping;
    private Row row;
    private Double accelerationX, accelerationY, accelerationZ;

    public ExcelPosition(Row row, ColumnTypeToRowIndexMapping mapping) {
        this.row = row;
        this.mapping = mapping;
    }

    // a position not attached to a route gets its own copy of DEFAULT, so a column added to it (e.g. Heartbeat)
    // does not change DEFAULT for every route created later; its header row is its own row 0, where the value
    // then overwrites the column name
    public ExcelPosition(Double longitude, Double latitude, Double elevation, Double speed, CompactCalendar time, String description) {
        Workbook workbook = new HSSFWorkbook();
        Sheet sheet = workbook.createSheet("new sheet");
        this.row = sheet.createRow(0);
        this.mapping = DEFAULT.copy();
        setLongitude(longitude);
        setLatitude(latitude);
        setElevation(elevation);
        setSpeed(speed);
        setTime(time);
        setDescription(description);
    }

    Row getRow() {
        return row;
    }

    // rows are moved around by ExcelRoute, which binds the position to the row that holds its data
    void setRow(Row row) {
        this.row = row;
    }

    ColumnTypeToRowIndexMapping getMapping() {
        return mapping;
    }

    void setMapping(ColumnTypeToRowIndexMapping mapping) {
        this.mapping = mapping;
    }

    private Cell getCell(ColumnType type) {
        Integer index = mapping.getIndex(type);
        return index != null ? row.getCell(index) : null;
    }

    // a FORMULA cell has no value of its own; its effective type is the type of its cached result
    private static CellType effectiveType(Cell cell) {
        CellType cellType = cell.getCellType();
        return cellType.equals(CellType.FORMULA) ? cell.getCachedFormulaResultType() : cellType;
    }

    private Double getCellAsDouble(ColumnType type) {
        Cell cell = getCell(type);
        if (cell == null)
            return null;
        CellType cellType = effectiveType(cell);
        if (cellType.equals(NUMERIC))
            return cell.getNumericCellValue();
        if (cellType.equals(CellType.STRING))
            return parseDouble(cell.getStringCellValue(), false);
        return null;
    }

    private Short getCellAsShort(ColumnType type) {
        Double value = getCellAsDouble(type);
        return value != null ? value.shortValue() : null;
    }

    private String getCellAsString(ColumnType type) {
        Cell cell = getCell(type);
        if(cell == null)
            return null;
        CellType cellType = effectiveType(cell);
        if (cellType.equals(NUMERIC))
            return Double.toString(cell.getNumericCellValue());
        if (cellType.equals(CellType.STRING))
            return cell.getStringCellValue();
        if (cellType.equals(CellType.BOOLEAN))
            return Boolean.toString(cell.getBooleanCellValue());
        if (cellType.equals(CellType.BLANK))
            return "";
        return null;
    }

    private CompactCalendar getCellAsTime(ColumnType type) {
        Cell cell = getCell(type);
        if (cell == null)
            return null;
        CellType cellType = effectiveType(cell);
        if (cellType.equals(CellType.STRING))
            // tracker exports may store the time as plain text instead of a formatted date cell
            return parseCalendar(cell.getStringCellValue());
        if (cellType.equals(NUMERIC))
            return fromDate(cell.getDateCellValue());
        return null;
    }

    private double[] getCombinedCoordinates() {
        return parseCombinedCoordinates(getCellAsString(Coordinates));
    }

    private Cell getOrCreateCell(ColumnType type) {
        Integer index = mapping.getIndex(type);
        if (index == null) {
            // create a new column for the not yet represented column type behind the last column of the header and this row
            Row header = row.getSheet().getRow(mapping.getHeaderRowIndex());
            index = Math.max(Math.max(header.getLastCellNum(), row.getLastCellNum()), 0);
            header.createCell(index).setCellValue(type.name());
            mapping.add(index, type);
        }
        Cell cell = row.getCell(index);
        if (cell == null) {
            cell = row.createCell(index, type.getCellType());

            if(type.equals(Time)) {
                Workbook workbook = row.getSheet().getWorkbook();
                CellStyle cellStyle = workbook.createCellStyle();
                CreationHelper createHelper = workbook.getCreationHelper();
                cellStyle.setDataFormat(createHelper.createDataFormat().getFormat("m/d/yy h:mm"));
                cell.setCellStyle(cellStyle);
            }
        }
        return cell;
    }

    private void setCellAsDouble(ColumnType type, Double value) {
        Cell cell = getOrCreateCell(type);
        if (cell != null)
            cell.setCellValue(toDouble(value));
    }

    private void setCellAsShort(ColumnType type, Short value) {
        Cell cell = getOrCreateCell(type);
        if (cell != null)
            cell.setCellValue(toDouble(value));
    }

    private void setCellAsString(ColumnType type, String value) {
        Cell cell = getOrCreateCell(type);
        if (cell != null)
            cell.setCellValue(value);
    }

    private void setCellAsTime(ColumnType type, CompactCalendar value) {
        Cell cell = getOrCreateCell(type);
        if (cell != null) {
            if (value != null)
                cell.setCellValue(value.getTime());
            else
                cell.setCellValue(0);
        }
    }

    public Double getLongitude() {
        Double longitude = getCellAsDouble(Longitude);
        if (longitude == null) {
            double[] coordinates = getCombinedCoordinates();
            if (coordinates != null)
                longitude = coordinates[1];
        }
        return longitude;
    }

    public void setLongitude(Double longitude) {
        setCellAsDouble(Longitude, longitude);
    }

    public Double getLatitude() {
        Double latitude = getCellAsDouble(Latitude);
        if (latitude == null) {
            double[] coordinates = getCombinedCoordinates();
            if (coordinates != null)
                latitude = coordinates[0];
        }
        return latitude;
    }

    public void setLatitude(Double latitude) {
        setCellAsDouble(Latitude, latitude);
    }

    public Double getElevation() {
        return getCellAsDouble(Elevation);
    }

    public void setElevation(Double elevation) {
        setCellAsDouble(Elevation, elevation);
    }

    public CompactCalendar getTime() {
        return getCellAsTime(Time);
    }

    public void setTime(CompactCalendar time) {
        setCellAsTime(Time, time);
    }

    public Double getSpeed() {
        return getCellAsDouble(Speed);
    }

    public void setSpeed(Double speed) {
        setCellAsDouble(Speed, speed);
    }

    public Double getPressure() {
        return getCellAsDouble(Pressure);
    }

    public void setPressure(Double pressure) {
        setCellAsDouble(Pressure, pressure);
    }

    public Double getTemperature() {
        return getCellAsDouble(Temperature);
    }

    public void setTemperature(Double temperature) {
        setCellAsDouble(Temperature, temperature);
    }

    public Short getHeartBeat() {
        return getCellAsShort(Heartbeat);
    }

    public void setHeartBeat(Short heartBeat) {
        setCellAsShort(Heartbeat, heartBeat);
    }

    public Short getCadence() {
        return getCellAsShort(Cadence);
    }

    public void setCadence(Short cadence) {
        if (cadence != null)
            setCellAsShort(Cadence, cadence);
        else {
            // don't add an empty column, and don't write 0 for a position without cadence
            Cell cell = getCell(Cadence);
            if (cell != null)
                cell.setBlank();
        }
    }

    public Double getHeading() {
        return getCellAsDouble(Heading);
    }

    public void setHeading(Double heading) {
        setCellAsDouble(Heading, heading);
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

    public String getDescription() {
        return getCellAsString(Description);
    }

    public void setDescription(String description) {
        setCellAsString(Description, description);
    }

    public CsvPosition asCsvPosition() {
        CsvPosition position = super.asCsvPosition();
        transferExtendedSensorData(this, position);
        return position;
    }

    public ExcelPosition asMicrosoftExcelPosition() {
        return this;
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
