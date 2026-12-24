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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class GoogleMapsPlaceTest {
    private static final String PLACE_URL = "https://www.google.com/maps/place/Cafe+Alpha/data=!4m2!3m1!1s";

    @Test
    public void linkIdentifiesAPlace() {
        assertEquals(new GoogleMapsPlace("0x47a84e373f035901:0x42120465b5e3b70"),
                GoogleMapsPlace.fromUrl(PLACE_URL + "0x47a84e373f035901:0x42120465b5e3b70!8m2"));
        assertEquals(new GoogleMapsPlace("0x0:0x42120465b5e3b70"), GoogleMapsPlace.fromUrl(PLACE_URL + "0x0:0x42120465b5e3b70"));
    }

    @Test
    public void linkWithoutPlace() {
        assertNull(GoogleMapsPlace.fromUrl(null));
        assertNull(GoogleMapsPlace.fromUrl("https://www.google.com/maps/search/52.5,13.25"));
        assertNull(GoogleMapsPlace.fromUrl(PLACE_URL + "ChIJinvented"));
        assertNull(GoogleMapsPlace.fromUrl(PLACE_URL + "0x0:0x0"));
    }
}
