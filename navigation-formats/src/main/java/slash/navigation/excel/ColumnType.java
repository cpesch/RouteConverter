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

import org.apache.poi.ss.usermodel.CellType;

import java.util.List;

import static java.util.Arrays.asList;
import static org.apache.poi.ss.usermodel.CellType.NUMERIC;
import static org.apache.poi.ss.usermodel.CellType.STRING;

/**
 * Enumeration of supported column types.
 *
 * @author Christian Pesch
 */

enum ColumnType {
    Latitude(NUMERIC, "Breite", "Breitengrad", "lat"),
    Longitude(NUMERIC, "L\u00e4nge", "L\u00e4ngengrad", "lon", "lng", "long"),
    Elevation(NUMERIC, "H\u00f6he", "Altitude"),
    Speed(NUMERIC, "Geschwindigkeit"),
    Heading(NUMERIC, "Richtung", "Kurs", "Heading", "Course", "Direction"),
    Pressure(NUMERIC, "Druck", "Pressure"),
    Temperature(NUMERIC, "Temperatur", "Temperature"),
    Heartbeat(NUMERIC, "Heartbeat", "hr", "Herzschlag", "Herzschlagfrequenz"),
    Cadence(NUMERIC, "Cadence", "cad", "Kadenz", "Trittfrequenz"),
    Time(NUMERIC, "Zeit", "Timestamp", "Zeitstempel", "Date", "Datum", "Positionszeit", "Position time", "Positiontime"),
    Description(STRING, "Beschreibung", "Comment", "Kommentar"),
    Coordinates(STRING, "Koordinaten"),
    Unsupported(STRING);

    private final CellType cellType;
    private final List<String> alternativeNames;

    ColumnType(CellType cellType, String... alternativeNames) {
        this.cellType = cellType;
        this.alternativeNames = asList(alternativeNames);
    }

    public CellType getCellType() {
        return cellType;
    }

    public List<String> getAlternativeNames() {
        return alternativeNames;
    }
}
