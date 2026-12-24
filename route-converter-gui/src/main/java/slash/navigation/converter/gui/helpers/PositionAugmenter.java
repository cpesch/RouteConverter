/*
    This file is part of BaseRouteConverter.

    BaseRouteConverter is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    BaseRouteConverter is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with BaseRouteConverter; if not, write to the Free Software
    Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA  02110-1301  USA

    Copyright (C) 2007 Christian Pesch. All Rights Reserved.
*/
package slash.navigation.converter.gui.helpers;

import slash.common.type.CompactCalendar;
import slash.navigation.base.Wgs84Position;
import slash.navigation.common.ArrivalTimeCalculator;
import slash.navigation.common.LongitudeAndLatitude;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.NumberPattern;
import slash.navigation.common.NumberingStrategy;
import slash.navigation.converter.gui.BaseRouteConverter;
import slash.navigation.converter.gui.models.PositionColumnValues;
import slash.navigation.converter.gui.models.PositionsModel;
import slash.navigation.geocoding.GeocodingService;
import slash.navigation.gui.Application;
import slash.navigation.gui.events.ContinousRange;
import slash.navigation.gui.events.RangeOperation;
import slash.navigation.gui.notifications.NotificationManager;
import slash.navigation.url.GoogleMapsPlace;

import javax.naming.ServiceUnavailableException;
import javax.swing.*;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.logging.Logger;

import static java.lang.Math.*;
import static java.lang.String.format;
import static java.lang.String.join;
import static java.util.Arrays.asList;
import static java.util.Arrays.stream;
import static javax.swing.JOptionPane.YES_NO_OPTION;
import static javax.swing.JOptionPane.YES_OPTION;
import static slash.navigation.gui.helpers.WindowHelper.showConfirm;
import static slash.navigation.gui.helpers.WindowHelper.showError;
import static javax.swing.SwingUtilities.invokeLater;
import static javax.swing.event.TableModelEvent.ALL_COLUMNS;
import static slash.common.helpers.ExceptionHelper.*;
import static slash.common.helpers.ThreadHelper.createSingleThreadExecutor;
import static slash.common.io.Transfer.trim;
import static slash.common.io.Transfer.widthInDigits;
import static slash.common.type.CompactCalendar.fromMillis;
import static slash.navigation.base.BaseNavigationFormat.asName;
import static slash.navigation.base.RouteComments.formatNumberedPosition;
import static slash.navigation.base.RouteComments.getNumberedPosition;
import static slash.navigation.common.NumberingStrategy.Absolute_Position_Within_Position_List;
import static slash.navigation.converter.gui.helpers.PositionHelper.formatElevation;
import static slash.navigation.converter.gui.helpers.PositionHelper.formatSpeed;
import static slash.navigation.converter.gui.models.PositionColumns.*;
import static slash.navigation.gui.helpers.JTableHelper.scrollToPosition;

/**
 * Helps to augment a positions with coordinates, elevation, position number for its description,
 * postal address, populated place and speed information.
 *
 * @author Christian Pesch
 */

public class PositionAugmenter {
    private static final Logger log = Logger.getLogger(PositionAugmenter.class.getName());

    private static final int MAXIMUM_UNCONFIRMED_REQUESTS = 100;

    private final JFrame frame;
    private final JTable positionsView;
    private final PositionsModel positionsModel;

    private final ExecutorService executor = createSingleThreadExecutor("AugmentPositions");
    private final ElevationServiceFacade elevationServiceFacade;
    private final GeocodingServiceFacade geocodingServiceFacade;
    private static final Object notificationMutex = new Object();
    private boolean running = true;

    public PositionAugmenter(JTable positionsView, PositionsModel positionsModel, JFrame frame,
                             ElevationServiceFacade elevationServiceFacade,
                             GeocodingServiceFacade geocodingServiceFacade) {
        this.positionsView = positionsView;
        this.positionsModel = positionsModel;
        this.frame = frame;
        this.elevationServiceFacade = elevationServiceFacade;
        this.geocodingServiceFacade = geocodingServiceFacade;
    }

    public void interrupt() {
        synchronized (notificationMutex) {
            this.running = false;
        }
    }

    public void dispose() {
        interrupt();
        executor.shutdownNow();
    }

    interface OverwritePredicate {
        boolean shouldOverwrite(NavigationPosition position);
    }

    private static final OverwritePredicate TAUTOLOGY_PREDICATE = new OverwritePredicate() {
        public boolean shouldOverwrite(NavigationPosition position) {
            return true;
        }
    };

    private static final OverwritePredicate COORDINATE_PREDICATE = new OverwritePredicate() {
        public boolean shouldOverwrite(NavigationPosition position) {
            return position.hasCoordinates();
        }
    };

    static final OverwritePredicate NO_COORDINATE_PREDICATE = new OverwritePredicate() {
        public boolean shouldOverwrite(NavigationPosition position) {
            return !position.hasCoordinates();
        }
    };

    private interface Operation {
        String getName();
        int getColumnIndex();
        void performOnStart();
        boolean run(int index, NavigationPosition position) throws Exception;
        String getMessagePrefix();

        // number of positions this operation could not complete although it was asked to, e.g.
        // because no elevation service had data for a position; 0 means nothing was skipped
        default int getSkippedCount() {
            return 0;
        }

        // human-readable names/indices of the skipped positions, logged for diagnosis; may be null
        default String getSkippedDetails() {
            return null;
        }
    }

    // shared by Operations that report positions they could not complete, e.g. because
    // no elevation service had data for a position; avoids duplicating the tracking list
    // and the getSkippedCount()/getSkippedDetails() implementations in every such Operation
    private static class SkipTracker {
        private final List<String> skippedPositions = new ArrayList<>();

        void add(String description) {
            skippedPositions.add(description);
        }

        int getCount() {
            return skippedPositions.size();
        }

        String getDetails() {
            return join(", ", skippedPositions);
        }
    }

    private NotificationManager getNotificationManager() {
        return Application.getInstance().getContext().getNotificationManager();
    }

    private static class CancelAction extends AbstractAction {
        private boolean canceled;

        public boolean isCanceled() {
            return canceled;
        }

        public void actionPerformed(ActionEvent e) {
            this.canceled = true;
        }
    }

    private void executeOperation(final JTable positionsTable,
                                  final PositionsModel positionsModel,
                                  final int[] rows,
                                  final boolean slowOperation,
                                  final OverwritePredicate predicate,
                                  final Operation operation) {
        synchronized (notificationMutex) {
            this.running = true;
        }

        final CancelAction cancelAction = new CancelAction();
        executor.execute(new Runnable() {
            public void run() {
                final int[] count = new int[1];
                count[0] = 0;
                final Exception[] lastException = new Exception[1];
                lastException[0] = null;

                try {
                    invokeLater(() -> {
                        if (positionsTable != null && rows.length > 0)
                            scrollToPosition(positionsTable, rows[0]);
                    });
                    operation.performOnStart();

                    final int maximumRangeLength = rows.length > 99 ? rows.length / (slowOperation ? 100 : 10) : rows.length;
                    new ContinousRange(rows, new RangeOperation() {
                        public void performOnIndex(final int index) {
                            if (index >= positionsModel.getRowCount()) return; // stale index after concurrent model change
                            NavigationPosition position = positionsModel.getPosition(index);
                            if (predicate.shouldOverwrite(position)) {
                                try {
                                    // ignoring the result since the performance boost of the continous
                                    // range operations outweights the possible optimization
                                    operation.run(index, position);
                                } catch (Exception e) {
                                    log.warning(format("Error while running operation %s on position %d: %s, %s", operation, index, e, printStackTrace(e)));
                                    lastException[0] = e;
                                }
                            }
                            getNotificationManager().showNotification(MessageFormat.format(
                                    BaseRouteConverter.getBundle().getString("augmenting-progress"), count[0]++, rows.length), cancelAction);
                        }

                        public void performOnRange(final int firstIndex, final int lastIndex) {
                            invokeLater(() -> {
                                positionsModel.fireTableRowsUpdated(firstIndex, lastIndex, operation.getColumnIndex());
                                if (positionsTable != null) {
                                    scrollToPosition(positionsTable, min(lastIndex + maximumRangeLength, positionsModel.getRowCount() - 1));
                                }
                            });
                        }

                        public boolean isInterrupted() {
                            synchronized (notificationMutex) {
                                return cancelAction.isCanceled() || !running;
                            }
                        }
                    }).performMonotonicallyIncreasing(maximumRangeLength);

                    if (lastException[0] != null && !isComputerOffline(lastException[0])) {
                        String errorMessage = BaseRouteConverter.getBundle().getString(operation.getMessagePrefix() + "error");
                        showError(frame,
                                MessageFormat.format(errorMessage, getLocalizedMessage(lastException[0])), frame.getTitle());
                    }
                } finally {
                    if (lastException[0] == null || !isComputerOffline(lastException[0])) {
                        int skippedCount = operation.getSkippedCount();
                        if (skippedCount > 0)
                            log.warning(format("%s could not determine data for %d of %d positions: %s",
                                    operation.getName(), skippedCount, rows.length, operation.getSkippedDetails()));

                        String message = skippedCount > 0 ?
                                MessageFormat.format(BaseRouteConverter.getBundle().getString("augmenting-finished-with-skipped"), count[0], skippedCount) :
                                MessageFormat.format(BaseRouteConverter.getBundle().getString("augmenting-finished"), count[0]);
                        invokeLater(() -> getNotificationManager().showNotification(message, null));
                    }
                }
            }
        });
    }

    private void processCoordinates(final JTable positionsTable,
                                    final PositionsModel positionsModel,
                                    final int[] rows,
                                    final OverwritePredicate predicate) {
        executeOperation(positionsTable, positionsModel, rows, true, predicate,
                new Operation() {
                    public String getName() {
                        return "CoordinatesPositionAugmenter";
                    }

                    public int getColumnIndex() {
                        return ALL_COLUMNS; // LONGITUDE_COLUMN_INDEX + LATITUDE_COLUMN_INDEX;
                    }

                    public void performOnStart() {
                    }

                    public boolean run(int index, NavigationPosition position) throws Exception {
                        NavigationPosition coordinates = findCoordinates(position, geocodingServiceFacade);
                        if (coordinates != null)
                            positionsModel.edit(index,
                                    new PositionColumnValues(asList(LONGITUDE_COLUMN_INDEX, LATITUDE_COLUMN_INDEX),
                                            Arrays.asList(coordinates.getLongitude(), coordinates.getLatitude())), false, true);
                        return coordinates != null;
                    }

                    public String getMessagePrefix() {
                        return "add-coordinates-";
                    }
                }
        );
    }

    static NavigationPosition findCoordinates(NavigationPosition position, GeocodingServiceFacade geocodingServiceFacade)
            throws IOException, ServiceUnavailableException {
        // the first hit for a name may be another place with the same name
        GoogleMapsPlace place = position instanceof Wgs84Position wgs84Position ? wgs84Position.getOrigin(GoogleMapsPlace.class) : null;
        NavigationPosition result = place != null ? geocodingServiceFacade.getPositionForPlace(place) : null;
        if (result != null)
            return result;

        for (String query : asGeocodingQueries(position.getDescription())) {
            result = geocodingServiceFacade.getPositionFor(query);
            if (result != null)
                return result;
        }
        return null;
    }

    // RouteConverter descriptions are "name; description", e.g. a place name and a note:
    // try the whole description first, then the name alone, which a geocoder may find
    static List<String> asGeocodingQueries(String description) {
        List<String> result = new ArrayList<>();
        String trimmed = trim(description);
        if (trimmed == null)
            return result;
        result.add(trimmed);
        String name = asName(trimmed);
        if (name != null && !name.equals(trimmed))
            result.add(name);
        return result;
    }

    public void addCoordinates() {
        int[] rows = positionsView.getSelectedRows();
        if (rows.length > 0)
            processCoordinates(positionsView, positionsModel, rows, NO_COORDINATE_PREDICATE);
    }


    private void processElevations(final JTable positionsTable,
                                   final PositionsModel positionsModel,
                                   final int[] rows,
                                   final OverwritePredicate predicate) {
        executeOperation(positionsTable, positionsModel, rows, true, predicate,
                new Operation() {
                    private final SkipTracker skipTracker = new SkipTracker();

                    public String getName() {
                        return "ElevationPositionAugmenter";
                    }

                    public int getColumnIndex() {
                        return ELEVATION_COLUMN_INDEX;
                    }

                    public void performOnStart() {
                        downloadElevationData(rows, true);
                    }

                    public boolean run(int index, NavigationPosition position) throws Exception {
                        String previousElevation = formatElevation(position.getElevation());
                        String nextElevation = getElevationFor(position);
                        if (isElevationLookupSkipped(position, nextElevation))
                            skipTracker.add(describePosition(index, position));
                        boolean changed = nextElevation != null && !nextElevation.equals(previousElevation);
                        if (changed)
                            positionsModel.edit(index, new PositionColumnValues(ELEVATION_COLUMN_INDEX, nextElevation), false, true);
                        return changed;
                    }

                    public String getMessagePrefix() {
                        return "add-elevation-";
                    }

                    public int getSkippedCount() {
                        return skipTracker.getCount();
                    }

                    public String getSkippedDetails() {
                        return skipTracker.getDetails();
                    }
                }
        );
    }

    String describePosition(int index, NavigationPosition position) {
        String description = position.getDescription();
        return description != null ? (index + 1) + ": " + description : String.valueOf(index + 1);
    }

    // an elevation lookup counts as skipped only if it was actually attempted, i.e. the
    // position had coordinates to look up; a position without coordinates was never queried
    boolean isElevationLookupSkipped(NavigationPosition position, String elevation) {
        return elevation == null && position.hasCoordinates();
    }

    private String getElevationFor(NavigationPosition position) throws IOException {
        if(!position.hasCoordinates())
            return null;

        Double elevation = elevationServiceFacade.getElevationFor(position.getLongitude(), position.getLatitude());
        if(elevation == null)
            return null;

        return formatElevation(elevation);
    }

    private void downloadElevationData(int[] rows, boolean waitForDownload) {
        if (!elevationServiceFacade.isDownload())
            return;
        List<LongitudeAndLatitude> longitudeAndLatitudes = new ArrayList<>();
        for (int row : rows) {
            // avoid exceptions due to parallel deletions
            if(row > positionsModel.getRowCount() - 1)
                continue;

            NavigationPosition position = positionsModel.getPosition(row);
            if (position.hasCoordinates())
                longitudeAndLatitudes.add(new LongitudeAndLatitude(position.getLongitude(), position.getLatitude()));
        }
        elevationServiceFacade.downloadElevationDataFor(longitudeAndLatitudes, waitForDownload);
    }

    public void addElevations() {
        int[] rows = positionsView.getSelectedRows();
        if (rows.length > 0)
            processElevations(positionsView, positionsModel, rows, COORDINATE_PREDICATE);
    }

    private void addAddresses(final JTable positionsTable,
                              final PositionsModel positionsModel,
                              final int[] rows,
                              final NearbyPositions nearbyPositions,
                              final OverwritePredicate predicate) {
        executeOperation(positionsTable, positionsModel, rows, true, predicate,
                new Operation() {
                    private final Map<NavigationPosition, String> descriptions = new IdentityHashMap<>();

                    public String getName() {
                        return "AddressPositionAugmenter";
                    }

                    public int getColumnIndex() {
                        return DESCRIPTION_COLUMN_INDEX;
                    }

                    public void performOnStart() {
                    }

                    public boolean run(int index, NavigationPosition position) throws Exception {
                        NavigationPosition representative = nearbyPositions.getRepresentative(position);
                        if (!descriptions.containsKey(representative))
                            descriptions.put(representative, geocodingServiceFacade.getNameAndAddressFor(representative));
                        String description = descriptions.get(representative);
                        if (description != null)
                            positionsModel.edit(index, new PositionColumnValues(DESCRIPTION_COLUMN_INDEX, description), false, true);
                        return description != null;
                    }

                    public String getMessagePrefix() {
                        return "add-address-";
                    }
                }
        );
    }

    public void addAddresses() {
        int[] rows = positionsView.getSelectedRows();
        if (rows.length == 0)
            return;

        GeocodingService service = geocodingServiceFacade.getGeocodingService();
        NearbyPositions nearbyPositions = groupPositions(service, positionsModel, rows);
        if (confirmRequests(service, nearbyPositions))
            addAddresses(positionsView, positionsModel, rows, nearbyPositions, COORDINATE_PREDICATE);
    }

    private boolean confirmRequests(GeocodingService service, NearbyPositions nearbyPositions) {
        return !isConfirmationRequired(service, nearbyPositions.getGroupCount()) || showConfirm(frame,
                MessageFormat.format(BaseRouteConverter.getBundle().getString("add-address-confirm-requests"),
                        service.getName(), nearbyPositions.getGroupCount(), nearbyPositions.getPositionCount()),
                frame.getTitle(), YES_NO_OPTION) == YES_OPTION;
    }

    // services that cost nothing are asked for every position, since this is more exact
    static NearbyPositions groupPositions(GeocodingService service, PositionsModel positionsModel, int[] rows) {
        return new NearbyPositions(service.isUsedByAutomatic() ? List.of() :
                stream(rows).mapToObj(positionsModel::getPosition).filter(COORDINATE_PREDICATE::shouldOverwrite).toList());
    }

    // services that Automatic leaves out cost the user money per request
    static boolean isConfirmationRequired(GeocodingService service, int requestCount) {
        return !service.isUsedByAutomatic() && requestCount > MAXIMUM_UNCONFIRMED_REQUESTS;
    }


    private void processSpeeds(final JTable positionsTable,
                               final PositionsModel positionsModel,
                               final int[] rows,
                               final OverwritePredicate predicate) {
        executeOperation(positionsTable, positionsModel, rows, false, predicate,
                new Operation() {
                    public String getName() {
                        return "SpeedPositionAugmenter";
                    }

                    public int getColumnIndex() {
                        return SPEED_COLUMN_INDEX;
                    }

                    public void performOnStart() {
                    }

                    public boolean run(int index, NavigationPosition position) {
                        NavigationPosition predecessor = index > 0 && index < positionsModel.getRowCount() ? positionsModel.getPosition(index - 1) : null;
                        if (predecessor != null) {
                            String previousSpeed = formatSpeed(position.getSpeed());
                            String nextSpeed = formatSpeed(position.calculateSpeed(predecessor));
                            boolean changed = nextSpeed != null && !nextSpeed.equals(previousSpeed);
                            if (changed)
                                positionsModel.edit(index, new PositionColumnValues(SPEED_COLUMN_INDEX, nextSpeed), false, true);
                            return changed;
                        }
                        return false;
                    }

                    public String getMessagePrefix() {
                        return "add-speed-";
                    }
                }
        );
    }

    public void addSpeeds() {
        int[] rows = positionsView.getSelectedRows();
        if (rows.length > 0)
            processSpeeds(positionsView, positionsModel, rows, COORDINATE_PREDICATE);
    }

    int findPredecessorWithTime(PositionsModel positionsModel, int index) {
        while (index >= 0 && index < positionsModel.getRowCount()) {
            NavigationPosition position = positionsModel.getPosition(index);
            if (position.hasTime())
                return index;
            index--;
        }
        return -1;
    }

    int findSuccessorWithTime(PositionsModel positionsModel, int index) {
        while (index < positionsModel.getRowCount()) {
            NavigationPosition position = positionsModel.getPosition(index);
            if (position.hasTime())
                return index;
            index++;
        }
        return -1;
    }

    /**
     * Calculates times for those of the given rows that have none, proportional to the distance
     * along the route between the nearest positions with a time before and after each row.
     * Existing times are never replaced. Everything is calculated up front, so that a calculated
     * time does not become the anchor for the next one, and keyed by position, so that a
     * concurrent change of the model does not assign a time to another position.
     *
     * @param rows the row indices in ascending order
     */
    Map<NavigationPosition, CompactCalendar> interpolateTimes(PositionsModel positionsModel, int[] rows) {
        Map<NavigationPosition, CompactCalendar> result = new IdentityHashMap<>();
        double[] distances = null;
        int predecessorIndex = -1, successorIndex = -1;
        for (int row : rows) {
            if (row >= positionsModel.getRowCount())
                break;
            NavigationPosition position = positionsModel.getPosition(row);
            if (position.hasTime())
                continue;

            // rows between the same two times share the search result
            if (row > successorIndex) {
                predecessorIndex = findPredecessorWithTime(positionsModel, row);
                successorIndex = findSuccessorWithTime(positionsModel, row);
                if (successorIndex == -1)
                    break;
            }
            if (predecessorIndex == -1)
                continue;

            if (distances == null)
                distances = positionsModel.getRoute().getDistancesFromStart(0, positionsModel.getRowCount() - 1);
            double distance = distances[successorIndex] - distances[predecessorIndex];
            double distanceRatio = distance > 0.0 ? (distances[row] - distances[predecessorIndex]) / distance : 0.0;

            long predecessorTime = positionsModel.getPosition(predecessorIndex).getTime().getTimeInMillis();
            long successorTime = positionsModel.getPosition(successorIndex).getTime().getTimeInMillis();
            result.put(position, fromMillis(predecessorTime + (long) ((successorTime - predecessorTime) * distanceRatio)));
        }
        return result;
    }

    private void processTimes(final JTable positionsTable,
                              final PositionsModel positionsModel,
                              final int[] rows,
                              final OverwritePredicate predicate) {
        executeOperation(positionsTable, positionsModel, rows, false, predicate,
                new Operation() {
                    private volatile Map<NavigationPosition, CompactCalendar> interpolatedTimes;

                    public String getName() {
                        return "TimePositionAugmenter";
                    }

                    public int getColumnIndex() {
                        return DATE_TIME_COLUMN_INDEX;
                    }

                    public void performOnStart() {
                        interpolatedTimes = interpolateTimes(positionsModel, rows);
                    }

                    public boolean run(int index, NavigationPosition position) {
                        // might have got a time since the calculation, e.g. during an elevation download
                        CompactCalendar nextTime = position.hasTime() ? null : interpolatedTimes.get(position);
                        boolean changed = nextTime != null;
                        if (changed)
                            positionsModel.edit(index, new PositionColumnValues(DATE_TIME_COLUMN_INDEX, nextTime), false, true);
                        return changed;
                    }

                    public String getMessagePrefix() {
                        return "add-time-";
                    }
                }
        );
    }

    public void addTimes() {
        int[] rows = positionsView.getSelectedRows();
        if (rows.length > 0)
            processTimes(positionsView, positionsModel, rows, COORDINATE_PREDICATE);
    }

    private void processDepartureTimes(final JTable positionsTable,
                                       final PositionsModel positionsModel,
                                       final int[] rows,
                                       final CompactCalendar[] arrivalTimes,
                                       final OverwritePredicate predicate) {
        executeOperation(positionsTable, positionsModel, rows, false, predicate,
                new Operation() {
                    public String getName() {
                        return "DepartureTimePositionAugmenter";
                    }

                    public int getColumnIndex() {
                        return DATE_TIME_COLUMN_INDEX;
                    }

                    public void performOnStart() {
                    }

                    public boolean run(int index, NavigationPosition position) {
                        CompactCalendar previousTime = position.getTime();
                        CompactCalendar nextTime = arrivalTimes[index];
                        boolean changed = nextTime != null && !nextTime.equals(previousTime);
                        if (changed)
                            positionsModel.edit(index, new PositionColumnValues(DATE_TIME_COLUMN_INDEX, nextTime), false, true);
                        return changed;
                    }

                    public String getMessagePrefix() {
                        return "add-departure-time-";
                    }
                }
        );
    }

    /**
     * Sets a departure time and overwrites every position's time with its arrival
     * time of day, computed from the route's cumulative routing durations. Shows
     * {@code add-departure-time-error} and makes no change when the route has no
     * computed travel times.
     *
     * @param departure the departure time for the first position of the route
     */
    public void addDepartureTimes(CompactCalendar departure) {
        int rowCount = positionsModel.getRowCount();
        if (rowCount == 0)
            return;

        int[] rows = new int[rowCount];
        for (int i = 0; i < rowCount; i++)
            rows[i] = i;

        long[] cumulativeMillisFromStart = positionsModel.getTimesFromStart(rows);
        if (cumulativeMillisFromStart == null || cumulativeMillisFromStart.length == 0 ||
                cumulativeMillisFromStart[cumulativeMillisFromStart.length - 1] == 0) {
            showError(frame, BaseRouteConverter.getBundle().getString("add-departure-time-error"), frame.getTitle());
            return;
        }

        CompactCalendar[] arrivalTimes = ArrivalTimeCalculator.calculateArrivalTimes(departure, cumulativeMillisFromStart);
        processDepartureTimes(positionsView, positionsModel, rows, arrivalTimes, TAUTOLOGY_PREDICATE);
    }


    private int findRelativeIndex(int[] selectedIndices, int indexToSearch) {
        for (int i = 0; i < selectedIndices.length; i++)
            if (selectedIndices[i] == indexToSearch)
                return i;
        return indexToSearch;
    }

    private void processNumbers(final JTable positionsTable,
                                final PositionsModel positionsModel,
                                final int[] rows,
                                final int digitCount,
                                final NumberPattern numberPattern,
                                final NumberingStrategy numberingStrategy,
                                final OverwritePredicate predicate) {
        executeOperation(positionsTable, positionsModel, rows, false, predicate,
                new Operation() {
                    public String getName() {
                        return "NumberPositionAugmenter";
                    }

                    public int getColumnIndex() {
                        return DESCRIPTION_COLUMN_INDEX;
                    }

                    public void performOnStart() {
                    }

                    public boolean run(int index, NavigationPosition position) {
                        String previousDescription = position.getDescription();
                        int number = numberingStrategy.equals(Absolute_Position_Within_Position_List) ? index : findRelativeIndex(rows, index);
                        String nextDescription = getNumberedPosition(position, number, digitCount, numberPattern);
                        boolean changed = nextDescription != null && !nextDescription.equals(previousDescription);
                        if (changed)
                            positionsModel.edit(index, new PositionColumnValues(DESCRIPTION_COLUMN_INDEX, nextDescription), false, true);
                        return changed;
                    }

                    public String getMessagePrefix() {
                        return "add-number-";
                    }
                }
        );
    }

    public void addNumbers() {
        int[] rows = positionsView.getSelectedRows();
        if (rows.length == 0)
            return;

        int digitCount = widthInDigits(positionsModel.getRowCount() + 1);
        NumberPattern numberPattern = BaseRouteConverter.getInstance().getNumberPatternPreference();
        NumberingStrategy numberingStrategy = BaseRouteConverter.getInstance().getNumberingStrategyPreference();
        processNumbers(positionsView, positionsModel, rows, digitCount, numberPattern, numberingStrategy, COORDINATE_PREDICATE);
    }


    private void addData(final JTable positionsTable,
                         final PositionsModel positionsModel,
                         final int[] rows,
                         final OverwritePredicate predicate,
                         final boolean complementDescription,
                         final boolean complementTime,
                         final boolean complementElevation,
                         final boolean waitForDownload,
                         final boolean trackUndo) {
        executeOperation(positionsTable, positionsModel, rows, true, predicate,
                new Operation() {
                    private volatile Map<NavigationPosition, CompactCalendar> interpolatedTimes;
                    private final SkipTracker skipTracker = new SkipTracker();

                    public String getName() {
                        return "DataPositionAugmenter";
                    }

                    public int getColumnIndex() {
                        if(complementDescription && !complementElevation && !complementTime)
                            return DESCRIPTION_COLUMN_INDEX;
                        if(!complementDescription && complementElevation && !complementTime)
                            return ELEVATION_COLUMN_INDEX;
                        if(!complementDescription && !complementElevation && !complementTime)
                            return DATE_TIME_COLUMN_INDEX;
                        return ALL_COLUMNS; // might be DESCRIPTION_COLUMN_INDEX, ELEVATION_COLUMN_INDEX, DATE_TIME_COLUMN_INDEX
                    }

                    public void performOnStart() {
                        if (complementTime)
                            interpolatedTimes = interpolateTimes(positionsModel, rows);
                        downloadElevationData(rows, waitForDownload);
                    }

                    public boolean run(int index, NavigationPosition position) throws Exception {
                        List<Integer> columnIndices = new ArrayList<>(3);
                        List<Object> columnValues = new ArrayList<>(3);

                        if (complementDescription) {
                            String nextDescription = waitForDownload ? geocodingServiceFacade.getAddressFor(position) : null;
                            if (nextDescription != null)
                                nextDescription = createDescription(index + 1, nextDescription);
                            String previousDescription = position.getDescription();
                            boolean changed = nextDescription != null && !nextDescription.equals(previousDescription);
                            if (changed) {
                                columnIndices.add(DESCRIPTION_COLUMN_INDEX);
                                columnValues.add(nextDescription);
                            }
                        }

                        if (complementElevation) {
                            boolean lookupElevation = waitForDownload || elevationServiceFacade.isDownload();
                            String previousElevation = formatElevation(position.getElevation());
                            String nextElevation = lookupElevation ? getElevationFor(position) : null;
                            if (lookupElevation && isElevationLookupSkipped(position, nextElevation))
                                skipTracker.add(describePosition(index, position));
                            boolean changed = nextElevation != null && !nextElevation.equals(previousElevation);
                            if (changed) {
                                columnIndices.add(ELEVATION_COLUMN_INDEX);
                                columnValues.add(nextElevation);
                            }
                        }

                        if (complementTime) {
                            // might have got a time since the calculation, e.g. during an elevation download
                            CompactCalendar nextTime = position.hasTime() ? null : interpolatedTimes.get(position);
                            if (nextTime != null) {
                                columnIndices.add(DATE_TIME_COLUMN_INDEX);
                                columnValues.add(nextTime);
                            }
                        }

                        positionsModel.edit(index, new PositionColumnValues(columnIndices, columnValues), false, trackUndo);
                        return complementDescription && columnIndices.contains(DESCRIPTION_COLUMN_INDEX) &&
                                complementElevation && columnIndices.contains(ELEVATION_COLUMN_INDEX) &&
                                complementTime && columnIndices.contains(DATE_TIME_COLUMN_INDEX);
                    }

                    public String getMessagePrefix() {
                        String messageKey = "add-data-";
                        if (complementDescription)
                            messageKey = "add-description-";
                        else if (complementElevation)
                            messageKey = "add-elevation-";
                        else if (complementTime)
                            messageKey = "add-time-";
                        return messageKey;
                    }

                    public int getSkippedCount() {
                        return skipTracker.getCount();
                    }

                    public String getSkippedDetails() {
                        return skipTracker.getDetails();
                    }
                }
        );
    }

    public void addData(int[] rows, boolean description, boolean time, boolean elevation, boolean waitForDownload, boolean trackUndo) {
        addData(positionsView, positionsModel, rows, COORDINATE_PREDICATE, description, time, elevation, waitForDownload, trackUndo);
    }


    public String createDescription(int index, String description) {
        if (description == null)
            description = BaseRouteConverter.getBundle().getString("new-position-name");
        NumberPattern numberPattern = BaseRouteConverter.getInstance().getNumberPatternPreference();
        String number = Integer.toString(index);
        return formatNumberedPosition(numberPattern, number, description);
    }
}
