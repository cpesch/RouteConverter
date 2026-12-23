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
package slash.navigation.converter.gui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class BaseRouteConverterTest {
    @Test
    public void testAsLinesShowsAllReasonsUpToTheMaximum() {
        assertEquals("", BaseRouteConverter.asLines(List.of()));
        assertEquals("a", BaseRouteConverter.asLines(List.of("a")));
        assertEquals("a\nb\nc\nd\ne", BaseRouteConverter.asLines(List.of("a", "b", "c", "d", "e")));
    }

    @Test
    public void testAsLinesMarksOmittedReasons() {
        assertEquals("a\nb\nc\nd\ne\n...", BaseRouteConverter.asLines(List.of("a", "b", "c", "d", "e", "f")));
        assertEquals("a\nb\nc\nd\ne\n...", BaseRouteConverter.asLines(List.of("a", "b", "c", "d", "e", "f", "g")));
    }
}
