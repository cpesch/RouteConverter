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
package slash.navigation.base;

import slash.navigation.alan.AlanTrackLogFormat;
import slash.navigation.alan.AlanWaypointsAndRoutesFormat;
import slash.navigation.ozi.*;
import slash.navigation.bcr.MTP0607Format;
import slash.navigation.bcr.MTP0809Format;
import slash.navigation.columbus.ColumbusFusionFormat;
import slash.navigation.columbus.ColumbusGpsBinaryFormat;
import slash.navigation.columbus.ColumbusGpsType1Format;
import slash.navigation.columbus.ColumbusGpsType2Format;
import slash.navigation.columbus.GarbleColumbusGpsType1Format;
import slash.navigation.compegps.*;
import slash.navigation.copilot.CoPilot10Format;
import slash.navigation.copilot.CoPilot6Format;
import slash.navigation.copilot.CoPilot7Format;
import slash.navigation.copilot.CoPilot8Format;
import slash.navigation.copilot.CoPilot9Format;
import slash.navigation.csv.CsvCommaFormat;
import slash.navigation.csv.CsvSemicolonFormat;
import slash.navigation.csv.Flightradar24Format;
import slash.navigation.excel.MicrosoftExcel2008Format;
import slash.navigation.excel.MicrosoftExcel97Format;
import slash.navigation.fit.FitFormat;
import slash.navigation.fpl.GarminFlightPlanFormat;
import slash.navigation.garmin.GarminMapSource5Format;
import slash.navigation.garmin.GarminMapSource6Format;
import slash.navigation.garmin.GarminPcx5Format;
import slash.navigation.garmin.GarminPoiDbFormat;
import slash.navigation.garmin.GarminPoiFormat;
import slash.navigation.garmin.GarminTxtFormat;
import slash.navigation.geojson.GeoJsonFormat;
import slash.navigation.googletakeout.GoogleCommuteRoutesFormat;
import slash.navigation.googletakeout.GoogleSavedListFormat;
import slash.navigation.googletimeline.GoogleTimelineFormat;
import slash.navigation.gopal.GoPal3RouteFormat;
import slash.navigation.gopal.GoPal5RouteFormat;
import slash.navigation.gopal.GoPal7RouteFormat;
import slash.navigation.gopal.GoPalTrackFormat;
import slash.navigation.gpx.GarbleGpx10Format;
import slash.navigation.gpx.GarbleGpx11Format;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gtm.GpsTrackMakerFormat;
import slash.navigation.holux.HoluxM241BinaryFormat;
import slash.navigation.holux.MtkLoggerBinaryFormat;
import slash.navigation.igc.FlightRecorderDataFormat;
import slash.navigation.igo.Igo8TrackFormat;
import slash.navigation.itn.TomTom5RouteFormat;
import slash.navigation.itn.TomTom8RouteFormat;
import slash.navigation.itn.TomTom95RouteFormat;
import slash.navigation.klicktel.KlickTelRouteFormat;
import slash.navigation.kml.*;
import slash.navigation.lmx.NokiaLandmarkExchangeFormat;
import slash.navigation.lnm.LittleNavmapFlightPlanFormat;
import slash.navigation.magellan.MagellanMapSendFormat;
import slash.navigation.loc.GeoCachingFormat;
import slash.navigation.mm.MagicMaps2GoFormat;
import slash.navigation.mm.MagicMapsIktFormat;
import slash.navigation.mm.MagicMapsPthFormat;
import slash.navigation.msfs.MSFSFlightPlanFormat;
import slash.navigation.nmea.GarbleNmeaFormat;
import slash.navigation.nmea.MagellanExploristFormat;
import slash.navigation.nmea.MagellanRouteFormat;
import slash.navigation.nmea.NmeaFormat;
import slash.navigation.nmn.*;
import slash.navigation.ovl.OvlFormat;
import slash.navigation.photo.PhotoFormat;
import slash.navigation.rtz.RtzFormat;
import slash.navigation.seeyou.SeeYouWaypointFormat;
import slash.navigation.simple.*;
import slash.navigation.tcx.Tcx1Format;
import slash.navigation.tcx.Tcx2Format;
import slash.navigation.tomtom.TomTomPoiFormat;
import slash.navigation.tef.TourExchangeFormat;
import slash.navigation.topo.NationalGeographicTopo3Format;
import slash.navigation.tour.TourFormat;
import slash.navigation.url.*;
import slash.navigation.viamichelin.ViaMichelinFormat;
import slash.navigation.wbt.WintecWbt201Tk1Format;
import slash.navigation.wbt.WintecWbt201Tk2Format;
import slash.navigation.wbt.WintecWbt202TesFormat;
import slash.navigation.zip.ZipFormat;
import slash.navigation.xplane.XPlaneFlightPlanFormat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static java.util.Locale.ROOT;

/**
 * Managed the navigation formats.
 *
 * @author Christian Pesch
 */

public class NavigationFormatRegistry {
    /**
     * Extensions that clearly name their content, mapped to the extension the formats that read that content
     * declare: photos are read by the one {@link PhotoFormat} that declares ".jpg". A file with such an
     * extension is only probed by the formats of its group, see {@link #getReadFormatsForExtension(String)}.
     */
    private static final Map<String, String> STRICT_EXTENSIONS = Map.ofEntries(
            Map.entry(".csv", ".csv"),
            Map.entry(".json", ".json"),
            Map.entry(".gpx", ".gpx"),
            Map.entry(".kml", ".kml"),
            Map.entry(".kmz", ".kmz"),
            Map.entry(".tcx", ".tcx"),
            Map.entry(".fit", ".fit"),
            Map.entry(".jpg", ".jpg"),
            Map.entry(".jpeg", ".jpg"),
            Map.entry(".png", ".jpg"),
            Map.entry(".heic", ".jpg")
    );

    /**
     * Formats that declare another extension but read the content of a strict extension as well:
     * the POI, Kompass, Glopus, GPS Tuner and Kienzle formats read comma or semicolon separated lists of
     * coordinates that are often saved as .csv, the Navigon Cruiser route is a JSON document. The added
     * formats follow the declared ones in registry order, as they do in getReadFormatsPreferredByExtension.
     */
    private static final Map<String, List<Class<? extends NavigationFormat<?>>>> ADDED_TO_GROUP = Map.of(
            ".csv", List.of(NavigatingPoiWarnerFormat.class, OpelNaviFormat.class, GarminPoiDbFormat.class,
                    KompassFormat.class, GlopusFormat.class, GpsTunerFormat.class, KienzleGpsFormat.class),
            ".json", List.of(NavigonCruiserFormat.class)
    );

    private final List<Class<? extends NavigationFormat<?>>> formats = new ArrayList<>();

    public NavigationFormatRegistry() {
        // native formats
        addFormat(NmnUrlFormat.class);
        addFormat(GoogleMapsUrlFormat.class);
        addFormat(KurvigerUrlFormat.class);
        addFormat(MotoPlanerUrlFormat.class);
        addFormat(GeoHackUrlFormat.class);
        addFormat(UrlFormat.class);
        addFormat(NmeaFormat.class);
        addFormat(MTP0809Format.class);
        addFormat(MTP0607Format.class);
        addFormat(TomTom95RouteFormat.class);
        addFormat(TomTom8RouteFormat.class);
        addFormat(TomTom5RouteFormat.class);
        addFormat(Igo8RouteFormat.class);
        addFormat(Kml22Format.class);
        addFormat(Kmz22Format.class);
        addFormat(Kml22BetaFormat.class);
        addFormat(Kmz22BetaFormat.class);
        addFormat(Kml21Format.class);
        addFormat(Kmz21Format.class);
        addFormat(Kml20Format.class);
        addFormat(Kmz20Format.class);
        addFormat(Gpx11Format.class);
        addFormat(Gpx10Format.class);
        addFormat(Nmn7Format.class);
        addFormat(Nmn6FavoritesFormat.class);
        addFormat(Nmn6Format.class);
        addFormat(Nmn5Format.class);
        addFormat(Nmn4Format.class);
        addFormat(WebPageFormat.class);
        addFormat(GpsTunerFormat.class);
        addFormat(HaicomLoggerFormat.class);
        addFormat(CoPilot7Format.class);
        addFormat(CoPilot9Format.class);
        addFormat(CoPilot8Format.class);
        addFormat(CoPilot6Format.class);
        // after the other CoPilot formats: the parser reports the first format that does not decline
        // a file without positions, and that should not be a format which cannot be saved
        addFormat(CoPilot10Format.class);
        addFormat(Route66Format.class);
        addFormat(KompassFormat.class);
        addFormat(GlopusFormat.class);
        addFormat(ColumbusGpsType1Format.class);
        addFormat(ColumbusGpsType2Format.class);
        addFormat(ColumbusFusionFormat.class);
        addFormat(QstarzQ1000Format.class);
        addFormat(Iblue747Format.class);
        addFormat(SygicAsciiFormat.class);
        addFormat(SygicUnicodeFormat.class);
        addFormat(MagicMapsPthFormat.class);
        addFormat(GoPal7RouteFormat.class);
        addFormat(GoPal5RouteFormat.class);
        addFormat(GoPal3RouteFormat.class);
        addFormat(OvlFormat.class);
        addFormat(TourFormat.class);
        addFormat(ViaMichelinFormat.class);
        addFormat(MagicMapsIktFormat.class);
        addFormat(MagicMaps2GoFormat.class);
        addFormat(MagellanExploristFormat.class);
        addFormat(MagellanRouteFormat.class);
        addFormat(Tcx2Format.class);
        addFormat(Tcx1Format.class);
        addFormat(NokiaLandmarkExchangeFormat.class);
        addFormat(KlickTelRouteFormat.class);
        addFormat(GarminFlightPlanFormat.class);
        addFormat(RtzFormat.class);
        addFormat(WintecWbt201Tk1Format.class);
        addFormat(WintecWbt201Tk2Format.class);
        addFormat(ColumbusGpsBinaryFormat.class);
        addFormat(NavilinkFormat.class);
        addFormat(NavigonCruiserFormat.class);
        addFormat(GoRiderGpsFormat.class);
        addFormat(KienzleGpsFormat.class);
        addFormat(GroundTrackFormat.class);
        addFormat(OpelNaviFormat.class);
        addFormat(NavigatingPoiWarnerFormat.class);
        addFormat(NmnRouteFormat.class);
        addFormat(ApeMapFormat.class);
        addFormat(PhotoFormat.class);
        addFormat(MicrosoftExcel97Format.class);
        addFormat(MicrosoftExcel2008Format.class);
        addFormat(FitFormat.class);
        addFormat(GoogleTimelineFormat.class);
        // after Google Timeline, which reads the big Records.json files first
        addFormat(GoogleCommuteRoutesFormat.class);
        addFormat(GeoJsonFormat.class);
        addFormat(GoogleSavedListFormat.class);
        addFormat(MSFSFlightPlanFormat.class);
        addFormat(XPlaneFlightPlanFormat.class);
        addFormat(LittleNavmapFlightPlanFormat.class);

        // kind of meta-format
        addFormat(ZipFormat.class);

        // formats RouteConverter 3.8 and older read and wrote with GPSBabel
        addFormat(GarminMapSource6Format.class);
        addFormat(GarminMapSource5Format.class);
        addFormat(TourExchangeFormat.class);
        addFormat(NationalGeographicTopo3Format.class);
        addFormat(MagellanMapSendFormat.class);
        addFormat(AlanTrackLogFormat.class);
        addFormat(AlanWaypointsAndRoutesFormat.class);
        addFormat(OziExplorerRouteFormat.class);
        addFormat(OziExplorerTrackFormat.class);
        addFormat(OziExplorerWaypointFormat.class);
        addFormat(CompeGPSDataRouteFormat.class);
        addFormat(CompeGPSDataTrackFormat.class);
        addFormat(CompeGPSDataWaypointFormat.class);
        addFormat(GarminPcx5Format.class);
        addFormat(GarminTxtFormat.class);
        addFormat(GeoCachingFormat.class);
        addFormat(GoPalTrackFormat.class);
        addFormat(TomTomPoiFormat.class);
        addFormat(HoluxM241BinaryFormat.class);
        addFormat(MtkLoggerBinaryFormat.class);
        addFormat(FlightRecorderDataFormat.class);
        addFormat(WintecWbt202TesFormat.class);
        addFormat(GpsTrackMakerFormat.class);
        // before the CSV formats, which would otherwise read the "lat" and "lon" columns of a CUP file
        addFormat(SeeYouWaypointFormat.class);

        // greedy native formats
        addFormat(CsvCommaFormat.class);
        addFormat(CsvSemicolonFormat.class);
        addFormat(Flightradar24Format.class);

        // second try for broken files
        addFormat(GarbleColumbusGpsType1Format.class);
        addFormat(GarbleNmeaFormat.class);
        addFormat(GarbleHaicomLoggerFormat.class);
        addFormat(GarbleGpx10Format.class);
        addFormat(GarbleGpx11Format.class);
        addFormat(GarbleKml21Format.class);
        addFormat(GarbleKml21LittleEndianFormat.class);
        addFormat(GarbleKmz21Format.class);
        addFormat(GarbleKmz21LittleEndianFormat.class);
        addFormat(GarbleKml22BetaFormat.class);
        addFormat(GarbleKml22Format.class);
        addFormat(GarbleNavilinkFormat.class);

        // greedy formats that replaced GPSBabel
        addFormat(GarminPoiFormat.class);
        addFormat(Igo8TrackFormat.class);
        addFormat(GarminPoiDbFormat.class);
    }

    private void addFormat(Class<? extends NavigationFormat<?>> format) {
        formats.add(format);
    }

    protected boolean includeReadFormat(NavigationFormat<?> format) {
        return true;
    }

    // getFormatInstances() reflectively instantiates each registered format class, so every
    // instance is concretely typed as NavigationFormat<SomeRouteSubclass> - never literally
    // NavigationFormat<BaseRoute<?, ?>>, even though every route subclass extends BaseRoute<?, ?>.
    // Java's invariant generics cannot verify that across independently-typed instances, so this
    // single package-visible cast is the one place that launders the type; NavigationFormatParser
    // reuses it instead of declaring its own (rc/RouteConverter#174).
    @SuppressWarnings("unchecked")
    static NavigationFormat<BaseRoute<?, ?>> widen(NavigationFormat<?> format) {
        return (NavigationFormat<BaseRoute<?, ?>>) format;
    }

    private List<NavigationFormat<BaseRoute<?, ?>>> getFormatInstances(boolean includeReadableFormats, boolean includeWritableFormats) {
        List<NavigationFormat<BaseRoute<?, ?>>> result = new ArrayList<>();
        for (Class<? extends NavigationFormat<?>> formatClass : formats) {
            try {
                NavigationFormat<?> format = formatClass.getDeclaredConstructor().newInstance();
                if (includeReadableFormats && format.isSupportsReading() && includeReadFormat(format) ||
                        includeWritableFormats && format.isSupportsWriting())
                    result.add(widen(format));
            } catch (Exception e) {
                throw new IllegalArgumentException("Cannot instantiate " + formatClass, e);
            }
        }
        return result;
    }

    public List<NavigationFormat<BaseRoute<?, ?>>> getReadFormats() {
        return getFormatInstances(true, false);
    }

    public List<NavigationFormat<BaseRoute<?, ?>>> getWriteFormats() {
        return getFormatInstances(false, true);
    }

    private List<NavigationFormat<BaseRoute<?, ?>>> sortByName(List<NavigationFormat<BaseRoute<?, ?>>> formats) {
        // sorted via List.sort() rather than an array, since a generic array of a parameterized
        // type (NavigationFormat<BaseRoute<?, ?>>[]) cannot be created in Java
        List<NavigationFormat<BaseRoute<?, ?>>> result = new ArrayList<>(formats);
        result.sort(Comparator.comparing(f -> f.getName().toLowerCase(ROOT)));
        return result;
    }

    public List<NavigationFormat<BaseRoute<?, ?>>> getFormatsSortedByName() {
        return sortByName(getFormatInstances(true, true));
    }

    private List<NavigationFormat<BaseRoute<?, ?>>> filterByGarble(List<NavigationFormat<BaseRoute<?, ?>>> formats) {
        List<NavigationFormat<BaseRoute<?, ?>>> result = new ArrayList<>();
        for(NavigationFormat<BaseRoute<?, ?>> format : formats) {
            if(!(format instanceof GarbleNavigationFormat))
                result.add(format);
        }
        return result;
    }

    public List<NavigationFormat<BaseRoute<?, ?>>> getReadFormatsSortedByName() {
        return sortByName(filterByGarble(getReadFormats()));
    }

    public List<NavigationFormat<BaseRoute<?, ?>>> getWriteFormatsSortedByName() {
        return sortByName(filterByGarble(getWriteFormats()));
    }

    public List<BaseUrlParsingFormat> getUrlParsingFormats() {
        List<BaseUrlParsingFormat> result = new ArrayList<>();
        for(NavigationFormat<?> format : getReadFormats()) {
            if(format instanceof BaseUrlParsingFormat)
                result.add((BaseUrlParsingFormat)format);
        }
        return result;
    }

    public List<NavigationFormat<?>> getWriteFormatsWithPreferredFormats(List<NavigationFormat<?>> preferredFormats) {
        List<NavigationFormat<?>> formats = new ArrayList<>(getWriteFormatsSortedByName());
        formats.removeAll(preferredFormats);
        formats.addAll(0, preferredFormats);
        return formats;
    }

    public List<NavigationFormat<BaseRoute<?, ?>>> getReadFormatsPreferredByExtension(String preferredExtension) {
        // the extensions of the formats are lowercase, those of files and ZIP entries not always
        String extension = preferredExtension == null ? null : preferredExtension.toLowerCase(ROOT);
        List<NavigationFormat<BaseRoute<?, ?>>> preferredFormats = new ArrayList<>();
        for(NavigationFormat<BaseRoute<?, ?>> format : getReadFormats()) {
            if(format.getExtension().equals(extension))
                preferredFormats.add(format);
        }

        List<NavigationFormat<BaseRoute<?, ?>>> result = new ArrayList<>(getReadFormats());
        result.removeAll(preferredFormats);
        result.addAll(0, preferredFormats);
        return result;
    }

    /**
     * Returns the read formats to probe for a file with the given extension. For the extensions in
     * {@link #STRICT_EXTENSIONS} (compared case-insensitively) these are only the formats of that
     * extension's group - the formats that declare the extension plus {@link #ADDED_TO_GROUP} - without
     * any fallback to the other formats. For all other extensions these are the formats of that
     * extension first, followed by all others as in {@link #getReadFormatsPreferredByExtension(String)}.
     */
    public List<NavigationFormat<BaseRoute<?, ?>>> getReadFormatsForExtension(String extension) {
        String declared = extension == null ? null : STRICT_EXTENSIONS.get(extension.toLowerCase(ROOT));
        if (declared != null) {
            List<Class<? extends NavigationFormat<?>>> added = ADDED_TO_GROUP.getOrDefault(declared, List.of());
            List<NavigationFormat<BaseRoute<?, ?>>> group = new ArrayList<>();
            List<NavigationFormat<BaseRoute<?, ?>>> addedFormats = new ArrayList<>();
            for (NavigationFormat<BaseRoute<?, ?>> format : getReadFormats()) {
                if (format.getExtension().equals(declared))
                    group.add(format);
                else if (added.contains(format.getClass()))
                    addedFormats.add(format);
            }
            group.addAll(addedFormats);
            if (!group.isEmpty())
                return group;
        }
        return getReadFormatsPreferredByExtension(extension);
    }

    /**
     * @return the extensions of every registered format, read and write, lowercase and
     * dot-prefixed - the set of extensions RouteConverter recognizes as its own.
     */
    public Set<String> getExtensions() {
        Set<String> result = new LinkedHashSet<>();
        for (NavigationFormat<BaseRoute<?, ?>> format : getFormatInstances(true, true)) {
            String extension = format.getExtension();
            if (extension != null && !extension.isEmpty())
                result.add(extension.toLowerCase(ROOT));
        }
        return Collections.unmodifiableSet(result);
    }

    public List<NavigationFormat<?>> getReadFormatsWithPreferredFormat(NavigationFormat<?> preferredFormat) {
        List<NavigationFormat<?>> formats = new ArrayList<>(getReadFormats());
        if (preferredFormat != null) {
            formats.remove(preferredFormat);
            formats.add(0, preferredFormat);
        }
        return formats;
    }
}
