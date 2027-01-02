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
package slash.navigation.maps.vectortiles.java2d;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * An expression of a MapLibre style, prepared once and evaluated for a zoom level and a feature.
 * <p>
 * Knows the operators RouteConverter's own styles use, not the complete language. The values are
 * null, {@link Boolean}, {@link Double}, {@link String}, {@link Color} and {@link List}.
 *
 * @author Christian Pesch
 */

abstract class Expression {

    /**
     * The attributes of a feature.
     */
    interface Properties {
        Object get(String key);

        boolean has(String key);

        /**
         * @return <code>Point</code>, <code>LineString</code> or <code>Polygon</code>, null if unknown
         */
        default String getGeometryType() {
            return null;
        }
    }

    /**
     * An expression that a style cannot contain here, like an unknown operator.
     */
    static class UnsupportedException extends Exception {
        UnsupportedException(String message) {
            super(message);
        }
    }

    /**
     * A value that an operator cannot work with. MapLibre then uses the default of the property
     * and lets a filter reject the feature.
     */
    static class EvaluationException extends RuntimeException {
        EvaluationException(String message) {
            super(message, null, false, false);
        }
    }

    private static final Properties NO_PROPERTIES = new Properties() {
        public Object get(String key) {
            return null;
        }

        public boolean has(String key) {
            return false;
        }
    };

    private boolean featureDependent;

    /**
     * @param properties the attributes of the feature, null if there is none
     * @throws EvaluationException if a value has the wrong type
     */
    Object evaluate(double zoom, Properties properties) {
        return apply(zoom, properties != null ? properties : NO_PROPERTIES);
    }

    protected abstract Object apply(double zoom, Properties properties);

    /**
     * @return whether the result may differ between the features of a tile
     */
    boolean isFeatureDependent() {
        return featureDependent;
    }

    Expression dependingOn(List<Expression> arguments) {
        for (Expression argument : arguments)
            featureDependent |= argument.featureDependent;
        return this;
    }

    Expression dependingOnFeature() {
        featureDependent = true;
        return this;
    }

    /**
     * @param json a value of a style document: a list starting with the name of an operator is an
     *             expression, everything else stands for itself
     */
    static Expression compile(Object json) throws UnsupportedException {
        if (json instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof String operator)
            return compileOperator(operator, list);
        return constant(normalize(json));
    }

    private static Expression constant(Object value) {
        return new Expression() {
            protected Object apply(double zoom, Properties properties) {
                return value;
            }
        };
    }

    /**
     * Makes numbers doubles, also within lists.
     */
    static Object normalize(Object json) {
        if (json instanceof Number number)
            return number.doubleValue();
        if (json instanceof List<?> list) {
            List<Object> result = new ArrayList<>(list.size());
            for (Object element : list)
                result.add(normalize(element));
            return result;
        }
        return json;
    }

    private interface Function {
        Object apply(double zoom, Properties properties, List<Expression> arguments);
    }

    private static Expression function(List<Expression> arguments, Function function) {
        return new Expression() {
            protected Object apply(double zoom, Properties properties) {
                return function.apply(zoom, properties, arguments);
            }
        }.dependingOn(arguments);
    }

    private static List<Expression> compileArguments(List<?> list, int from) throws UnsupportedException {
        List<Expression> result = new ArrayList<>(list.size());
        for (int i = from; i < list.size(); i++)
            result.add(compile(list.get(i)));
        return result;
    }

    private static void checkCount(String operator, List<?> list, int minimum, int maximum) throws UnsupportedException {
        int count = list.size() - 1;
        if (count < minimum || count > maximum)
            throw new UnsupportedException("Operator '" + operator + "' with " + count + " arguments");
    }

    private static Expression compileOperator(String operator, List<?> list) throws UnsupportedException {
        switch (operator) {
            case "literal":
                checkCount(operator, list, 1, 1);
                return constant(normalize(list.get(1)));
            case "zoom":
                checkCount(operator, list, 0, 0);
                return new Expression() {
                    protected Object apply(double zoom, Properties properties) {
                        return zoom;
                    }
                };
            case "geometry-type":
                checkCount(operator, list, 0, 0);
                return new Expression() {
                    protected Object apply(double zoom, Properties properties) {
                        return properties.getGeometryType();
                    }
                }.dependingOnFeature();
            case "get":
            case "has":
                checkCount(operator, list, 1, 1);
                if (!(list.get(1) instanceof String key))
                    throw new UnsupportedException("Operator '" + operator + "' without a literal key");
                boolean get = operator.equals("get");
                return new Expression() {
                    protected Object apply(double zoom, Properties properties) {
                        return get ? properties.get(key) : (Object) properties.has(key);
                    }
                }.dependingOnFeature();
            case "match":
                return compileMatch(list);
            case "step":
                return compileStep(list);
            case "interpolate":
                return compileInterpolate(list);
        }

        List<Expression> arguments = compileArguments(list, 1);
        switch (operator) {
            case "all":
                return function(arguments, (zoom, properties, args) -> {
                    for (Expression argument : args) {
                        if (!toBoolean(argument.apply(zoom, properties)))
                            return false;
                    }
                    return true;
                });
            case "any":
                return function(arguments, (zoom, properties, args) -> {
                    for (Expression argument : args) {
                        if (toBoolean(argument.apply(zoom, properties)))
                            return true;
                    }
                    return false;
                });
            case "!":
                checkCount(operator, list, 1, 1);
                return function(arguments, (zoom, properties, args) -> !toBoolean(args.get(0).apply(zoom, properties)));
            case "==":
            case "!=":
                checkCount(operator, list, 2, 2);
                boolean equal = operator.equals("==");
                return function(arguments, (zoom, properties, args) ->
                        Objects.equals(args.get(0).apply(zoom, properties), args.get(1).apply(zoom, properties)) == equal);
            case "<":
            case "<=":
            case ">":
            case ">=":
                checkCount(operator, list, 2, 2);
                return function(arguments, (zoom, properties, args) -> {
                    int comparison = compare(args.get(0).apply(zoom, properties), args.get(1).apply(zoom, properties));
                    return switch (operator) {
                        case "<" -> comparison < 0;
                        case "<=" -> comparison <= 0;
                        case ">" -> comparison > 0;
                        default -> comparison >= 0;
                    };
                });
            case "case":
                if (arguments.size() < 3 || arguments.size() % 2 == 0)
                    throw new UnsupportedException("Operator 'case' with " + arguments.size() + " arguments");
                return function(arguments, (zoom, properties, args) -> {
                    for (int i = 0; i + 1 < args.size(); i += 2) {
                        if (toBoolean(args.get(i).apply(zoom, properties)))
                            return args.get(i + 1).apply(zoom, properties);
                    }
                    return args.get(args.size() - 1).apply(zoom, properties);
                });
            case "coalesce":
                return function(arguments, (zoom, properties, args) -> {
                    for (Expression argument : args) {
                        Object value = argument.apply(zoom, properties);
                        if (value != null)
                            return value;
                    }
                    return null;
                });
            case "in":
                checkCount(operator, list, 2, 2);
                return function(arguments, (zoom, properties, args) ->
                        contains(args.get(1).apply(zoom, properties), args.get(0).apply(zoom, properties)));
            case "to-number":
                checkCount(operator, list, 1, Integer.MAX_VALUE);
                return function(arguments, (zoom, properties, args) -> {
                    Object value = null;
                    for (Expression argument : args) {
                        value = argument.apply(zoom, properties);
                        Double number = convertToNumber(value);
                        if (number != null)
                            return number;
                    }
                    throw new EvaluationException("Cannot convert " + value + " to a number");
                });
            case "to-string":
                checkCount(operator, list, 1, 1);
                return function(arguments, (zoom, properties, args) -> convertToString(args.get(0).apply(zoom, properties)));
            case "typeof":
                checkCount(operator, list, 1, 1);
                return function(arguments, (zoom, properties, args) -> {
                    Object value = args.get(0).apply(zoom, properties);
                    return value == null ? "null" : value instanceof String ? "string" :
                            value instanceof Double ? "number" : value instanceof Boolean ? "boolean" :
                                    value instanceof Color ? "color" : value instanceof List<?> ? "array" : "object";
                });
            case "concat":
                return function(arguments, (zoom, properties, args) -> {
                    StringBuilder builder = new StringBuilder();
                    for (Expression argument : args)
                        builder.append(convertToString(argument.apply(zoom, properties)));
                    return builder.toString();
                });
            case "length":
                checkCount(operator, list, 1, 1);
                return function(arguments, (zoom, properties, args) -> {
                    Object value = args.get(0).apply(zoom, properties);
                    if (value instanceof String string)
                        return (double) string.length();
                    if (value instanceof List<?> elements)
                        return (double) elements.size();
                    throw new EvaluationException("No string or array: " + value);
                });
            case "slice":
                checkCount(operator, list, 2, 3);
                return function(arguments, (zoom, properties, args) -> {
                    Object value = args.get(0).apply(zoom, properties);
                    int length = value instanceof String string ? string.length() :
                            value instanceof List<?> elements ? elements.size() : -1;
                    if (length == -1)
                        throw new EvaluationException("No string or array: " + value);
                    int from = toIndex(toNumber(args.get(1).apply(zoom, properties)), length);
                    int to = args.size() > 2 ? toIndex(toNumber(args.get(2).apply(zoom, properties)), length) : length;
                    to = Math.max(from, to);
                    return value instanceof String string ? string.substring(from, to) :
                            new ArrayList<>(((List<?>) value).subList(from, to));
                });
            case "-":
                checkCount(operator, list, 1, 2);
                return function(arguments, (zoom, properties, args) -> {
                    double first = toNumber(args.get(0).apply(zoom, properties));
                    return args.size() == 1 ? -first : first - toNumber(args.get(1).apply(zoom, properties));
                });
            case "*":
                checkCount(operator, list, 2, Integer.MAX_VALUE);
                return function(arguments, (zoom, properties, args) -> {
                    double result = 1;
                    for (Expression argument : args)
                        result *= toNumber(argument.apply(zoom, properties));
                    return result;
                });
            default:
                throw new UnsupportedException("Operator '" + operator + "'");
        }
    }

    private static Expression compileMatch(List<?> list) throws UnsupportedException {
        if (list.size() < 5 || list.size() % 2 == 0)
            throw new UnsupportedException("Operator 'match' with " + (list.size() - 1) + " arguments");
        Expression input = compile(list.get(1));
        Expression fallback = compile(list.get(list.size() - 1));
        Map<Object, Expression> branches = new HashMap<>();
        List<Expression> arguments = new ArrayList<>(List.of(input, fallback));
        for (int i = 2; i + 1 < list.size(); i += 2) {
            Expression output = compile(list.get(i + 1));
            arguments.add(output);
            Object labels = normalize(list.get(i));
            for (Object label : labels instanceof List<?> several ? several : List.of(labels)) {
                if (!(label instanceof String) && !(label instanceof Double))
                    throw new UnsupportedException("Operator 'match' with the label " + label);
                branches.putIfAbsent(label, output);
            }
        }
        return new Expression() {
            protected Object apply(double zoom, Properties properties) {
                Object value = input.apply(zoom, properties);
                Expression branch = value != null ? branches.get(value) : null;
                return (branch != null ? branch : fallback).apply(zoom, properties);
            }
        }.dependingOn(arguments);
    }

    private static double[] compileStops(String operator, List<?> list, int from) throws UnsupportedException {
        double[] stops = new double[(list.size() - from) / 2];
        for (int i = 0; i < stops.length; i++) {
            if (!(list.get(from + 2 * i) instanceof Number number))
                throw new UnsupportedException("Operator '" + operator + "' with the stop " + list.get(from + 2 * i));
            stops[i] = number.doubleValue();
            if (i > 0 && stops[i] <= stops[i - 1])
                throw new UnsupportedException("Operator '" + operator + "' with stops that do not ascend");
        }
        return stops;
    }

    private static Expression compileStep(List<?> list) throws UnsupportedException {
        if (list.size() < 5 || list.size() % 2 == 0)
            throw new UnsupportedException("Operator 'step' with " + (list.size() - 1) + " arguments");
        Expression input = compile(list.get(1));
        double[] stops = compileStops("step", list, 3);
        // the output below the first stop, then one for each stop
        List<Expression> outputs = new ArrayList<>();
        for (int i = 2; i < list.size(); i += 2)
            outputs.add(compile(list.get(i)));
        List<Expression> arguments = new ArrayList<>(outputs);
        arguments.add(input);
        return new Expression() {
            protected Object apply(double zoom, Properties properties) {
                double value = toNumber(input.apply(zoom, properties));
                int index = 0;
                while (index < stops.length && value >= stops[index])
                    index++;
                return outputs.get(index).apply(zoom, properties);
            }
        }.dependingOn(arguments);
    }

    private static Expression compileInterpolate(List<?> list) throws UnsupportedException {
        if (list.size() < 5 || list.size() % 2 == 0)
            throw new UnsupportedException("Operator 'interpolate' with " + (list.size() - 1) + " arguments");
        double base;
        if (list.get(1) instanceof List<?> type && !type.isEmpty() && "linear".equals(type.get(0)))
            base = 1;
        else if (list.get(1) instanceof List<?> type && type.size() == 2 && "exponential".equals(type.get(0)) &&
                type.get(1) instanceof Number number)
            base = number.doubleValue();
        else
            throw new UnsupportedException("Interpolation " + list.get(1));

        Expression input = compile(list.get(2));
        double[] stops = compileStops("interpolate", list, 3);
        List<Expression> outputs = new ArrayList<>();
        for (int i = 4; i < list.size(); i += 2)
            outputs.add(compile(list.get(i)));
        List<Expression> arguments = new ArrayList<>(outputs);
        arguments.add(input);
        return new Expression() {
            protected Object apply(double zoom, Properties properties) {
                double value = toNumber(input.apply(zoom, properties));
                int last = stops.length - 1;
                if (value <= stops[0])
                    return toInterpolable(outputs.get(0).apply(zoom, properties));
                if (value >= stops[last])
                    return toInterpolable(outputs.get(last).apply(zoom, properties));

                int index = 0;
                while (value >= stops[index + 1])
                    index++;
                double fraction = getFraction(base, value, stops[index], stops[index + 1]);
                return interpolate(toInterpolable(outputs.get(index).apply(zoom, properties)),
                        toInterpolable(outputs.get(index + 1).apply(zoom, properties)), fraction);
            }
        }.dependingOn(arguments);
    }

    private static double getFraction(double base, double value, double lower, double upper) {
        double difference = upper - lower;
        double progress = value - lower;
        if (base == 1)
            return progress / difference;
        return (Math.pow(base, progress) - 1) / (Math.pow(base, difference) - 1);
    }

    private static Object toInterpolable(Object value) {
        if (value instanceof Double || value instanceof Color || value instanceof List<?>)
            return value;
        if (value instanceof String string)
            return Colors.parse(string);
        throw new EvaluationException("Cannot interpolate " + value);
    }

    private static Object interpolate(Object lower, Object upper, double fraction) {
        if (lower instanceof Double from && upper instanceof Double to)
            return from + (to - from) * fraction;
        if (lower instanceof Color from && upper instanceof Color to)
            return new Color(mix(from.getRed(), to.getRed(), fraction), mix(from.getGreen(), to.getGreen(), fraction),
                    mix(from.getBlue(), to.getBlue(), fraction), mix(from.getAlpha(), to.getAlpha(), fraction));
        if (lower instanceof List<?> from && upper instanceof List<?> to && from.size() == to.size()) {
            // like the offset of a text
            List<Object> result = new ArrayList<>(from.size());
            for (int i = 0; i < from.size(); i++)
                result.add(interpolate(from.get(i), to.get(i), fraction));
            return result;
        }
        throw new EvaluationException("Cannot interpolate between " + lower + " and " + upper);
    }

    private static int mix(int from, int to, double fraction) {
        return (int) Math.round(from + (to - from) * fraction);
    }

    private static boolean toBoolean(Object value) {
        if (value instanceof Boolean bool)
            return bool;
        throw new EvaluationException("No boolean: " + value);
    }

    private static double toNumber(Object value) {
        if (value instanceof Double number)
            return number;
        throw new EvaluationException("No number: " + value);
    }

    private static int toIndex(double index, int length) {
        int result = (int) index;
        if (result < 0)
            result += length;
        return Math.max(0, Math.min(result, length));
    }

    private static int compare(Object first, Object second) {
        if (first instanceof Double a && second instanceof Double b)
            return Double.compare(a, b);
        if (first instanceof String a && second instanceof String b)
            return a.compareTo(b);
        throw new EvaluationException("Cannot compare " + first + " and " + second);
    }

    private static boolean contains(Object haystack, Object needle) {
        if (haystack instanceof List<?> list)
            return list.contains(needle);
        if (haystack instanceof String string && needle instanceof String part)
            return string.contains(part);
        throw new EvaluationException("Cannot search " + needle + " in " + haystack);
    }

    private static Double convertToNumber(Object value) {
        if (value == null)
            return 0.0;
        if (value instanceof Double number)
            return number;
        if (value instanceof Boolean bool)
            return bool ? 1.0 : 0.0;
        if (value instanceof String string) {
            try {
                return Double.valueOf(string.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    static String convertToString(Object value) {
        if (value == null)
            return "";
        if (value instanceof Double number && number == Math.rint(number) && Math.abs(number) < 1e15)
            return Long.toString(number.longValue());
        if (value instanceof Color color)
            return "rgba(" + color.getRed() + "," + color.getGreen() + "," + color.getBlue() + "," + color.getAlpha() / 255.0 + ")";
        return value.toString();
    }
}
