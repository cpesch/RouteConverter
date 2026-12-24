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
package slash.navigation.url;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The identifier that Google Maps links carry for a place, for example 0x47a84e373f035901:0x421b15a26b4a0b0. It is the
 * origin of positions that were read without coordinates, so that these can be looked up later. It is not saved.
 *
 * @author Christian Pesch
 */

public record GoogleMapsPlace(String identifier) {
    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("!1s(0x\\p{XDigit}{1,16}):(0x\\p{XDigit}{1,16})");
    private static final Pattern ZERO_PATTERN = Pattern.compile("0x0+");

    /**
     * @return the place, or null if the link does not identify one
     */
    public static GoogleMapsPlace fromUrl(String url) {
        if (url == null)
            return null;
        // the first number may be 0, the second one identifies the place
        Matcher matcher = IDENTIFIER_PATTERN.matcher(url);
        return matcher.find() && !ZERO_PATTERN.matcher(matcher.group(2)).matches() ?
                new GoogleMapsPlace(matcher.group(1) + ":" + matcher.group(2)) : null;
    }
}
