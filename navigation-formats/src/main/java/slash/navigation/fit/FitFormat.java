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

package slash.navigation.fit;

import com.garmin.fit.*;
import slash.navigation.base.*;
import slash.navigation.common.NavigationPosition;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.logging.Logger;

import static com.garmin.fit.Fit.ProtocolVersion.V2_0;
import static java.lang.String.format;
import static java.nio.ByteOrder.LITTLE_ENDIAN;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static slash.common.helpers.ExceptionHelper.getLocalizedMessage;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;
import static slash.navigation.base.RouteComments.commentPositions;

/**
 * Reads and writes Garmin FIT (.fit) files.
 *
 * @author Christian Pesch
 */

public class FitFormat extends SimpleFormat<Wgs84Route> {
    static final Logger log = Logger.getLogger(FitFormat.class.getName());
    private static final int MINIMUM_HEADER_SIZE = 12;
    private static final int HEADER_SIZE_WITH_CRC = 14;
    private static final int CRC_SIZE = 2;

    public String getName() {
        return "Garmin FIT (*" + getExtension() + ")";
    }

    public String getExtension() {
        return ".fit";
    }

    public int getMaximumPositionCount() {
        return UNLIMITED_MAXIMUM_POSITION_COUNT;
    }

    public boolean isSupportsReading() {
        return true;
    }

    public boolean isSupportsWriting() {
        return true;
    }

    public boolean isSupportsMultipleRoutes() {
        return false;
    }

    @SuppressWarnings({"unchecked"})
    public <P extends NavigationPosition> Wgs84Route createRoute(RouteCharacteristics characteristics, String name, List<P> positions) {
        return new Wgs84Route(this, characteristics, name, (List<Wgs84Position>) positions);
    }

    public void read(BufferedReader reader, String encoding, ParserContext<Wgs84Route> context) {
        // this format parses the InputStream directly but wants to derive from SimpleFormat to use Wgs84Route
        throw new UnsupportedOperationException();
    }

    public void read(InputStream source, ParserContext<Wgs84Route> context) throws IOException {
        source.mark(MINIMUM_HEADER_SIZE);
        boolean isFit = isHeader(source.readNBytes(MINIMUM_HEADER_SIZE), 0);
        source.reset();
        if (!isFit)
            throw new IllegalArgumentException(format("FIT integrity check failed: %s", context.getFile()));

        MesgParser parser = new MesgParser();
        parser.setName(context.getFile().getName());
        readSegments(source.readAllBytes(), parser, context);

        // unnamed course points get the same default description as other unnamed positions
        commentPositions(parser.getCoursePoints());

        if (parser.isLineAndCoursePoints()) {
            context.appendRoute(new Wgs84Route(this, Track, parser.getName(), parser.getLinePositions()));
            context.appendRoute(new Wgs84Route(this, Waypoints, parser.getName(), parser.getCoursePoints()));
        } else {
            List<Wgs84Position> positions = parser.getPositions();
            if (!positions.isEmpty())
                context.appendRoute(new Wgs84Route(this, parser.getCharacteristics(), parser.getName(), positions));
        }
    }

    /**
     * A FIT file may consist of several FIT files chained one after another. A broken segment
     * after the first one ends reading but keeps what has been read before.
     */
    private void readSegments(byte[] bytes, MesgParser parser, ParserContext<Wgs84Route> context) throws IOException {
        int offset = 0;
        while (offset < bytes.length) {
            if (offset > 0 && !isHeader(bytes, offset)) {
                log.warning(format("Ignoring %d bytes after FIT data in %s", bytes.length - offset, context.getFile()));
                break;
            }

            int length = getSegmentLength(bytes, offset);
            try {
                readSegment(new ByteArrayInputStream(bytes, offset, length), parser, context);
            } catch (IllegalArgumentException | FitRuntimeException e) {
                if (offset == 0)
                    throw e;
                log.warning(format("Ignoring broken chained FIT data at offset %d in %s: %s", offset, context.getFile(), getLocalizedMessage(e)));
                break;
            }
            offset += length;
        }
    }

    private boolean isHeader(byte[] bytes, int offset) {
        return bytes.length - offset >= MINIMUM_HEADER_SIZE &&
                (bytes[offset] == MINIMUM_HEADER_SIZE || bytes[offset] == HEADER_SIZE_WITH_CRC) &&
                new String(bytes, offset + 8, 4, US_ASCII).equals(".FIT");
    }

    private int getSegmentLength(byte[] bytes, int offset) {
        int remaining = bytes.length - offset;
        long dataSize = ByteBuffer.wrap(bytes, offset + 4, 4).order(LITTLE_ENDIAN).getInt() & 0xFFFFFFFFL;
        // without a data size the end of the segment is unknown, see the fallback in readSegment()
        if (dataSize == 0)
            return remaining;
        return (int) Math.min(remaining, bytes[offset] + dataSize + CRC_SIZE);
    }

    private void readSegment(InputStream source, MesgParser parser, ParserContext<Wgs84Route> context) throws IOException {
        Decode decode = new Decode();
        MesgBroadcaster broadcaster = new MesgBroadcaster(decode);
        broadcaster.addListener(new MesgLogger());
        broadcaster.addListener((CourseMesgListener) parser);
        broadcaster.addListener((CoursePointMesgListener) parser);
        broadcaster.addListener((FileIdMesgListener) parser);
        broadcaster.addListener((GpsMetadataMesgListener) parser);
        broadcaster.addListener((RecordMesgListener) parser);
        broadcaster.addListener((SegmentPointMesgListener) parser);

        // +1 since Decoder is reading until the buffer is completely processed plus one to allow for #reset()
        source.mark(source.available() + 1);
        if (!decode.checkFileIntegrity(source))
            throw new IllegalArgumentException(format("FIT integrity check failed: %s", context.getFile()));

        source.reset();
        try {
            decode.read(source, broadcaster);
        } catch (FitRuntimeException e) {
            // If a file with 0 data size in it's header has been encountered, attempt to keep processing the file
            if (decode.getInvalidFileDataSize()) {
                decode.nextFile();
                decode.read(source, broadcaster);
            } else {
                throw new IllegalArgumentException(format("Cannot decode fit file %s: %s", context.getFile(), getLocalizedMessage(e)));
            }
        }
    }

    public void write(Wgs84Route route, PrintWriter writer, int startIndex, int endIndex) {
        // this format parses the InputStream directly but wants to derive from SimpleFormat to use Wgs84Route
        throw new UnsupportedOperationException();
    }

    public void write(Wgs84Route route, OutputStream target, int startIndex, int endIndex) throws IOException {
        BufferEncoder encoder = new BufferEncoder(V2_0);
        List<Mesg> mesgs = new MesgCreator().createMesgs(route, getCreator(), startIndex, endIndex);
        encoder.write(mesgs);
        byte[] bytes = encoder.close();
        target.write(bytes);
    }
}

