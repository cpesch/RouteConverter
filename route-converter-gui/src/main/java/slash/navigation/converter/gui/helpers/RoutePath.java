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
package slash.navigation.converter.gui.helpers;

import slash.navigation.common.NavigationPosition;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static java.lang.Math.IEEEremainder;
import static java.lang.Math.abs;
import static java.lang.Math.cos;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.Math.toRadians;
import static java.util.Comparator.comparingDouble;
import static slash.navigation.base.RouteCalculations.getSignificantPositions;

/**
 * The way that a position list takes: along the calculated route if there is one, else straight from position to position.
 *
 * @author Christian Pesch
 */

public class RoutePath {
    private static final double MINIMUM_THRESHOLD_METERS = 10.0;
    // Google does not document how long a route may be
    private static final int MAXIMUM_SIMPLIFIED_POSITIONS = 500;
    // the drawn route is rounded to microdegree precision (about 0.1 m) by the map library,
    // so a leg's endpoints are rarely exactly equal to the positions that produced them
    private static final double COORDINATE_TOLERANCE_DEGREES = 1E-5;

    private record Leg(NavigationPosition from, NavigationPosition to, List<NavigationPosition> between) {
    }

    private final List<NavigationPosition> path = new ArrayList<>();
    // for each element of the path the row of the position that it is or follows
    private final List<Integer> rows = new ArrayList<>();

    /**
     * @param positions  the rows of the position list
     * @param routedLegs the calculated ways between two successive positions, each including both of them
     */
    public RoutePath(List<? extends NavigationPosition> positions, List<List<NavigationPosition>> routedLegs) {
        List<Leg> legs = new ArrayList<>();
        for (List<NavigationPosition> leg : routedLegs) {
            if (leg.size() > 2)
                legs.add(new Leg(leg.getFirst(), leg.getLast(), leg.subList(1, leg.size() - 1)));
        }

        for (int row = 0; row < positions.size(); row++) {
            NavigationPosition position = positions.get(row);
            if (!position.hasCoordinates())
                continue;

            if (!path.isEmpty()) {
                int previousRow = rows.getLast();
                for (NavigationPosition between : findWay(legs, path.getLast(), position))
                    add(between, previousRow);
            }
            add(position, row);
        }
    }

    // finds the leg whose endpoints are close enough to from/to, tolerating the rounding
    // that the map library applies to the coordinates of the route it draws
    private static List<NavigationPosition> findWay(List<Leg> legs, NavigationPosition from, NavigationPosition to) {
        for (Leg leg : legs) {
            if (isCloseEnough(leg.from(), from) && isCloseEnough(leg.to(), to))
                return leg.between();
        }
        return List.of();
    }

    private static boolean isCloseEnough(NavigationPosition position, NavigationPosition other) {
        double longitudeDelta = IEEEremainder(position.getLongitude() - other.getLongitude(), 360.0);
        double latitudeDelta = position.getLatitude() - other.getLatitude();
        return abs(longitudeDelta) <= COORDINATE_TOLERANCE_DEGREES && abs(latitudeDelta) <= COORDINATE_TOLERANCE_DEGREES;
    }

    private void add(NavigationPosition position, int row) {
        path.add(position);
        rows.add(row);
    }

    /**
     * @return false if there are less than two positions with coordinates
     */
    public boolean isRoute() {
        return path.size() > 1;
    }

    /**
     * @return the path without the positions that change it the least, so that it fits into a request
     */
    public List<NavigationPosition> simplify() throws InterruptedException {
        int[] indices = getSignificantPositions(path, MINIMUM_THRESHOLD_METERS);
        for (double threshold = 2 * MINIMUM_THRESHOLD_METERS; indices.length > MAXIMUM_SIMPLIFIED_POSITIONS; threshold *= 2)
            indices = getSignificantPositions(path, threshold);

        List<NavigationPosition> result = new ArrayList<>(indices.length);
        for (int index : indices)
            result.add(path.get(index));
        return result;
    }

    /**
     * @return the elements in the order in which their positions are passed on the path
     */
    public <T> List<T> sort(List<T> elements, Function<T, ? extends NavigationPosition> toPosition) {
        Map<T, Double> locations = new IdentityHashMap<>();
        for (T element : elements)
            locations.put(element, locate(toPosition.apply(element)));

        List<T> result = new ArrayList<>(elements);
        result.sort(comparingDouble(locations::get));
        return result;
    }

    /**
     * @return the row at which to insert the position, so that it lies between the two it is closest to
     */
    public int getInsertRow(NavigationPosition position) {
        int index = min((int) locate(position), path.size() - 2);
        return rows.get(index) + 1;
    }

    /**
     * @return the index of the path element before the closest point of the path plus the fraction to the next element
     */
    private double locate(NavigationPosition position) {
        double cosLatitude = cos(toRadians(position.getLatitude()));
        double result = 0.0, minimumDistance = Double.MAX_VALUE;
        double fromX = getX(path.getFirst(), position, cosLatitude), fromY = getY(path.getFirst(), position);
        for (int i = 1; i < path.size(); i++) {
            double toX = getX(path.get(i), position, cosLatitude), toY = getY(path.get(i), position);
            double deltaX = toX - fromX, deltaY = toY - fromY;
            double squaredLength = deltaX * deltaX + deltaY * deltaY;
            double fraction = squaredLength > 0.0 ? max(0.0, min(1.0, -(fromX * deltaX + fromY * deltaY) / squaredLength)) : 0.0;
            double x = fromX + fraction * deltaX, y = fromY + fraction * deltaY;
            double distance = x * x + y * y;
            if (distance < minimumDistance) {
                minimumDistance = distance;
                result = i - 1 + fraction;
            }
            fromX = toX;
            fromY = toY;
        }
        return result;
    }

    // planar offsets in degrees of latitude are exact enough to compare distances
    private static double getX(NavigationPosition position, NavigationPosition origin, double cosLatitude) {
        return IEEEremainder(position.getLongitude() - origin.getLongitude(), 360.0) * cosLatitude;
    }

    private static double getY(NavigationPosition position, NavigationPosition origin) {
        return position.getLatitude() - origin.getLatitude();
    }
}
