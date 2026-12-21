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
package slash.navigation.maps.tileserver.helpers;

import org.junit.jupiter.api.Test;
import slash.navigation.maps.tileserver.ApiKeyProvider;
import slash.navigation.maps.tileserver.TileServerMapManager;
import slash.navigation.maps.tileserver.bindingoverlay.CatalogType;
import slash.navigation.maps.tileserver.bindingoverlay.OverlayServerType;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class OverlayServerUtilTest {
    private static final String XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <catalog xmlns="http://api.routeconverter.com/v1/schemas/overlayserver-catalog">
                <overlayServer id="hiking" name="Hiking Overlay" minZoom="3" maxZoom="17" active="false">
                    <host>overlay.example.com</host>
                    <urlPattern>/overlay/{z}/{x}/{y}.png</urlPattern>
                    <copyright>overlay</copyright>
                </overlayServer>
            </catalog>
            """;

    private static final String XML_WITH_ATTRIBUTION = """
            <?xml version="1.0" encoding="UTF-8"?>
            <catalog xmlns="http://api.routeconverter.com/v1/schemas/overlayserver-catalog">
                <overlayServer id="hiking" name="Hiking Overlay" minZoom="3" maxZoom="17" active="false">
                    <host>overlay.example.com</host>
                    <urlPattern>/overlay/{z}/{x}/{y}.png</urlPattern>
                    <copyright>overlay</copyright>
                    <attribution>Map data &amp;copy; &lt;a href="https://example.org/"&gt;Example&lt;/a&gt;</attribution>
                </overlayServer>
            </catalog>
            """;

    private static final String XML_WITH_UNKNOWN_ELEMENT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <catalog xmlns="http://api.routeconverter.com/v1/schemas/overlayserver-catalog">
                <overlayServer id="hiking" name="Hiking Overlay" minZoom="3" maxZoom="17" active="false">
                    <host>overlay.example.com</host>
                    <urlPattern>/overlay/{z}/{x}/{y}.png</urlPattern>
                    <copyright>overlay</copyright>
                    <futureElement>x</futureElement>
                </overlayServer>
            </catalog>
            """;

    private static final String XML_WITH_API_KEY = """
            <?xml version="1.0" encoding="UTF-8"?>
            <catalog xmlns="http://api.routeconverter.com/v1/schemas/overlayserver-catalog">
                <overlayServer id="stadia" name="Stadia Overlay" minZoom="1" maxZoom="18" active="true">
                    <host>tiles.stadiamaps.com</host>
                    <urlPattern>/overlay/{z}/{x}/{y}.png</urlPattern>
                    <copyright>stadia</copyright>
                    <attribution>Stadia</attribution>
                    <apiKey provider="stadia" name="Stadia Maps" parameter="Authorization" placement="header" headerPrefix="Stadia-Auth " signupUrl="https://example.org/signup" testUrl="https://example.org/test" keyOptional="true"/>
                </overlayServer>
            </catalog>
            """;

    private static final String XML_WITH_HIDPI_URL_PATTERN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <catalog xmlns="http://api.routeconverter.com/v1/schemas/overlayserver-catalog">
                <overlayServer id="osm" name="OpenStreetMap" minZoom="1" maxZoom="18" active="true">
                    <host>a.tile.openstreetmap.org</host>
                    <urlPattern>/overlay/{z}/{x}/{y}.png</urlPattern>
                    <hidpiUrlPattern>/overlay/{z}/{x}/{y}@2x.png</hidpiUrlPattern>
                    <copyright>osm</copyright>
                </overlayServer>
            </catalog>
            """;

    @Test
    public void testUnmarshalOverlayCatalog() throws Exception {
        CatalogType catalogType = OverlayServerUtil.unmarshal(new ByteArrayInputStream(XML.getBytes(StandardCharsets.UTF_8)));

        assertEquals(1, catalogType.getOverlayServer().size());
        OverlayServerType overlayServerType = catalogType.getOverlayServer().get(0);
        assertEquals("hiking", overlayServerType.getId());
        assertEquals("Hiking Overlay", overlayServerType.getName());
        assertEquals(1, overlayServerType.getHost().size());
        assertTrue(overlayServerType.getHost().contains("overlay.example.com"));
        assertEquals("/overlay/{z}/{x}/{y}.png", overlayServerType.getUrlPattern());
        assertEquals("overlay", overlayServerType.getCopyright());
        assertEquals(3, overlayServerType.getMinZoom().intValue());
        assertEquals(17, overlayServerType.getMaxZoom().intValue());
        assertEquals(Boolean.FALSE, overlayServerType.isActive());
        assertNull(overlayServerType.getAttribution());
        assertNull(overlayServerType.getHidpiUrlPattern());
    }

    @Test
    public void testUnmarshalApiKey() throws Exception {
        CatalogType catalogType = OverlayServerUtil.unmarshal(new ByteArrayInputStream(XML_WITH_API_KEY.getBytes(StandardCharsets.UTF_8)));

        ApiKeyProvider provider = TileServerMapManager.toApiKeyProvider(catalogType.getOverlayServer().get(0).getApiKey());
        assertEquals(new ApiKeyProvider("stadia", "Stadia Maps", "Authorization", "header", "Stadia-Auth ",
                "https://example.org/signup", null, "https://example.org/test", true), provider);
    }

    @Test
    public void testUnmarshalApiKeyDefaults() throws Exception {
        String xml = XML_WITH_API_KEY.replace(" placement=\"header\" headerPrefix=\"Stadia-Auth \"", "").replace(" keyOptional=\"true\"", "");
        CatalogType catalogType = OverlayServerUtil.unmarshal(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

        ApiKeyProvider provider = TileServerMapManager.toApiKeyProvider(catalogType.getOverlayServer().get(0).getApiKey());
        assertEquals("query", provider.placement());
        assertFalse(provider.keyOptional());
        assertNull(TileServerMapManager.toApiKeyProvider((slash.navigation.maps.tileserver.bindingoverlay.ApiKeyType) null));
    }

    @Test
    public void testUnmarshalHidpiUrlPattern() throws Exception {
        CatalogType catalogType = OverlayServerUtil.unmarshal(new ByteArrayInputStream(XML_WITH_HIDPI_URL_PATTERN.getBytes(StandardCharsets.UTF_8)));

        OverlayServerType overlayServerType = catalogType.getOverlayServer().get(0);
        assertEquals("/overlay/{z}/{x}/{y}.png", overlayServerType.getUrlPattern());
        assertEquals("/overlay/{z}/{x}/{y}@2x.png", overlayServerType.getHidpiUrlPattern());
    }

    @Test
    public void testUnmarshalAttribution() throws Exception {
        CatalogType catalogType = OverlayServerUtil.unmarshal(new ByteArrayInputStream(XML_WITH_ATTRIBUTION.getBytes(StandardCharsets.UTF_8)));

        OverlayServerType overlayServerType = catalogType.getOverlayServer().get(0);
        assertEquals("Map data &copy; <a href=\"https://example.org/\">Example</a>", overlayServerType.getAttribution());
    }

    @Test
    public void testUnmarshalIgnoresUnknownElement() throws Exception {
        CatalogType catalogType = OverlayServerUtil.unmarshal(new ByteArrayInputStream(XML_WITH_UNKNOWN_ELEMENT.getBytes(StandardCharsets.UTF_8)));

        assertEquals(1, catalogType.getOverlayServer().size());
        OverlayServerType overlayServerType = catalogType.getOverlayServer().get(0);
        assertEquals("hiking", overlayServerType.getId());
        assertEquals("Hiking Overlay", overlayServerType.getName());
        assertEquals("/overlay/{z}/{x}/{y}.png", overlayServerType.getUrlPattern());
        assertEquals("overlay", overlayServerType.getCopyright());
        assertNull(overlayServerType.getAttribution());
    }
}

