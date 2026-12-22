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

package slash.navigation.photo;

import org.apache.commons.imaging.ImageReadException;
import org.apache.commons.imaging.ImageWriteException;
import org.apache.commons.imaging.Imaging;
import org.apache.commons.imaging.common.ImageMetadata;
import org.apache.commons.imaging.common.RationalNumber;
import org.apache.commons.imaging.formats.jpeg.JpegImageMetadata;
import org.apache.commons.imaging.formats.jpeg.exif.ExifRewriter;
import org.apache.commons.imaging.formats.tiff.TiffDirectory;
import org.apache.commons.imaging.formats.tiff.TiffImageMetadata;
import org.apache.commons.imaging.formats.tiff.TiffImageMetadata.Directory;
import org.apache.commons.imaging.formats.tiff.taginfos.*;
import org.apache.commons.imaging.formats.tiff.write.TiffOutputDirectory;
import org.apache.commons.imaging.formats.tiff.write.TiffOutputSet;
import slash.common.type.CompactCalendar;
import slash.navigation.base.*;
import slash.navigation.common.NavigationPosition;

import java.awt.*;
import java.io.*;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

import static java.io.File.createTempFile;
import static java.lang.Integer.parseInt;
import static java.lang.Math.abs;
import static java.lang.String.format;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.util.Calendar.*;
import static java.util.Collections.singletonList;
import static org.apache.commons.imaging.formats.tiff.constants.ExifTagConstants.*;
import static org.apache.commons.imaging.formats.tiff.constants.GpsTagConstants.*;
import static org.apache.commons.imaging.formats.tiff.constants.TiffDirectoryConstants.*;
import static org.apache.commons.imaging.formats.tiff.constants.TiffTagConstants.*;
import static slash.common.helpers.ExceptionHelper.getLocalizedMessage;
import static slash.common.io.Directories.getTemporaryDirectory;
import static slash.common.io.InputOutput.copyAndClose;
import static slash.common.io.Transfer.*;
import static slash.common.type.CompactCalendar.fromCalendar;
import static slash.common.type.CompactCalendar.parseDate;
import static slash.common.type.ISO8601.formatDate;
import static slash.navigation.base.RouteCharacteristics.Waypoints;
import static slash.navigation.base.WaypointType.Photo;
import static slash.navigation.common.UnitConversion.nauticMilesToKiloMeter;
import static slash.navigation.common.UnitConversion.statuteMilesToKiloMeter;
import static slash.navigation.photo.TagState.NotTaggable;
import static slash.navigation.photo.TagState.Tagged;

/**
 * Reads a route with a position from Photo (.jpg) files with embedded EXIF and GPS metadata.
 *
 * @author Christian Pesch
 */
public class PhotoFormat extends SimpleFormat<Wgs84Route> {
    private static final Logger log = Logger.getLogger(PhotoFormat.class.getName());
    private static final Preferences preferences = Preferences.userNodeForPackage(PhotoFormat.class);

    private static final String DATE_FORMAT = "yyyy:MM:dd";
    private static final String DATE_TIME_FORMAT = "yyyy:MM:dd HH:mm:ss";
    private static final DecimalFormat XX_FORMAT = new DecimalFormat("00");
    private static final DecimalFormat XXXX_FORMAT = new DecimalFormat("0000");
    private static final int READ_BUFFER_SIZE = preferences.getInt("readBufferSize", 128 * 1024);

    public String getName() {
        return "Photo (" + getExtension() + ")";
    }

    public String getExtension() {
        return ".jpg";
    }

    public int getMaximumPositionCount() {
        return 1;
    }

    public boolean isSupportsMultipleRoutes() {
        return false;
    }

    public boolean isWritingRouteCharacteristics() {
        return false;
    }

    @SuppressWarnings("unchecked")
    public <P extends NavigationPosition> Wgs84Route createRoute(RouteCharacteristics characteristics, String name, List<P> positions) {
        return new Wgs84Route(this, characteristics, name, (List<Wgs84Position>) positions);
    }

    public void read(BufferedReader reader, String encoding, ParserContext<Wgs84Route> context) {
        // this format parses the InputStream directly but wants to derive from SimpleFormat to use Wgs84Route
        throw new UnsupportedOperationException();
    }

    public void write(Wgs84Route route, PrintWriter writer, int startIndex, int endIndex) {
        // this format parses the InputStream directly but wants to derive from SimpleFormat to use Wgs84Route
        throw new UnsupportedOperationException();
    }

    public void read(InputStream source, ParserContext<Wgs84Route> context) throws IOException {
        BufferedInputStream bufferedSource = new BufferedInputStream(source, READ_BUFFER_SIZE);
        bufferedSource.mark(READ_BUFFER_SIZE);

        try {
            Dimension size = Imaging.getImageSize(bufferedSource, null);
            if (size == null)
                return;

            PhotoPosition position = new PhotoPosition(NotTaggable, context.getStartDate(), "No EXIF data", null);

            bufferedSource.reset();
            ImageMetadata metadata = Imaging.getMetadata(bufferedSource, null);
            TiffImageMetadata tiffImageMetadata = extractTiffImageMetadata(metadata);
            if (tiffImageMetadata != null) {
                @SuppressWarnings("unchecked")
                List<Directory> directories = (List<Directory>) tiffImageMetadata.getDirectories();
                for (Directory directory : directories)
                    log.info("Reading EXIF directory " + directory);

                extendPosition(position, tiffImageMetadata, context.getStartDate());
            }

            bufferedSource.reset();
            File image = context.getFile();
            if (image == null)
                image = extractToTempFile(bufferedSource);
            position.setOrigin(image);
            position.setWaypointType(Photo);
            context.appendRoute(new Wgs84Route(this, Waypoints, null, new ArrayList<>(singletonList(position))));
        } catch (ImageReadException e) {
            throw new IOException("Image read error: " + e, e);
        }
    }

    private TiffImageMetadata extractTiffImageMetadata(ImageMetadata metadata) {
        TiffImageMetadata result = null;
        if (metadata instanceof JpegImageMetadata)
            result = ((JpegImageMetadata) metadata).getExif();
        else if (metadata instanceof TiffImageMetadata)
            result = (TiffImageMetadata) metadata;
        return result;
    }

    private File extractToTempFile(InputStream inputStream) throws IOException {
        File temp = createTempFile("photo", ".jpg", getTemporaryDirectory());
        temp.deleteOnExit();
        copyAndClose(inputStream, new FileOutputStream(temp));
        return temp;
    }

    private String parseRoot(TiffImageMetadata metadata, TagInfo tag) throws ImageReadException {
        TiffDirectory rootDirectory = metadata.findDirectory(DIRECTORY_TYPE_ROOT);
        return rootDirectory != null ? trim((String) rootDirectory.getFieldValue(tag)) : null;
    }

    private String parseMake(TiffImageMetadata metadata) throws ImageReadException {
        return parseRoot(metadata, TIFF_TAG_MAKE);
    }

    private String parseModel(TiffImageMetadata metadata) throws ImageReadException {
        return parseRoot(metadata, TIFF_TAG_MODEL);
    }

    private CompactCalendar parseDateTime(TiffImageMetadata metadata) throws ImageReadException {
        return parseDate(parseRoot(metadata, TIFF_TAG_DATE_TIME), DATE_TIME_FORMAT);
    }

    private String parseExif(TiffImageMetadata metadata, TagInfo tag) throws ImageReadException {
        TiffDirectory exifDirectory = metadata.findDirectory(DIRECTORY_TYPE_EXIF);
        return exifDirectory != null ? trim((String) exifDirectory.getFieldValue(tag)) : null;
    }

    private Integer parseExifInteger(TiffImageMetadata metadata, TagInfo tag) throws ImageReadException {
        TiffDirectory exifDirectory = metadata.findDirectory(DIRECTORY_TYPE_EXIF);
        if (exifDirectory == null)
            return null;
        Object fieldValue = exifDirectory.getFieldValue(tag);
        return fieldValue != null ? parseInt(fieldValue.toString()) : null;
    }

    private RationalNumber parseExifRationalNumber(TiffImageMetadata metadata, TagInfo tag) throws ImageReadException {
        TiffDirectory exifDirectory = metadata.findDirectory(DIRECTORY_TYPE_EXIF);
        if (exifDirectory == null)
            return null;
        return (RationalNumber) exifDirectory.getFieldValue(tag);
    }

    private String parseDescription(TiffImageMetadata metadata) throws ImageReadException {
        String imageDescription = parseRoot(metadata, TIFF_TAG_IMAGE_DESCRIPTION);
        if (imageDescription != null)
            return imageDescription;

        String userComment = parseExif(metadata, EXIF_TAG_USER_COMMENT);
        if (userComment != null && !userComment.startsWith("ASCII"))
            return stripNonValidXMLCharacters(userComment);

        String make = parseMake(metadata);
        String model = parseModel(metadata);
        CompactCalendar dateTime = parseDateTime(metadata);
        if (make != null && model != null)
            return trim(make + " " + model + " Photo" + (dateTime != null ? " from " + formatDate(dateTime) : ""));

        return "GPS";
    }

    private CompactCalendar parseExifTime(TiffImageMetadata metadata, CompactCalendar startDate) throws ImageReadException {
        String dateString = parseExif(metadata, EXIF_TAG_DATE_TIME_ORIGINAL);
        if (dateString == null)
            dateString = parseExif(metadata, EXIF_TAG_DATE_TIME_DIGITIZED);
        if (dateString == null)
            dateString = parseRoot(metadata, TIFF_TAG_DATE_TIME);
        return dateString != null ? parseDate(dateString, DATE_TIME_FORMAT) : startDate;
    }

    private RationalNumber getFieldValue(TiffDirectory directory, TagInfoRational tagInfoRational) {
        try {
            return directory.getFieldValue(tagInfoRational);
        } catch (ImageReadException e) {
            log.fine("Could not parse " + tagInfoRational + ": " + getLocalizedMessage(e));
            return null;
        }
    }

    private byte getFieldValue(TiffDirectory directory, TagInfoByte byteOrShort) {
        try {
            return directory.getFieldValue(byteOrShort);
        } catch (ImageReadException e) {
            log.fine("Could not parse " + byteOrShort + ": " + getLocalizedMessage(e));
        }

        TagInfoShort tagInfoShort = new TagInfoShort(byteOrShort.name, byteOrShort.tag, byteOrShort.directoryType);
        try {
            short fieldValue = directory.getFieldValue(tagInfoShort);
            return (byte) fieldValue;
        } catch (ImageReadException e) {
            log.fine("Could not parse " + tagInfoShort + ": " + getLocalizedMessage(e));
            return 0;
        }
    }

    private Double parseAltitude(TiffDirectory directory) throws ImageReadException {
        RationalNumber altitudeNumber = getFieldValue(directory, GPS_TAG_GPS_ALTITUDE);
        if (altitudeNumber == null)
            return null;

        double altitude = altitudeNumber.doubleValue();
        byte altitudeRef = getFieldValue(directory, GPS_TAG_GPS_ALTITUDE_REF);
        return altitudeRef == 1 ? -altitude : altitude;
    }

    private Double parseSpeed(TiffDirectory directory) throws ImageReadException {
        RationalNumber speedNumber = getFieldValue(directory, GPS_TAG_GPS_SPEED);
        if (speedNumber == null)
            return null;

        double speed = speedNumber.doubleValue();
        String speedRef = (String) directory.getFieldValue(GPS_TAG_GPS_SPEED_REF);
        if (speedRef != null) {
            if (GPS_TAG_GPS_SPEED_REF_VALUE_MPH.equals(speedRef))
                speed = statuteMilesToKiloMeter(speed);
            else if (GPS_TAG_GPS_SPEED_REF_VALUE_KNOTS.equals(speedRef))
                speed = nauticMilesToKiloMeter(speed);
        }
        return speed;
    }

    private CompactCalendar parseGPSTime(TiffDirectory directory, CompactCalendar startDate) throws ImageReadException {
        String dateString = (String) directory.getFieldValue(GPS_TAG_GPS_DATE_STAMP);
        CompactCalendar date = dateString != null ? parseDate(dateString, DATE_FORMAT) : startDate;
        RationalNumber[] timeStamp = (RationalNumber[]) directory.getFieldValue(GPS_TAG_GPS_TIME_STAMP);
        if (timeStamp != null) {
            Calendar calendar = date.getCalendar();
            calendar.set(HOUR, timeStamp[0].intValue());
            calendar.set(MINUTE, timeStamp[1].intValue());
            calendar.set(SECOND, timeStamp[2].intValue());
            date = fromCalendar(calendar);
        }
        return date;
    }

    private Double parseHeading(TiffDirectory directory) {
        RationalNumber heading = getFieldValue(directory, GPS_TAG_GPS_IMG_DIRECTION);
        return heading != null ? heading.doubleValue() : null;
    }

    private Integer parseSatellites(TiffDirectory directory) throws ImageReadException {
        String satellites = (String) directory.getFieldValue(GPS_TAG_GPS_SATELLITES);
        return satellites != null ? parseInteger(satellites) : null;
    }

    private boolean is2DimensionalMeasurement(TiffDirectory directory) throws ImageReadException {
        String measurementMode = (String) directory.getFieldValue(GPS_TAG_GPS_MEASURE_MODE);
        return measurementMode != null && measurementMode.equals(Integer.toString(GPS_TAG_GPS_MEASURE_MODE_VALUE_2_DIMENSIONAL_MEASUREMENT));
    }

    private Double parseDOP(TiffDirectory directory) {
        RationalNumber dop = getFieldValue(directory, GPS_TAG_GPS_DOP);
        return dop != null ? dop.doubleValue() : null;
    }

    private void extendPosition(PhotoPosition position, TiffImageMetadata metadata, CompactCalendar startDate) throws ImageReadException {
        TiffImageMetadata.GPSInfo gpsInfo = metadata.getGPS();
        if (gpsInfo != null) {
            position.setLongitude(gpsInfo.getLongitudeAsDegreesEast());
            position.setLatitude(gpsInfo.getLatitudeAsDegreesNorth());
            position.setTagState(Tagged);
        }

        CompactCalendar time = parseExifTime(metadata, startDate);
        TiffDirectory gpsDirectory = metadata.findDirectory(DIRECTORY_TYPE_GPS);
        if (gpsDirectory != null) {
            position.setElevation(parseAltitude(gpsDirectory));
            position.setSpeed(parseSpeed(gpsDirectory));
            time = parseGPSTime(gpsDirectory, time);

            position.setHeading(parseHeading(gpsDirectory));
            position.setSatellites(parseSatellites(gpsDirectory));
            Double dop = parseDOP(gpsDirectory);
            if (is2DimensionalMeasurement(gpsDirectory))
                position.setHdop(dop);
            else
                position.setPdop(dop);
        }
        position.setTime(time);

        position.setDescription(parseDescription(metadata));
        position.setMake(parseMake(metadata));
        position.setModel(parseModel(metadata));
        position.setWidth(parseExifInteger(metadata, EXIF_TAG_EXIF_IMAGE_WIDTH));
        position.setHeight(parseExifInteger(metadata, EXIF_TAG_EXIF_IMAGE_LENGTH));
        position.setfNumber(parseExifRationalNumber(metadata, EXIF_TAG_FNUMBER));
        position.setExposure(parseExifRationalNumber(metadata, EXIF_TAG_EXPOSURE_TIME));
        position.setFlash(parseExifInteger(metadata, EXIF_TAG_FLASH));
        position.setFocal(parseExifRationalNumber(metadata, EXIF_TAG_FOCAL_LENGTH));
        position.setPhotographicSensitivity(parseExifInteger(metadata, EXIF_TAG_ISO));
    }

    public void write(Wgs84Route route, OutputStream target, int startIndex, int endIndex) throws IOException {
        List<Wgs84Position> positions = route.getPositions();
        for (int i = startIndex; i < endIndex; i++) {
            PhotoPosition position = (PhotoPosition) positions.get(i);
            File source = position.getOrigin(File.class);
            if (source != null) {
                // since ExifRewriter requires a source and needs a target we create this here
                File backup = new File(source.getAbsolutePath() + ".bak");
                if(!source.renameTo(backup))
                    throw new IOException(format("Cannot rename %s to %s", source, backup));
                // NavigationFormatParser#write didn't create a FileOutputStream,
                // we're doing this here after the backup
                try (OutputStream outputStream = new FileOutputStream(source)) {
                    write(position, backup, outputStream);
                } catch (IOException | RuntimeException e) {
                    // the source is incomplete now, put the original back
                    Files.move(backup.toPath(), source.toPath(), REPLACE_EXISTING);
                    throw e;
                }

                if(!source.setLastModified(backup.lastModified()))
                    throw new IOException(format("Cannot set last modified for %s", source));
            }
        }
    }

    public void write(PhotoPosition position, File source, OutputStream target) throws IOException {
        try {
            ImageMetadata metadata = Imaging.getMetadata(source);
            TiffImageMetadata tiffImageMetadata = extractTiffImageMetadata(metadata);

            TiffOutputSet outputSet = null;
            if (tiffImageMetadata != null)
                outputSet = tiffImageMetadata.getOutputSet();
            if (outputSet == null)
                outputSet = new TiffOutputSet();

            TiffOutputDirectory rootDirectory = outputSet.getOrCreateRootDirectory();
            rootDirectory.removeField(TIFF_TAG_MAKE);
            rootDirectory.removeField(TIFF_TAG_MODEL);

            rootDirectory.add(TIFF_TAG_MAKE, position.getMake());
            rootDirectory.add(TIFF_TAG_MODEL, position.getModel());

            TiffOutputDirectory exifDirectory = outputSet.getOrCreateExifDirectory();
            exifDirectory.removeField(EXIF_TAG_USER_COMMENT);
            exifDirectory.removeField(EXIF_TAG_EXIF_IMAGE_WIDTH);
            exifDirectory.removeField(EXIF_TAG_EXIF_IMAGE_LENGTH);
            exifDirectory.removeField(EXIF_TAG_FNUMBER);
            exifDirectory.removeField(EXIF_TAG_EXPOSURE_TIME);
            exifDirectory.removeField(EXIF_TAG_FLASH);
            exifDirectory.removeField(EXIF_TAG_FOCAL_LENGTH);
            exifDirectory.removeField(EXIF_TAG_ISO);

            exifDirectory.add(EXIF_TAG_USER_COMMENT, position.getDescription());
            if (position.getWidth() != null)
                exifDirectory.add(EXIF_TAG_EXIF_IMAGE_WIDTH, position.getWidth().shortValue());
            if (position.getHeight() != null)
                exifDirectory.add(EXIF_TAG_EXIF_IMAGE_LENGTH, position.getHeight().shortValue());
            exifDirectory.add(EXIF_TAG_FNUMBER, position.getfNumber());
            exifDirectory.add(EXIF_TAG_EXPOSURE_TIME, position.getExposure());
            if (position.getFlash() != null)
                exifDirectory.add(EXIF_TAG_FLASH, position.getFlash().shortValue());
            exifDirectory.add(EXIF_TAG_FOCAL_LENGTH, position.getFocal());
            if (position.getPhotographicSensitivity() != null)
                exifDirectory.add(EXIF_TAG_ISO, position.getPhotographicSensitivity().shortValue());

            TiffOutputDirectory gpsDirectory = outputSet.getOrCreateGPSDirectory();
            gpsDirectory.removeField(GPS_TAG_GPS_VERSION_ID);
            gpsDirectory.add(GPS_TAG_GPS_VERSION_ID, (byte) 2, (byte) 3, (byte) 0, (byte) 0);

            gpsDirectory.removeField(GPS_TAG_GPS_LONGITUDE);
            gpsDirectory.removeField(GPS_TAG_GPS_LONGITUDE_REF);
            gpsDirectory.removeField(GPS_TAG_GPS_LATITUDE);
            gpsDirectory.removeField(GPS_TAG_GPS_LATITUDE_REF);
            gpsDirectory.removeField(GPS_TAG_GPS_ALTITUDE);
            gpsDirectory.removeField(GPS_TAG_GPS_ALTITUDE_REF);
            gpsDirectory.removeField(GPS_TAG_GPS_SPEED);
            gpsDirectory.removeField(GPS_TAG_GPS_SPEED_REF);
            gpsDirectory.removeField(GPS_TAG_GPS_DATE_STAMP);
            gpsDirectory.removeField(GPS_TAG_GPS_TIME_STAMP);
            gpsDirectory.removeField(GPS_TAG_GPS_IMG_DIRECTION);
            gpsDirectory.removeField(GPS_TAG_GPS_SATELLITES);
            gpsDirectory.removeField(GPS_TAG_GPS_MEASURE_MODE);
            gpsDirectory.removeField(GPS_TAG_GPS_DOP);

            if (position.getLongitude() != null && position.getLatitude() != null)
                outputSet.setGPSInDegrees(position.getLongitude(), position.getLatitude());

            if (position.getElevation() != null) {
                gpsDirectory.add(GPS_TAG_GPS_ALTITUDE, RationalNumber.valueOf(abs(position.getElevation())));
                gpsDirectory.add(GPS_TAG_GPS_ALTITUDE_REF, (byte) (position.getElevation() > 0 ? 0 : 1));
            }

            if (position.getSpeed() != null) {
                gpsDirectory.add(GPS_TAG_GPS_SPEED, RationalNumber.valueOf(position.getSpeed()));
                gpsDirectory.add(GPS_TAG_GPS_SPEED_REF, GPS_TAG_GPS_SPEED_REF_VALUE_KMPH);
            }

            if (position.getTime() != null) {
                Calendar calendar = position.getTime().getCalendar();

                gpsDirectory.add(GPS_TAG_GPS_TIME_STAMP,
                        RationalNumber.valueOf(calendar.get(HOUR_OF_DAY)),
                        RationalNumber.valueOf(calendar.get(MINUTE)),
                        RationalNumber.valueOf(calendar.get(SECOND)));
                String dateStamp = XXXX_FORMAT.format(calendar.get(YEAR)) + ":" +
                        XX_FORMAT.format(calendar.get(MONTH) + 1) + ":" +
                        XX_FORMAT.format(calendar.get(DAY_OF_MONTH));
                gpsDirectory.add(GPS_TAG_GPS_DATE_STAMP, dateStamp);
            }

            if (position.getHeading() != null)
                gpsDirectory.add(GPS_TAG_GPS_IMG_DIRECTION, RationalNumber.valueOf(position.getHeading()));

            if (position.getSatellites() != null)
                gpsDirectory.add(GPS_TAG_GPS_SATELLITES, position.getSatellites().toString());

            if (position.getPdop() != null) {
                gpsDirectory.add(GPS_TAG_GPS_MEASURE_MODE, Integer.toString(GPS_TAG_GPS_MEASURE_MODE_VALUE_3_DIMENSIONAL_MEASUREMENT));
                gpsDirectory.add(GPS_TAG_GPS_DOP, RationalNumber.valueOf(position.getPdop()));
            } else if (position.getHdop() != null) {
                gpsDirectory.add(GPS_TAG_GPS_MEASURE_MODE, Integer.toString(GPS_TAG_GPS_MEASURE_MODE_VALUE_2_DIMENSIONAL_MEASUREMENT));
                gpsDirectory.add(GPS_TAG_GPS_DOP, RationalNumber.valueOf(position.getHdop()));
            }

            new ExifRewriter().updateExifMetadataLossless(source, target, outputSet);
        } catch (ImageReadException | ImageWriteException e) {
            throw new IOException(e);
        }
    }
}
