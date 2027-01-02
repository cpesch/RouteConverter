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

import org.junit.jupiter.api.Test;
import slash.navigation.maps.vectortiles.java2d.Expression.EvaluationException;
import slash.navigation.maps.vectortiles.java2d.Expression.Properties;
import slash.navigation.maps.vectortiles.java2d.Expression.UnsupportedException;

import java.awt.Color;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link Expression}: every operator that RouteConverter's styles use.
 *
 * @author Christian Pesch
 */

public class ExpressionTest {
    private static final double ZOOM = 10.5;

    private final Map<String, Object> attributes = new HashMap<>(Map.of("class", "motorway", "lanes", 4.0,
            "toll", true, "ref", "A 7", "depth", "2000", "tags", "_t1_b2"));
    private final Properties feature = new Properties() {
        public Object get(String key) {
            return attributes.get(key);
        }

        public boolean has(String key) {
            return attributes.containsKey(key);
        }

        public String getGeometryType() {
            return "LineString";
        }
    };

    private static Expression compile(String json) {
        try {
            return Expression.compile(JavaTileRenderer.parseJson("{\"e\":" + json + "}").get("e"));
        } catch (IOException | UnsupportedException e) {
            throw new AssertionError(json, e);
        }
    }

    private Object evaluate(String json) {
        return compile(json).evaluate(ZOOM, feature);
    }

    private void assertFails(String json) {
        assertThrows(EvaluationException.class, () -> evaluate(json), json);
    }

    @Test
    public void testConstants() {
        assertEquals(3.0, evaluate("3"));
        assertEquals("text", evaluate("\"text\""));
        assertEquals(true, evaluate("true"));
        assertEquals(List.of(3.0, 2.0), evaluate("[3, 2]"));
        assertEquals(List.of("get", "class"), evaluate("[\"literal\", [\"get\", \"class\"]]"));
        assertEquals(List.of(1.0, 2.5), evaluate("[\"literal\", [1, 2.5]]"));
    }

    @Test
    public void testGetAndHas() {
        assertEquals("motorway", evaluate("[\"get\", \"class\"]"));
        assertNull(evaluate("[\"get\", \"missing\"]"));
        assertEquals(true, evaluate("[\"has\", \"class\"]"));
        assertEquals(false, evaluate("[\"has\", \"missing\"]"));
        assertNull(compile("[\"get\", \"class\"]").evaluate(ZOOM, null));
        assertEquals(false, compile("[\"has\", \"class\"]").evaluate(ZOOM, null));
    }

    @Test
    public void testGeometryType() {
        assertEquals("LineString", evaluate("[\"geometry-type\"]"));
        assertEquals(true, evaluate("[\"match\", [\"geometry-type\"], [\"LineString\", \"MultiLineString\"], true, false]"));
        assertEquals(false, evaluate("[\"match\", [\"geometry-type\"], [\"MultiPolygon\", \"Polygon\"], true, false]"));
        assertNull(compile("[\"geometry-type\"]").evaluate(ZOOM, null));
        assertTrue(compile("[\"geometry-type\"]").isFeatureDependent());
    }

    @Test
    public void testTypeOf() {
        assertEquals("string", evaluate("[\"typeof\", [\"get\", \"class\"]]"));
        assertEquals("number", evaluate("[\"typeof\", [\"get\", \"lanes\"]]"));
        assertEquals("boolean", evaluate("[\"typeof\", [\"get\", \"toll\"]]"));
        assertEquals("null", evaluate("[\"typeof\", [\"get\", \"missing\"]]"));
        assertEquals("array", evaluate("[\"typeof\", [\"literal\", [1, 2]]]"));
        assertEquals(false, evaluate("[\"==\", [\"typeof\", [\"get\", \"depth\"]], \"number\"]"));
    }

    @Test
    public void testColorNotations() {
        assertEquals(new Color(0xff, 0xcc, 0x88), Colors.parse("#fc8"));
        assertEquals(new Color(0xff, 0xcc, 0x88, 0x44), Colors.parse("#fc84"));
        assertEquals(new Color(0x12, 0x34, 0x56), Colors.parse("#123456"));
        assertEquals(new Color(0x12, 0x34, 0x56, 0x78), Colors.parse("#12345678"));
        assertEquals(new Color(158, 189, 255), Colors.parse("rgb(158,189,255)"));
        assertEquals(new Color(247, 239, 195, 255), Colors.parse("rgba(247, 239, 195, 1)"));
        assertEquals(new Color(0, 0, 0, 64), Colors.parse("rgba(0, 0, 0, 0.25)"));
        assertEquals(new Color(255, 0, 0), Colors.parse("hsl(0,100%,50%)"));
        assertEquals(new Color(0, 255, 0), Colors.parse("hsl(120, 100%, 50%)"));
        assertEquals(new Color(0, 0, 255), Colors.parse("hsl(240,100%,50%)"));
        assertEquals(new Color(128, 128, 128), Colors.parse("hsl(75,0%,50%)"));
        assertEquals(new Color(216, 224, 189), Colors.parse("hsl(75,37%,81%)"));
        assertEquals(new Color(0, 0, 0, 8), Colors.parse("hsla(0,0%,0%,0.03)"));
        for (String text : List.of("red", "#12", "#12345", "#ggg", "rgb(1,2)", "hsl(1,2,3)", "lab(1,2,3)", "rgb(a,b,c)", ""))
            assertThrows(EvaluationException.class, () -> Colors.parse(text), text);
    }

    @Test
    public void testNamesInTheLanguageOfTheUser() {
        // what VectorMapStyles makes of the text of the styles of OpenFreeMap for a German user
        String text = "[\"case\",[\"all\",[\"has\",\"name:nonlatin\"],[\"!=\",[\"get\",\"name:de\"],[\"get\",\"name:nonlatin\"]]]," +
                "[\"concat\",[\"coalesce\",[\"get\",\"name:de\"],[\"get\",\"name:latin\"]],\" \",[\"get\",\"name:nonlatin\"]]," +
                "[\"coalesce\",[\"get\",\"name:de\"],[\"get\",\"name_de\"],[\"get\",\"name\"]]]";
        attributes.clear();
        attributes.putAll(Map.of("name", "Москва", "name_en", "Moscow", "name_de", "Moskau", "name:de", "Moskau",
                "name:latin", "Moscow", "name:nonlatin", "Москва"));
        assertEquals("Moskau Москва", evaluate(text));
        // no German name known
        attributes.remove("name:de");
        assertEquals("Moscow Москва", evaluate(text));

        attributes.clear();
        attributes.putAll(Map.of("name", "Köln", "name_en", "Cologne", "name_de", "Köln", "name:de", "Köln", "name:latin", "Köln"));
        assertEquals("Köln", evaluate(text));
        // a road
        attributes.clear();
        attributes.putAll(Map.of("name", "Rue de Rivoli", "name_en", "Rue de Rivoli", "name_de", "Rue de Rivoli", "name:latin", "Rue de Rivoli"));
        assertEquals("Rue de Rivoli", evaluate(text));
        // the name in the language of the user is the local one: not twice
        String russian = text.replace("name:de", "name:ru").replace(",[\"get\",\"name_de\"]", "");
        attributes.clear();
        attributes.putAll(Map.of("name", "Москва", "name:ru", "Москва", "name:latin", "Moscow", "name:nonlatin", "Москва"));
        assertEquals("Москва", evaluate(russian));
    }

    @Test
    public void testZoom() {
        assertEquals(ZOOM, evaluate("[\"zoom\"]"));
    }

    @Test
    public void testEquality() {
        assertEquals(true, evaluate("[\"==\", [\"get\", \"class\"], \"motorway\"]"));
        assertEquals(false, evaluate("[\"==\", [\"get\", \"class\"], \"path\"]"));
        assertEquals(true, evaluate("[\"==\", [\"get\", \"lanes\"], 4]"));
        // no conversion between texts and numbers
        assertEquals(false, evaluate("[\"==\", [\"get\", \"depth\"], 2000]"));
        assertEquals(false, evaluate("[\"==\", [\"get\", \"missing\"], 0]"));
        assertEquals(true, evaluate("[\"!=\", [\"get\", \"class\"], \"path\"]"));
        assertEquals(true, evaluate("[\"!=\", [\"get\", \"missing\"], 1]"));
        assertEquals(false, evaluate("[\"!=\", [\"get\", \"lanes\"], 4]"));
    }

    @Test
    public void testComparisons() {
        assertEquals(true, evaluate("[\">=\", [\"get\", \"lanes\"], 4]"));
        assertEquals(false, evaluate("[\">\", [\"get\", \"lanes\"], 4]"));
        assertEquals(true, evaluate("[\"<=\", [\"get\", \"lanes\"], 4]"));
        assertEquals(false, evaluate("[\"<\", [\"get\", \"lanes\"], 4]"));
        assertEquals(true, evaluate("[\">\", [\"get\", \"lanes\"], 3.5]"));
        assertEquals(true, evaluate("[\"<\", [\"get\", \"class\"], \"path\"]"));
        assertFails("[\">=\", [\"get\", \"missing\"], 8]");
        assertFails("[\"<=\", [\"get\", \"depth\"], 8]");
    }

    @Test
    public void testLogic() {
        assertEquals(true, evaluate("[\"all\", [\"has\", \"class\"], [\"get\", \"toll\"]]"));
        assertEquals(false, evaluate("[\"all\", [\"has\", \"class\"], [\"has\", \"missing\"]]"));
        assertEquals(true, evaluate("[\"all\"]"));
        assertEquals(true, evaluate("[\"any\", [\"has\", \"missing\"], [\"get\", \"toll\"]]"));
        assertEquals(false, evaluate("[\"any\", [\"has\", \"missing\"]]"));
        assertEquals(false, evaluate("[\"!\", [\"get\", \"toll\"]]"));
        assertEquals(true, evaluate("[\"!\", [\"has\", \"missing\"]]"));
        assertFails("[\"!\", [\"get\", \"class\"]]");
        assertFails("[\"all\", [\"get\", \"missing\"]]");
        // stops at the first argument that decides
        assertEquals(false, evaluate("[\"all\", false, [\"get\", \"class\"]]"));
        assertEquals(true, evaluate("[\"any\", true, [\"get\", \"class\"]]"));
    }

    @Test
    public void testMatch() {
        assertEquals("red", evaluate("[\"match\", [\"get\", \"class\"], \"motorway\", \"red\", \"path\", \"grey\", \"white\"]"));
        assertEquals(true, evaluate("[\"match\", [\"get\", \"class\"], [\"trunk\", \"motorway\"], true, false]"));
        assertEquals(false, evaluate("[\"match\", [\"get\", \"class\"], [\"trunk\", \"primary\"], true, false]"));
        assertEquals(8.0, evaluate("[\"match\", [\"get\", \"lanes\"], [1, 2], 3, 4, 8, 0]"));
        assertEquals(0.0, evaluate("[\"match\", [\"get\", \"missing\"], [1, 2], 3, 4, 8, 0]"));
        // a text does not match a number
        assertEquals(0.0, evaluate("[\"match\", [\"get\", \"depth\"], 2000, 1, 0]"));
        assertEquals("motorway", evaluate("[\"match\", [\"get\", \"lanes\"], 4, [\"get\", \"class\"], \"none\"]"));
    }

    @Test
    public void testCaseAndCoalesce() {
        assertEquals("toll", evaluate("[\"case\", [\"get\", \"toll\"], \"toll\", \"free\"]"));
        assertEquals("b", evaluate("[\"case\", [\"has\", \"missing\"], \"a\", [\"has\", \"class\"], \"b\", \"c\"]"));
        assertEquals("c", evaluate("[\"case\", [\"has\", \"missing\"], \"a\", [\"has\", \"other\"], \"b\", \"c\"]"));
        assertEquals("A 7", evaluate("[\"coalesce\", [\"get\", \"missing\"], [\"get\", \"ref\"], \"none\"]"));
        assertEquals("none", evaluate("[\"coalesce\", [\"get\", \"missing\"], \"none\"]"));
        assertNull(evaluate("[\"coalesce\", [\"get\", \"missing\"]]"));
    }

    @Test
    public void testStep() {
        String step = "[\"step\", %s, \"a\", 5, \"b\", 7, \"c\"]";
        assertEquals("a", evaluate(step.formatted("4.9")));
        assertEquals("b", evaluate(step.formatted("5")));
        assertEquals("b", evaluate(step.formatted("6.9")));
        assertEquals("c", evaluate(step.formatted("7")));
        assertEquals("c", evaluate(step.formatted("[\"zoom\"]")));
        assertEquals(true, evaluate("[\"step\", [\"zoom\"], [\"has\", \"missing\"], 7, [\"has\", \"class\"]]"));
        assertFails(step.formatted("[\"get\", \"class\"]"));
    }

    @Test
    public void testLinearInterpolation() {
        String linear = "[\"interpolate\", [\"linear\"], %s, 5, 10, 9, 30, 11, 50]";
        assertEquals(10.0, evaluate(linear.formatted("2")));
        assertEquals(10.0, evaluate(linear.formatted("5")));
        assertEquals(20.0, evaluate(linear.formatted("7")));
        assertEquals(30.0, evaluate(linear.formatted("9")));
        assertEquals(45.0, evaluate(linear.formatted("[\"zoom\"]")));
        assertEquals(50.0, evaluate(linear.formatted("19")));
        assertFails(linear.formatted("[\"get\", \"depth\"]"));
        assertEquals(30.0, evaluate(linear.formatted("[\"to-number\", [\"get\", \"depth\"]]").replace("9, 30", "2000, 30").replace("11, 50", "3000, 50")));
    }

    @Test
    public void testExponentialInterpolation() {
        // base 2 between 10 and 12: (2^0.5 - 1) / (2^2 - 1) of the way
        double fraction = (Math.sqrt(2) - 1) / 3;
        assertEquals(1 + 3 * fraction, (double) evaluate("[\"interpolate\", [\"exponential\", 2], [\"zoom\"], 10, 1, 12, 4]"), 1e-12);
        assertEquals(2.5, (double) evaluate("[\"interpolate\", [\"exponential\", 1], 11, 10, 1, 12, 4]"), 1e-12);
    }

    @Test
    public void testInterpolationOfColors() {
        assertEquals(new Color(0x80, 0x40, 0x20), evaluate("[\"interpolate\", [\"linear\"], 5, 0, \"#000000\", 10, \"#ff8040\"]"));
        assertEquals(new Color(0xff, 0x80, 0x40), evaluate("[\"interpolate\", [\"linear\"], 15, 0, \"#000000\", 10, \"#ff8040\"]"));
        assertFails("[\"interpolate\", [\"linear\"], 5, 0, \"red\", 10, \"#ff8040\"]");
        assertFails("[\"interpolate\", [\"linear\"], 5, 0, 1, 10, \"#ff8040\"]");
    }

    @Test
    public void testInterpolationWithOutputsPerFeature() {
        Expression expression = compile("[\"interpolate\", [\"exponential\", 2], [\"zoom\"], " +
                "8, [\"match\", [\"get\", \"lanes\"], 4, 2.5, 0], 12, [\"match\", [\"get\", \"lanes\"], [4, 6], 8, 0]]");

        assertEquals(2.5, expression.evaluate(8, feature));
        assertEquals(8.0, expression.evaluate(12, feature));
        assertEquals(0.0, expression.evaluate(10, null));
    }

    @Test
    public void testIn() {
        assertEquals(true, evaluate("[\"in\", \"_t1\", [\"get\", \"tags\"]]"));
        assertEquals(false, evaluate("[\"in\", \"_t9\", [\"get\", \"tags\"]]"));
        assertEquals(true, evaluate("[\"in\", [\"get\", \"lanes\"], [\"literal\", [2, 4]]]"));
        assertEquals(false, evaluate("[\"in\", [\"get\", \"class\"], [\"literal\", [\"path\"]]]"));
        // nothing to search in: MapLibre reports an error, so a filter rejects the feature
        assertFails("[\"in\", \"_t1\", [\"get\", \"missing\"]]");
        assertFails("[\"!\", [\"in\", \"_t1\", [\"get\", \"missing\"]]]");
    }

    @Test
    public void testConversions() {
        assertEquals(2000.0, evaluate("[\"to-number\", [\"get\", \"depth\"]]"));
        assertEquals(4.0, evaluate("[\"to-number\", [\"get\", \"lanes\"]]"));
        assertEquals(0.0, evaluate("[\"to-number\", [\"get\", \"missing\"]]"));
        assertEquals(1.0, evaluate("[\"to-number\", [\"get\", \"toll\"]]"));
        assertEquals(7.0, evaluate("[\"to-number\", [\"get\", \"class\"], 7]"));
        assertFails("[\"to-number\", [\"get\", \"class\"]]");
        assertEquals("4", evaluate("[\"to-string\", [\"get\", \"lanes\"]]"));
        assertEquals("1.5", evaluate("[\"to-string\", 1.5]"));
        assertEquals("", evaluate("[\"to-string\", [\"get\", \"missing\"]]"));
        assertEquals("true", evaluate("[\"to-string\", [\"get\", \"toll\"]]"));
    }

    @Test
    public void testTexts() {
        assertEquals("A 7 (4)", evaluate("[\"concat\", [\"get\", \"ref\"], \" (\", [\"get\", \"lanes\"], \")\", [\"get\", \"missing\"]]"));
        assertEquals(3.0, evaluate("[\"length\", [\"get\", \"ref\"]]"));
        assertEquals(2.0, evaluate("[\"length\", [\"literal\", [1, 2]]]"));
        assertFails("[\"length\", [\"get\", \"lanes\"]]");
        assertEquals("7", evaluate("[\"slice\", [\"get\", \"ref\"], 2]"));
        assertEquals("A", evaluate("[\"slice\", [\"get\", \"ref\"], 0, 1]"));
        assertEquals(" 7", evaluate("[\"slice\", [\"get\", \"ref\"], -2]"));
        assertEquals("A ", evaluate("[\"slice\", [\"get\", \"ref\"], 0, -1]"));
        assertEquals("", evaluate("[\"slice\", [\"get\", \"ref\"], 5, 9]"));
        assertEquals(List.of(2.0), evaluate("[\"slice\", [\"literal\", [1, 2, 3]], 1, 2]"));
        assertFails("[\"slice\", [\"get\", \"missing\"], 1]");
    }

    @Test
    public void testArithmetic() {
        assertEquals(1.0, evaluate("[\"-\", [\"get\", \"lanes\"], 3]"));
        assertEquals(-4.0, evaluate("[\"-\", [\"get\", \"lanes\"]]"));
        assertEquals(24.0, evaluate("[\"*\", [\"get\", \"lanes\"], 2, 3]"));
        assertFails("[\"*\", [\"get\", \"class\"], 2]");
        assertFails("[\"-\", [\"get\", \"missing\"], 2]");
    }

    @Test
    public void testDependsOnFeature() {
        assertFalse(compile("[\"interpolate\", [\"linear\"], [\"zoom\"], 5, 1, 9, 3]").isFeatureDependent());
        assertFalse(compile("\"#ffffff\"").isFeatureDependent());
        assertFalse(compile("[\"step\", [\"zoom\"], \"a\", 7, \"b\"]").isFeatureDependent());
        assertTrue(compile("[\"get\", \"class\"]").isFeatureDependent());
        assertTrue(compile("[\"has\", \"class\"]").isFeatureDependent());
        assertTrue(compile("[\"interpolate\", [\"linear\"], [\"zoom\"], 5, 1, 9, [\"match\", [\"get\", \"a\"], 1, 2, 3]]").isFeatureDependent());
        assertTrue(compile("[\"match\", [\"get\", \"a\"], 1, 2, 3]").isFeatureDependent());
        assertTrue(compile("[\"step\", [\"zoom\"], \"a\", 7, [\"to-string\", [\"get\", \"a\"]]]").isFeatureDependent());
        assertTrue(compile("[\"all\", true, [\"!\", [\"has\", \"a\"]]]").isFeatureDependent());
    }

    @Test
    public void testUnsupported() {
        for (String json : List.of("[\"sqrt\", 4]", "[\"all\", [\"within\", 1]]", "[\"get\"]", "[\"get\", [\"get\", \"a\"]]",
                "[\"interpolate\", [\"cubic-bezier\", 0, 0, 1, 1], [\"zoom\"], 1, 2, 3, 4]", "[\"interpolate\", [\"linear\"], [\"zoom\"], 1, 2, 3]",
                "[\"interpolate\", [\"linear\"], [\"zoom\"], 3, 2, 1, 4]", "[\"step\", [\"zoom\"], 1, \"a\", 2]",
                "[\"match\", [\"get\", \"a\"], true, 1, 2]", "[\"case\", true, 1]", "[\"!\", true, false]", "[\"zoom\", 1]"))
            assertThrows(UnsupportedException.class, () -> Expression.compile(JavaTileRenderer.parseJson("{\"e\":" + json + "}").get("e")), json);
    }

    @Test
    public void testInterpolatesLists() throws Exception {
        // like the offset of a text
        Expression expression = Expression.compile(java.util.List.of("interpolate", java.util.List.of("linear"), java.util.List.of("zoom"),
                10, java.util.List.of("literal", java.util.List.of(0, 0.8)), 14, java.util.List.of("literal", java.util.List.of(0, 1.2))));

        assertEquals(java.util.List.of(0.0, 0.8), expression.evaluate(9, null));
        assertEquals(java.util.List.of(0.0, 1.0), expression.evaluate(12, null));
    }
}
