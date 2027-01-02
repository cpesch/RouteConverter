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

import slash.common.type.CompactCalendar;
import slash.navigation.bcr.BcrFormat;
import slash.navigation.bcr.BcrRoute;
import slash.navigation.bcr.MTP0607Format;
import slash.navigation.bcr.MTP0809Format;
import slash.navigation.columbus.ColumbusFusionFormat;
import slash.navigation.columbus.ColumbusGpsBinaryFormat;
import slash.navigation.columbus.ColumbusGpsType1Format;
import slash.navigation.columbus.ColumbusGpsType2Format;
import slash.navigation.common.BoundingBox;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.SimpleNavigationPosition;
import slash.navigation.copilot.CoPilot10Format;
import slash.navigation.copilot.CoPilot6Format;
import slash.navigation.copilot.CoPilot7Format;
import slash.navigation.copilot.CoPilot8Format;
import slash.navigation.copilot.CoPilot9Format;
import slash.navigation.csv.*;
import slash.navigation.excel.ExcelFormat;
import slash.navigation.excel.ExcelRoute;
import slash.navigation.excel.MicrosoftExcel2008Format;
import slash.navigation.excel.MicrosoftExcel97Format;
import slash.navigation.fit.FitFormat;
import slash.navigation.fpl.GarminFlightPlanFormat;
import slash.navigation.fpl.GarminFlightPlanPosition;
import slash.navigation.fpl.GarminFlightPlanRoute;
import slash.navigation.geojson.GeoJsonFormat;
import slash.navigation.googletakeout.GoogleCommuteRoutesFormat;
import slash.navigation.googletakeout.GoogleSavedListFormat;
import slash.navigation.googletimeline.GoogleTimelineFormat;
import slash.navigation.gopal.*;
import slash.navigation.gpx.Gpx10Format;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gpx.GpxFormat;
import slash.navigation.gpx.GpxRoute;
import slash.navigation.itn.*;
import slash.navigation.klicktel.KlickTelRoute;
import slash.navigation.klicktel.KlickTelRouteFormat;
import slash.navigation.kml.*;
import slash.navigation.lmx.NokiaLandmarkExchangeFormat;
import slash.navigation.lmx.NokiaLandmarkExchangeRoute;
import slash.navigation.mm.*;
import slash.navigation.lnm.LittleNavmapFlightPlanFormat;
import slash.navigation.msfs.MSFSFlightPlanFormat;
import slash.navigation.msfs.MSFSFlightPlanRoute;
import slash.navigation.nmea.*;
import slash.navigation.nmn.*;
import slash.navigation.ovl.OvlFormat;
import slash.navigation.ovl.OvlRoute;
import slash.navigation.photo.PhotoFormat;
import slash.navigation.rtz.RtzFormat;
import slash.navigation.rtz.RtzRoute;
import slash.navigation.simple.*;
import slash.navigation.tcx.Tcx1Format;
import slash.navigation.tcx.Tcx2Format;
import slash.navigation.tcx.TcxFormat;
import slash.navigation.tcx.TcxRoute;
import slash.navigation.tour.TourFormat;
import slash.navigation.tour.TourPosition;
import slash.navigation.tour.TourRoute;
import slash.navigation.url.GeoHackUrlFormat;
import slash.navigation.url.GoogleMapsUrlFormat;
import slash.navigation.url.KurvigerUrlFormat;
import slash.navigation.url.MotoPlanerUrlFormat;
import slash.navigation.viamichelin.ViaMichelinFormat;
import slash.navigation.viamichelin.ViaMichelinRoute;
import slash.navigation.wbt.WintecWbt201Tk1Format;
import slash.navigation.wbt.WintecWbt201Tk2Format;
import slash.navigation.wbt.WintecWbt202TesFormat;
import slash.navigation.xplane.XPlaneFlightPlanFormat;

import java.util.*;
import java.util.prefs.Preferences;

import static java.lang.Double.MAX_VALUE;
import static java.lang.Math.*;
import static java.util.Arrays.asList;
import static java.util.Arrays.binarySearch;
import static slash.common.io.Transfer.*;
import static slash.common.type.CompactCalendar.*;

/**
 * The base of all routes formats.
 *
 * @author Christian Pesch
 */

public abstract class BaseRoute<P extends BaseNavigationPosition, F extends BaseNavigationFormat<?>> {
    private static final Preferences preferences = Preferences.userNodeForPackage(BaseRoute.class);
    private static final String ELEVATION_ASCEND_DESCEND_THRESHOLD_PREFERENCE = "elevationAscendDescendThreshold";
    private static final String REVERSE_ROUTE_NAME_POSTFIX = " (rev)";
    private final F format;
    private RouteCharacteristics characteristics;

    protected BaseRoute(F format, RouteCharacteristics characteristics) {
        this.format = format;
        this.characteristics = characteristics;
    }

    public F getFormat() {
        return format;
    }

    public RouteCharacteristics getCharacteristics() {
        return characteristics;
    }

    public void setCharacteristics(RouteCharacteristics characteristics) {
        this.characteristics = characteristics;
    }

    public abstract String getName();

    public abstract void setName(String name);

    public abstract List<String> getDescription();

    public abstract List<P> getPositions();

    public abstract int getPositionCount();

    public void top(int index, int topOffset) {
        List<P> positions = getPositions();
        P move = positions.get(index);
        for (int i = index; i > topOffset; i--)
            positions.set(i, positions.get(i - 1));
        positions.set(topOffset, move);
    }

    public void move(int firstIndex, int secondIndex) {
        List<P> positions = getPositions();
        P from = positions.get(firstIndex);
        P to = positions.get(secondIndex);
        positions.set(firstIndex, to);
        positions.set(secondIndex, from);
    }

    public void bottom(int index, int bottomOffset) {
        List<P> positions = getPositions();
        P move = positions.get(index);
        for (int i = index; i < getPositionCount() - 1 - bottomOffset; i++)
            positions.set(i, positions.get(i + 1));
        positions.set(getPositionCount() - 1 - bottomOffset, move);
    }

    public abstract void add(int index, P position);

    public P remove(int index) {
        List<P> positions = getPositions();
        return positions.remove(index);
    }

    // removes a contiguous [fromIndex, toIndex) range in one shift instead of
    // toIndex-fromIndex individual ArrayList#remove(int) shifts; callers deleting
    // large scattered selections must group indices into contiguous ranges first
    // (see PositionsModelImpl#remove, UndoPositionsModel#remove) or this degrades
    // back to one-by-one removal. Returns the removed positions, still in their
    // original order, for callers that need them (e.g. undo/redo)
    public List<P> remove(int fromIndex, int toIndex) {
        List<P> positions = getPositions();
        List<P> removed = new ArrayList<>(positions.subList(fromIndex, toIndex));
        positions.subList(fromIndex, toIndex).clear();
        return removed;
    }

    /**
     * Removes duplicate adjacent {@link #getPositions() positions} from this route, leaving
     * only distinct neighbours
     */
    public void removeDuplicates() {
        List<P> positions = getPositions();
        P previous = null;
        int index = 0;
        while (index < positions.size()) {
            P next = positions.get(index);
            if (previous != null && (!next.hasCoordinates() || toDouble(next.calculateDistance(previous)) <= 0.0)) {
                positions.remove(index);
            } else
                index++;
            previous = next;
        }
    }

    public void ensureIncreasingTime() {
        if (getPositionCount() < 2)
            return;

        long completeTime = getTime(); // ms
        double completeDistance = getDistance(); // m
        double averageSpeed = completeTime > 0 ? completeDistance / completeTime * 1000 : 1.0; // m/s

        List<P> positions = getPositions();
        P first = positions.get(0);
        if (!first.hasTime())
            first.setTime(fromCalendar(Calendar.getInstance(UTC)));

        P previous = first;
        for (int i = 1; i < positions.size(); i++) {
            P next = positions.get(i);
            CompactCalendar time = next.getTime();
            if (time == null || time.equals(previous.getTime())) {
                Double distance = next.calculateDistance(previous);
                Long millis = !isEmpty(distance) ? (long) (distance / averageSpeed * 1000) : null;
                if (millis == null || millis < 1000)
                    millis = 1000L;
                next.setTime(fromMillisAndTimeZone(previous.getTime().getTimeInMillis() + millis, previous.getTime().getTimeZoneId()));
            }
            previous = next;
        }
    }

    public int[] getContainedPositions(BoundingBox boundingBox) {
        List<Integer> result = new ArrayList<>();
        List<P> positions = getPositions();
        for (int i = 0; i < positions.size(); i++) {
            P position = positions.get(i);
            if (position.hasCoordinates() && boundingBox.contains(position))
                result.add(i);
        }
        return toArray(result);
    }

    public int[] getPositionsWithinDistanceToPredecessor(double distance) {
        List<P> positions = getPositions();
        if (positions.size() <= 2)
            return new int[0];
        P previous = positions.get(0);
        List<Integer> result = new ArrayList<>();
        for (int i = 1; i < positions.size() - 1; i++) {
            P next = positions.get(i);
            if(!previous.hasCoordinates()) {
                previous = next;
            } else {
                if (next.hasCoordinates()) {
                    if (toDouble(next.calculateDistance(previous)) <= distance)
                        result.add(i);
                    else
                        previous = next;
                }
            }
        }
        return toArray(result);
    }

    public int[] getPositionsWithSpeedBelowOrEqualTo(double kmh) {
        List<P> positions = getPositions();
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < positions.size(); i++) {
            P next = positions.get(i);
            Double speed = next.getSpeed();
            if (speed != null && speed <= kmh)
                result.add(i);
        }
        return toArray(result);
    }

    public void shiftTimesAfterPauses(int[] pauseIndicesSortedAscending) {
        if (pauseIndicesSortedAscending.length == 0)
            return;

        List<P> positions = getPositions();
        if (positions.isEmpty())
            return;

        int[] sorted = pauseIndicesSortedAscending.clone();
        java.util.Arrays.sort(sorted);

        // group into contiguous blocks, each as {from, to}
        java.util.List<int[]> blocks = new java.util.ArrayList<>();
        int i = 0;
        while (i < sorted.length) {
            int from = sorted[i];
            int to = from;
            while (i + 1 < sorted.length && sorted[i + 1] == to + 1) {
                to = sorted[++i];
            }
            blocks.add(new int[]{from, to});
            i++;
        }

        // Each position is shifted exactly once, by the cumulative duration of every
        // pause block that lies fully before it — so a position between block 1 and
        // block 2 is shifted by block 1's duration only, positions after block 2 by
        // both. Shifting only up to the NEXT block's start (not to the end of the
        // route) on every iteration is what keeps a later block from re-shifting
        // positions an earlier iteration already moved.
        long cumulativeShift = 0;
        for (int b = 0; b < blocks.size(); b++) {
            int[] block = blocks.get(b);
            int from = block[0];
            int to = block[1];
            if (from < 0 || to >= positions.size())
                continue;

            P first = positions.get(from);
            P last = positions.get(to);
            if (first.hasTime() && last.hasTime())
                cumulativeShift += last.getTime().getTimeInMillis() - first.getTime().getTimeInMillis();

            int shiftUntil = (b + 1 < blocks.size()) ? blocks.get(b + 1)[0] : positions.size();
            for (int idx = to + 1; idx < shiftUntil; idx++) {
                P position = positions.get(idx);
                if (position.hasTime()) {
                    CompactCalendar existingTime = position.getTime();
                    long newMillis = existingTime.getTimeInMillis() - cumulativeShift;
                    position.setTime(fromMillisAndTimeZone(newMillis, existingTime.getTimeZoneId()));
                }
            }
        }
    }

    public int[] getInsignificantPositions(double threshold) throws InterruptedException {
        // snapshot: this may run on a worker thread (see DeletePositionsDialog) while the
        // EDT keeps the live position list mutable, so a stable copy avoids computing
        // against a list whose size changes mid-flight. Callers that already took their own
        // snapshot on the EDT (e.g. DeletePositionsDialog, via ConvertPanel's overload) call
        // RouteCalculations.getInsignificantPositions directly and never reach this copy.
        return RouteCalculations.getInsignificantPositions(new ArrayList<>(getPositions()), threshold);
    }

    public int getClosestPosition(double longitude, double latitude, double threshold) {
        SimpleNavigationPosition reference = new SimpleNavigationPosition(longitude, latitude);
        int closestIndex = -1;
        double closestDistance = MAX_VALUE;

        List<P> positions = getPositions();
        for (int i = 0; i < positions.size(); ++i) {
            P position = positions.get(i);
            Double distance = position.calculateDistance(reference);
            if (distance != null && distance < closestDistance && distance <= threshold) {
                closestDistance = distance;
                closestIndex = i;
            }
        }
        return closestIndex;
    }

    public int getClosestPosition(CompactCalendar time, long threshold) {
        int closestIndex = -1;
        long closestDistance = Long.MAX_VALUE;

        List<P> positions = getPositions();
        for (int i = 0; i < positions.size(); ++i) {
            P position = positions.get(i);
            if (!position.hasTime())
                continue;

            long distance = abs(position.getTime().getTimeInMillis() - time.getTimeInMillis());
            if (distance < closestDistance && distance <= threshold) {
                closestDistance = distance;
                closestIndex = i;
            }
        }
        return closestIndex;
    }

    public P getPosition(int index) {
        return getPositions().get(index);
    }

    public int getIndex(P position) {
        return getPositions().indexOf(position);
    }

    public P getSuccessor(P position) {
        List<P> positions = getPositions();
        int index = positions.indexOf(position);
        return index != -1 && index < positions.size() - 1 ? positions.get(index + 1) : null;
    }

    public long getTime() {
        CompactCalendar minimum = null, maximum = null;
        long totalTimeMilliSeconds = 0;
        List<P> positions = getPositions();
        P previous = null;
        for (P next : positions) {
            if (previous != null) {
                Long time = previous.calculateTime(next);
                if (time != null && time > 0)
                    totalTimeMilliSeconds += time;
            }

            CompactCalendar calendar = next.getTime();
            if (calendar == null)
                continue;
            if (minimum == null || calendar.before(minimum))
                minimum = calendar;
            if (maximum == null || calendar.after(maximum))
                maximum = calendar;

            previous = next;
        }

        long maxMinusMin = minimum != null ? maximum.getTimeInMillis() - minimum.getTimeInMillis() : 0;
        return max(maxMinusMin, totalTimeMilliSeconds);
    }

    public double getDistance() {
        return getDistance(0, getPositionCount() - 1);
    }

    public double getDistance(int startIndex, int endIndex) {
        double result = 0;
        List<P> positions = getPositions();
        NavigationPosition previous = null;
        for (int i = startIndex; i <= endIndex; i++) {
            NavigationPosition next = positions.get(i);
            if (previous != null) {
                Double distance = previous.calculateDistance(next);
                if (!isEmpty(distance))
                    result += distance;
            }
            previous = next;
        }
        return result;
    }

    public double[] getDistancesFromStart(int startIndex, int endIndex) {
        double[] result = new double[endIndex - startIndex + 1];
        List<P> positions = getPositions();
        int index = 0;
        double distance = 0.0;
        NavigationPosition previous = !positions.isEmpty() ? positions.get(0) : null;
        while (index <= endIndex) {
            NavigationPosition next = positions.get(index);
            if (previous != null) {
                Double delta = previous.calculateDistance(next);
                if (!isEmpty(delta))
                    distance += delta;
                if (index >= startIndex)
                    result[index - startIndex] = distance;
            }
            index++;
            previous = next;
        }
        return result;
    }

    public double[] getDistancesFromStart(int[] indices) {
        double[] result = new double[indices.length];
        if (indices.length > 0 && getPositionCount() > 0) {
            Arrays.sort(indices);
            int endIndex = min(indices[indices.length - 1], getPositionCount() - 1);

            int index = 0;
            double distance = 0.0;
            List<P> positions = getPositions();
            NavigationPosition previous = positions.get(0);
            while (index <= endIndex) {
                NavigationPosition next = positions.get(index);
                if (previous != null) {
                    Double delta = previous.calculateDistance(next);
                    if (!isEmpty(delta))
                        distance += delta;
                    int indexInIndices = binarySearch(indices, index);
                    if (indexInIndices >= 0)
                        result[indexInIndices] = distance;
                }
                index++;
                previous = next;
            }
        }
        return result;
    }

    public double getDistanceDifference(int index) {
        List<P> positions = getPositions();
        NavigationPosition previous = index > 0 ? positions.get(index - 1) : null;
        NavigationPosition current = index < positions.size() ? positions.get(index) : null;
        if (previous != null && current != null) {
            Double distance = previous.calculateDistance(current);
            if (distance != null)
                return distance;
        }
        return 0;
    }

    public long[] getTimesFromStart(int startIndex, int endIndex) {
        long[] result = new long[endIndex - startIndex + 1];
        List<P> positions = getPositions();
        int index = 0;
        long time = 0L;
        NavigationPosition previous = !positions.isEmpty() ? positions.get(0) : null;
        while (index <= endIndex) {
            NavigationPosition next = positions.get(index);
            if (previous != null) {
                Long delta = previous.calculateTime(next);
                if (delta != null)
                    time += delta;
                if (index >= startIndex)
                    result[index - startIndex] = time;
            }
            index++;
            previous = next;
        }
        return result;
    }

    public long[] getTimesFromStart(int[] indices) {
        long[] result = new long[indices.length];
        if (indices.length > 0 && getPositionCount() > 0) {
            Arrays.sort(indices);
            int endIndex = min(indices[indices.length - 1], getPositionCount() - 1);

            int index = 0;
            long time = 0L;
            List<P> positions = getPositions();
            NavigationPosition previous = positions.get(0);
            while (index <= endIndex) {
                NavigationPosition next = positions.get(index);
                if (previous != null) {
                    Long delta = previous.calculateTime(next);
                    if (delta != null)
                        time += delta;
                    int indexInIndices = binarySearch(indices, index);
                    if (indexInIndices >= 0)
                        result[indexInIndices] = time;
                }
                index++;
                previous = next;
            }
        }
        return result;
    }

    public double getElevationAscend(int startIndex, int endIndex) {
        return getElevationAscend(startIndex, endIndex, getElevationAscendDescendThreshold());
    }

    public double getElevationAscend(int startIndex, int endIndex, double threshold) {
        return ElevationSums.ascend(getElevations(startIndex, endIndex), threshold);
    }

    public double getElevationDescend(int startIndex, int endIndex) {
        return getElevationDescend(startIndex, endIndex, getElevationAscendDescendThreshold());
    }

    public double getElevationDescend(int startIndex, int endIndex, double threshold) {
        return ElevationSums.descend(getElevations(startIndex, endIndex), threshold);
    }

    private static double getElevationAscendDescendThreshold() {
        return preferences.getDouble(ELEVATION_ASCEND_DESCEND_THRESHOLD_PREFERENCE, 5.0);
    }

    private List<Double> getElevations(int startIndex, int endIndex) {
        List<P> positions = getPositions();
        List<Double> elevations = new ArrayList<>();
        for (int i = startIndex; i <= endIndex; i++)
            elevations.add(positions.get(i).getElevation());
        return elevations;
    }

    public double getElevationDifference(int index) {
        List<P> positions = getPositions();
        NavigationPosition previous = index > 0 ? positions.get(index - 1) : null;
        NavigationPosition current = index < positions.size() ? positions.get(index) : null;
        if (previous != null && current != null) {
            Double elevation = previous.calculateElevation(current);
            if (elevation != null)
                return elevation;
        }
        return 0;
    }

    @SuppressWarnings("unchecked") // P[] cast from toArray is safe: positions are all of type P
    public void sort(Comparator<P> comparator) {
        List<P> positions = getPositions();
        P[] sorted = (P[]) positions.toArray(new BaseNavigationPosition[0]);
        Arrays.sort(sorted, comparator);
        order(asList(sorted));
    }

    public void order(List<P> positions) {
        List<P> existing = getPositions();
        for (int i = 0; i < positions.size(); i++) {
            existing.set(i, positions.get(i));
        }
    }

    public void revert() {
        List<P> positions = getPositions();
        List<P> reverted = new ArrayList<>();
        for (P position : positions) {
            reverted.add(0, position);
        }
        order(reverted);

        String routeName = getName();
        if (!routeName.endsWith(REVERSE_ROUTE_NAME_POSTFIX))
            routeName = routeName + REVERSE_ROUTE_NAME_POSTFIX;
        else
            routeName = routeName.substring(0, routeName.length() - REVERSE_ROUTE_NAME_POSTFIX.length());
        setName(routeName);
    }

    public void revert(int[] indices) {
        Arrays.sort(indices);
        List<P> existing = getPositions();
        List<P> positions = new ArrayList<>();
        for (int row : indices) {
            positions.add(0, existing.get(row));
        }
        int index = 0;
        for (int row : indices) {
            existing.set(row, positions.get(index++));
        }
    }

    public abstract P createPosition(Double longitude, Double latitude, Double elevation, Double speed, CompactCalendar time, String description);

    protected abstract BcrRoute asBcrFormat(BcrFormat format);

    protected abstract CsvRoute asCsvFormat(CsvFormat format);

    protected abstract ExcelRoute asExcelFormat(ExcelFormat format);

    protected abstract GoPalRoute asGoPalRouteFormat(GoPalRouteFormat<GoPalRoute> format);

    protected abstract GpxRoute asGpxFormat(GpxFormat format);

    protected abstract SimpleRoute<?, ?> asPhotoFormat(PhotoFormat format);

    protected abstract KmlRoute asKmlFormat(BaseKmlFormat format);

    protected abstract NmeaRoute asNmeaFormat(BaseNmeaFormat format);

    protected abstract NmnRoute asNmnFormat(NmnFormat format);

    protected abstract SimpleRoute<?, ?> asSimpleFormat(SimpleFormat<?> format);

    protected abstract TcxRoute asTcxFormat(TcxFormat format);

    protected abstract TomTomRoute asTomTomRouteFormat(TomTomRouteFormat format);

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asApeMapFormat() {
        if (getFormat() instanceof ApeMapFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new ApeMapFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asColumbusGpsBinaryFormat() {
        if (getFormat() instanceof ColumbusGpsBinaryFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new ColumbusGpsBinaryFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asColumbusGpsType1Format() {
        if (getFormat() instanceof ColumbusGpsType1Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new ColumbusGpsType1Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asColumbusGpsType2Format() {
        if (getFormat() instanceof ColumbusGpsType2Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new ColumbusGpsType2Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asColumbusFusionFormat() {
        if (getFormat() instanceof ColumbusFusionFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new ColumbusFusionFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asCoPilot10Format() {
        if (getFormat() instanceof CoPilot10Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new CoPilot10Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asCoPilot6Format() {
        if (getFormat() instanceof CoPilot6Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new CoPilot6Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asCoPilot7Format() {
        if (getFormat() instanceof CoPilot7Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new CoPilot7Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asCoPilot8Format() {
        if (getFormat() instanceof CoPilot8Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new CoPilot8Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asCoPilot9Format() {
        if (getFormat() instanceof CoPilot9Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new CoPilot9Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public CsvRoute asCsvCommaFormat() {
        if (getFormat() instanceof CsvCommaFormat)
            return (CsvRoute) this;
        return asCsvFormat(new CsvCommaFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public CsvRoute asCsvSemicolonFormat() {
        if (getFormat() instanceof CsvSemicolonFormat)
            return (CsvRoute) this;
        return asCsvFormat(new CsvSemicolonFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public CsvRoute asFlightradar24Format() {
        if (getFormat() instanceof Flightradar24Format)
            return (CsvRoute) this;
        return asCsvFormat(new Flightradar24Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asFitFormat() {
        if (getFormat() instanceof FitFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new FitFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGeoJsonFormat() {
        if (getFormat() instanceof GeoJsonFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GeoJsonFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGoogleTimelineFormat() {
        if (getFormat() instanceof GoogleTimelineFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GoogleTimelineFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGoogleCommuteRoutesFormat() {
        if (getFormat() instanceof GoogleCommuteRoutesFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GoogleCommuteRoutesFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGoogleSavedListFormat() {
        if (getFormat() instanceof GoogleSavedListFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GoogleSavedListFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public ExcelRoute asMicrosoftExcel97Format() {
        if (getFormat() instanceof MicrosoftExcel97Format)
            return (ExcelRoute) this;
        return asExcelFormat(new MicrosoftExcel97Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public ExcelRoute asMicrosoftExcel2008Format() {
        if (getFormat() instanceof MicrosoftExcel2008Format)
            return (ExcelRoute) this;
        return asExcelFormat(new MicrosoftExcel2008Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public GarminFlightPlanRoute asGarminFlightPlanFormat() {
        if (getFormat() instanceof GarminFlightPlanFormat)
            return (GarminFlightPlanRoute) this;

        List<GarminFlightPlanPosition> flightPlanPositions = new ArrayList<>();
        for (P position : getPositions()) {
            flightPlanPositions.add(position.asGarminFlightPlanPosition());
        }
        return new GarminFlightPlanRoute(getName(), getDescription(), flightPlanPositions);
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGlopusFormat() {
        if (getFormat() instanceof GlopusFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GlopusFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGoogleMapsUrlFormat() {
        if (getFormat() instanceof GoogleMapsUrlFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GoogleMapsUrlFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public GoPalRoute asGoPal3RouteFormat() {
        if (getFormat() instanceof GoPal3RouteFormat)
            return (GoPalRoute) this;
        return asGoPalRouteFormat(new GoPal3RouteFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public GoPalRoute asGoPal5RouteFormat() {
        if (getFormat() instanceof GoPal5RouteFormat)
            return (GoPalRoute) this;
        return asGoPalRouteFormat(new GoPal5RouteFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public GoPalRoute asGoPal7RouteFormat() {
        if (getFormat() instanceof GoPal5RouteFormat)
            return (GoPalRoute) this;
        return asGoPalRouteFormat(new GoPal7RouteFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGoPalTrackFormat() {
        if (getFormat() instanceof GoPalTrackFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GoPalTrackFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGoRiderGpsFormat() {
        if (getFormat() instanceof GoRiderGpsFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GoRiderGpsFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGpsTunerFormat() {
        if (getFormat() instanceof GpsTunerFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GpsTunerFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public GpxRoute asGpx10Format() {
        if (getFormat() instanceof Gpx10Format)
            return (GpxRoute) this;
        return asGpxFormat(new Gpx10Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public GpxRoute asGpx11Format() {
        if (getFormat() instanceof Gpx11Format)
            return (GpxRoute) this;
        return asGpxFormat(new Gpx11Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGroundTrackFormat() {
        if (getFormat() instanceof GroundTrackFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GroundTrackFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asHaicomLoggerFormat() {
        if (getFormat() instanceof HaicomLoggerFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new HaicomLoggerFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asGeoHackUrlFormat() {
        if (getFormat() instanceof GeoHackUrlFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new GeoHackUrlFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asIblue747Format() {
        if (getFormat() instanceof Iblue747Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new Iblue747Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KmlRoute asIgo8RouteFormat() {
        if (getFormat() instanceof Igo8RouteFormat)
            return (KmlRoute) this;
        return asKmlFormat(new Igo8RouteFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asPhotoFormat() {
        if (getFormat() instanceof PhotoFormat)
            return (SimpleRoute) this;
        return asPhotoFormat(new PhotoFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asKienzleGpsFormat() {
        if (getFormat() instanceof KienzleGpsFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new KienzleGpsFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KlickTelRoute asKlickTelRouteFormat() {
        if (getFormat() instanceof KlickTelRouteFormat)
            return (KlickTelRoute) this;

        List<Wgs84Position> wgs84Positions = new ArrayList<>();
        for (P position : getPositions()) {
            wgs84Positions.add(position.asWgs84Position());
        }
        return new KlickTelRoute(getName(), wgs84Positions);
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KmlRoute asKml20Format() {
        if (getFormat() instanceof Kml20Format)
            return (KmlRoute) this;
        return asKmlFormat(new Kml20Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KmlRoute asKml21Format() {
        if (getFormat() instanceof Kml21Format)
            return (KmlRoute) this;
        return asKmlFormat(new Kml21Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KmlRoute asKml22BetaFormat() {
        if (getFormat() instanceof Kml22BetaFormat)
            return (KmlRoute) this;
        return asKmlFormat(new Kml22BetaFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KmlRoute asKml22Format() {
        if (getFormat() instanceof Kml22Format)
            return (KmlRoute) this;
        return asKmlFormat(new Kml22Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KmlRoute asKmz20Format() {
        if (getFormat() instanceof Kmz20Format)
            return (KmlRoute) this;
        return asKmlFormat(new Kmz20Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KmlRoute asKmz21Format() {
        if (getFormat() instanceof Kmz21Format)
            return (KmlRoute) this;
        return asKmlFormat(new Kmz21Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KmlRoute asKmz22BetaFormat() {
        if (getFormat() instanceof Kmz22BetaFormat)
            return (KmlRoute) this;
        return asKmlFormat(new Kmz22BetaFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public KmlRoute asKmz22Format() {
        if (getFormat() instanceof Kmz22Format)
            return (KmlRoute) this;
        return asKmlFormat(new Kmz22Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asLittleNavmapFlightPlanFormat() {
        if (getFormat() instanceof LittleNavmapFlightPlanFormat)
            return (SimpleRoute) this;

        // not asSimpleFormat(), which ignores how a position converts to this format
        List<Wgs84Position> wgs84Positions = new ArrayList<>();
        for (P position : getPositions()) {
            wgs84Positions.add(position.asLittleNavmapFlightPlanPosition());
        }
        return new Wgs84Route(new LittleNavmapFlightPlanFormat(), getCharacteristics(), getName(), wgs84Positions);
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asKompassFormat() {
        if (getFormat() instanceof KompassFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new KompassFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asKurvigerUrlFormat() {
        if (getFormat() instanceof KurvigerUrlFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new KurvigerUrlFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NmeaRoute asMagellanExploristFormat() {
        if (getFormat() instanceof MagellanExploristFormat)
            return (NmeaRoute) this;
        return asNmeaFormat(new MagellanExploristFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NmeaRoute asMagellanRouteFormat() {
        if (getFormat() instanceof MagellanRouteFormat)
            return (NmeaRoute) this;
        return asNmeaFormat(new MagellanRouteFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asMagicMaps2GoFormat() {
        if (getFormat() instanceof MagicMaps2GoFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new MagicMaps2GoFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public MagicMapsIktRoute asMagicMapsIktFormat() {
        if (getFormat() instanceof MagicMapsIktFormat)
            return (MagicMapsIktRoute) this;

        List<Wgs84Position> wgs84Positions = new ArrayList<>();
        for (P position : getPositions()) {
            wgs84Positions.add(position.asWgs84Position());
        }
        return new MagicMapsIktRoute(getName(), getDescription(), wgs84Positions);
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public MagicMapsPthRoute asMagicMapsPthFormat() {
        if (getFormat() instanceof MagicMapsPthFormat)
            return (MagicMapsPthRoute) this;

        List<GkPosition> gkPositions = new ArrayList<>();
        for (P position : getPositions()) {
            gkPositions.add(position.asGkPosition());
        }
        return new MagicMapsPthRoute(getCharacteristics(), gkPositions);
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asMotoPlanerUrlFormat() {
        if (getFormat() instanceof MotoPlanerUrlFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new MotoPlanerUrlFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public MSFSFlightPlanRoute asMSFSFlightPlanFormat() {
        if (getFormat() instanceof MSFSFlightPlanFormat)
            return (MSFSFlightPlanRoute) this;

        List<Wgs84Position> wgs84Positions = new ArrayList<>();
        for (P position : getPositions()) {
            wgs84Positions.add(position.asWgs84Position());
        }
        return new MSFSFlightPlanRoute(getName(), getDescription(), wgs84Positions);
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public BcrRoute asMTP0607Format() {
        if (getFormat() instanceof MTP0607Format)
            return (BcrRoute) this;
        return asBcrFormat(new MTP0607Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public BcrRoute asMTP0809Format() {
        if (getFormat() instanceof MTP0809Format)
            return (BcrRoute) this;
        return asBcrFormat(new MTP0809Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NavigonCruiserRoute asNavigonCruiserFormat() {
        if (getFormat() instanceof NavigonCruiserFormat)
            return (NavigonCruiserRoute) this;

        List<Wgs84Position> wgs84Positions = new ArrayList<>();
        for (P position : getPositions()) {
            wgs84Positions.add(position.asWgs84Position());
        }
        return new NavigonCruiserRoute(getName(), wgs84Positions);
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asNavigatingPoiWarnerFormat() {
        if (getFormat() instanceof NavigatingPoiWarnerFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new NavigatingPoiWarnerFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asNavilinkFormat() {
        if (getFormat() instanceof NavilinkFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new NavilinkFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NmeaRoute asNmeaFormat() {
        if (getFormat() instanceof NmeaFormat)
            return (NmeaRoute) this;
        return asNmeaFormat(new NmeaFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NmnRoute asNmn4Format() {
        return asNmnFormat(new Nmn4Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NmnRoute asNmn5Format() {
        return asNmnFormat(new Nmn5Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NmnRoute asNmn6Format() {
        return asNmnFormat(new Nmn6Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NmnRoute asNmn6FavoritesFormat() {
        return asNmnFormat(new Nmn6FavoritesFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NmnRoute asNmn7Format() {
        return asNmnFormat(new Nmn7Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asNmnRouteFormat() {
        if (getFormat() instanceof NmnRouteFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new NmnRouteFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asNmnUrlFormat() {
        if (getFormat() instanceof NmnUrlFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new NmnUrlFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public NokiaLandmarkExchangeRoute asNokiaLandmarkExchangeFormat() {
        if (getFormat() instanceof NokiaLandmarkExchangeFormat)
            return (NokiaLandmarkExchangeRoute) this;

        List<Wgs84Position> wgs84Positions = new ArrayList<>();
        for (P position : getPositions()) {
            wgs84Positions.add(position.asWgs84Position());
        }
        return new NokiaLandmarkExchangeRoute(getName(), getDescription(), wgs84Positions);
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asOpelNaviFormat() {
        if (getFormat() instanceof OpelNaviFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new OpelNaviFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public OvlRoute asOvlFormat() {
        if (getFormat() instanceof OvlFormat)
            return (OvlRoute) this;

        List<Wgs84Position> ovlPositions = new ArrayList<>();
        for (P position : getPositions()) {
            ovlPositions.add(position.asOvlPosition());
        }
        return new OvlRoute(getCharacteristics(), getName(), ovlPositions);
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asQstarzQ1000Format() {
        if (getFormat() instanceof QstarzQ1000Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new QstarzQ1000Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asRoute66Format() {
        if (getFormat() instanceof Route66Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new Route66Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public RtzRoute asRtzFormat() {
        if (getFormat() instanceof RtzFormat)
            return (RtzRoute) this;

        List<Wgs84Position> wgs84Positions = new ArrayList<>();
        for (P position : getPositions()) {
            wgs84Positions.add(position.asWgs84Position());
        }
        return new RtzRoute(getName(), wgs84Positions);
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asSygicAsciiFormat() {
        if (getFormat() instanceof SygicAsciiFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new SygicAsciiFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asSygicUnicodeFormat() {
        if (getFormat() instanceof SygicUnicodeFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new SygicUnicodeFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public TcxRoute asTcx1Format() {
        if (getFormat() instanceof Tcx1Format)
            return (TcxRoute) this;
        return asTcxFormat(new Tcx1Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public TcxRoute asTcx2Format() {
        if (getFormat() instanceof Tcx2Format)
            return (TcxRoute) this;
        return asTcxFormat(new Tcx2Format());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public TomTomRoute asTomTom5RouteFormat() {
        if (getFormat() instanceof TomTom5RouteFormat)
            return (TomTomRoute) this;
        return asTomTomRouteFormat(new TomTom5RouteFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public TomTomRoute asTomTom8RouteFormat() {
        if (getFormat() instanceof TomTom8RouteFormat)
            return (TomTomRoute) this;
        return asTomTomRouteFormat(new TomTom8RouteFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public TomTomRoute asTomTom95RouteFormat() {
        if (getFormat() instanceof TomTom95RouteFormat)
            return (TomTomRoute) this;
        return asTomTomRouteFormat(new TomTom95RouteFormat());
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public TourRoute asTourFormat() {
        if (getFormat() instanceof TourFormat)
            return (TourRoute) this;

        List<TourPosition> tourPositions = new ArrayList<>();
        for (P position : getPositions()) {
            tourPositions.add(position.asTourPosition());
        }
        return new TourRoute(getName(), tourPositions);
    }

    @SuppressWarnings({"UnusedDeclaration"})
    public ViaMichelinRoute asViaMichelinFormat() {
        if (getFormat() instanceof ViaMichelinFormat)
            return (ViaMichelinRoute) this;

        List<Wgs84Position> wgs84Positions = new ArrayList<>();
        for (P position : getPositions()) {
            wgs84Positions.add(position.asWgs84Position());
        }
        return new ViaMichelinRoute(getName(), wgs84Positions);
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asWebPageFormat() {
        if (getFormat() instanceof WebPageFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new WebPageFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asWintecWbt201Tk1Format() {
        if (getFormat() instanceof WintecWbt201Tk1Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new WintecWbt201Tk1Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asWintecWbt201Tk2Format() {
        if (getFormat() instanceof WintecWbt201Tk2Format)
            return (SimpleRoute) this;
        return asSimpleFormat(new WintecWbt201Tk2Format());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asWintecWbt202TesFormat() {
        if (getFormat() instanceof WintecWbt202TesFormat)
            return (SimpleRoute) this;
        return asSimpleFormat(new WintecWbt202TesFormat());
    }

    @SuppressWarnings({"UnusedDeclaration", "rawtypes"})
    public SimpleRoute asXPlaneFlightPlanFormat() {
        if (getFormat() instanceof XPlaneFlightPlanFormat)
            return (SimpleRoute) this;

        // not asSimpleFormat(), which ignores how a position converts to this format
        List<Wgs84Position> wgs84Positions = new ArrayList<>();
        for (P position : getPositions()) {
            wgs84Positions.add(position.asXPlaneFlightPlanPosition());
        }
        return new Wgs84Route(new XPlaneFlightPlanFormat(), getCharacteristics(), getName(), wgs84Positions);
    }

    public String toString() {
        return super.toString() + "[name=" + getName() + ", positionCount=" + getPositionCount() + "]";
    }
}
