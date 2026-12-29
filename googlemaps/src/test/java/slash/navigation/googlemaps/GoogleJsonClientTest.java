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
package slash.navigation.googlemaps;

import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class GoogleJsonClientTest {
    @Test
    public void decodesJsonWithoutCharsetAsUtf8() throws Exception {
        String json = "{\"name\": \"Köln\"}";
        BasicClassicHttpResponse response = new BasicClassicHttpResponse(200);
        response.setEntity(new ByteArrayEntity(json.getBytes(UTF_8), ContentType.create("application/json")));

        assertEquals(new GoogleJsonClient.Response(200, json), GoogleJsonClient.toResponse(response));
    }

    @Test
    public void responseWithoutBodyIsEmpty() throws Exception {
        assertEquals(new GoogleJsonClient.Response(204, ""), GoogleJsonClient.toResponse(new BasicClassicHttpResponse(204)));
    }
}
