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

    Copyright (C) 2026 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.copilot;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import slash.navigation.base.*;
import slash.navigation.common.NavigationPosition;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static java.util.Locale.ROOT;
import static slash.common.io.Transfer.UTF8_ENCODING;
import static slash.common.io.Transfer.trim;
import static slash.navigation.base.RouteCharacteristics.Route;

/**
 * Reads CoPilot 10 (.trp) files, which are JSON documents. Unlike the text files of
 * CoPilot 6 to 9 they cannot be written yet, so this is not a {@link CoPilotFormat}.
 *
 * @author Christian Pesch
 */

public class CoPilot10Format extends SimpleFormat<Wgs84Route> {
    private static final Logger log = Logger.getLogger(CoPilot10Format.class.getName());
    private static final double INTEGER_FACTOR = 1000000.0;
    private static final String DATA_VERSION = "Data Version:"; // the colon is part of the key
    private static final String TRIP = "Trip";
    private static final String ROUTE_FILE_EXTENSION = ".trp";

    public String getExtension() {
        return ROUTE_FILE_EXTENSION;
    }

    public String getName() {
        return "CoPilot 10 (*" + getExtension() + ")";
    }

    public int getMaximumPositionCount() {
        return UNLIMITED_MAXIMUM_POSITION_COUNT;
    }

    public boolean isSupportsWriting() {
        return false;
    }

    @SuppressWarnings("unchecked")
    public <P extends NavigationPosition> Wgs84Route createRoute(RouteCharacteristics characteristics, String name, List<P> positions) {
        return new Wgs84Route(this, characteristics, name, (List<Wgs84Position>) positions);
    }

    public void read(InputStream source, ParserContext<Wgs84Route> context) throws IOException {
        read(source, UTF8_ENCODING, context);
    }

    public void read(BufferedReader reader, String encoding, ParserContext<Wgs84Route> context) throws IOException {
        JsonNode trip;
        try {
            trip = readTrip(reader);
        } catch (JsonProcessingException e) {
            // every .trp file and every file with an unknown extension is probed
            log.fine("Not a CoPilot 10 file: " + e.getMessage());
            return;
        }
        if (trip == null || !trip.path("Stops").isArray())
            return;

        List<Wgs84Position> positions = new ArrayList<>();
        for (JsonNode stop : trip.path("Stops"))
            positions.add(parsePosition(stop.path("StopInfo")));

        if (!positions.isEmpty())
            context.appendRoute(createRoute(Route, parseRouteName(text(trip, "Name")), positions));
    }

    /**
     * Returns the "Trip" of a CoPilot 10 file or null. Stops after the first field if it is not
     * "Data Version:", so that other JSON documents are rejected without being parsed completely.
     */
    private JsonNode readTrip(BufferedReader reader) throws IOException {
        try (JsonParser parser = new ObjectMapper().createParser(reader)) {
            if (parser.nextToken() != JsonToken.START_OBJECT || !DATA_VERSION.equals(parser.nextFieldName()))
                return null;
            parser.nextToken();
            parser.skipChildren();

            String fieldName;
            while ((fieldName = parser.nextFieldName()) != null) {
                parser.nextToken();
                if (TRIP.equals(fieldName))
                    return parser.readValueAsTree();
                parser.skipChildren();
            }
            return null;
        }
    }

    private Wgs84Position parsePosition(JsonNode stopInfo) {
        String name = text(stopInfo, "Name");
        String address = CoPilotFormat.asDescription(text(stopInfo, "State"), text(stopInfo, "ZipCode"),
                text(stopInfo, "City"), text(stopInfo, "Jurisidiction"), // spelled like this by CoPilot
                text(stopInfo, "Address"));
        String description = name == null ? address : address == null ? name : name + ", " + address;
        return new Wgs84Position(coordinate(stopInfo, "Longitude"), coordinate(stopInfo, "Latitude"),
                null, null, null, description);
    }

    private static String text(JsonNode node, String fieldName) {
        return trim(node.path(fieldName).asText(null));
    }

    private static Double coordinate(JsonNode node, String fieldName) {
        JsonNode value = node.path(fieldName);
        return value.isNumber() ? value.asDouble() / INTEGER_FACTOR : null;
    }

    /**
     * The trip name is the path of a file on the device, like "/storage/.../save/Copilot.trp".
     */
    private String parseRouteName(String tripName) {
        if (tripName == null)
            return null;
        String name = tripName.substring(Math.max(tripName.lastIndexOf('/'), tripName.lastIndexOf('\\')) + 1);
        if (name.toLowerCase(ROOT).endsWith(ROUTE_FILE_EXTENSION))
            name = name.substring(0, name.length() - ROUTE_FILE_EXTENSION.length());
        return trim(name);
    }

    public void write(Wgs84Route route, PrintWriter writer, int startIndex, int endIndex) {
        throw new UnsupportedOperationException("CoPilot10Format is read-only");
    }
}
