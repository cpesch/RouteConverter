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
package slash.navigation.javaguard;

/**
 * Main-Class of the RouteConverter jar for Linux: macOS takes the name in the menu
 * bar and the Dock from the simple name of the Main-Class when the jar has a
 * splash screen, before any Java code runs. With {@link JavaVersionGuard} as
 * Main-Class that name was JavaVersionGuard.
 *
 * @author Christian Pesch
 */
public class RouteConverter {
    public static void main(String[] args) throws Throwable {
        JavaVersionGuard.main(args);
    }
}
