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
import slash.navigation.base.ParserContextImpl;
import slash.navigation.base.Wgs84Position;
import slash.navigation.base.Wgs84Route;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static java.util.Collections.singletonList;
import static org.junit.jupiter.api.Assertions.*;
import static slash.common.TestCase.assertDoubleEquals;
import static slash.common.io.Transfer.UTF8_ENCODING;
import static slash.navigation.base.RouteCalculations.asWgs84Position;

public class KurvigerUrlFormatTest {
    private static final String INPUT1 = "https://kurviger.de/?point=32.64013,-16.85148&point=32.70498,-16.8338&point=32.70624,-16.88255&point=32.66431,-16.86777&point=32.68353,-16.90509&point=32.67702,-16.94549&point=32.65959,-16.96608&point=32.74285,-17.02466&point=32.72115,-17.11077&point=32.72183,-17.15622&point=32.78202,-17.17759&point=32.86656,-17.17075&point=32.774,-16.87225&point=32.76274,-16.86161&point=32.74713,-16.82939&point=32.69222,-16.78324&point=32.64031,-16.85144";

    private static final String REAL_LINK = "https://kurviger.com/de/plan?point=46.798221%2C13.496331&padr.0=Spittal%20an%20der%20Drau%2C%20K%C3%A4rnten%2C%20%C3%96sterreich&point=47.527624%2C11.705603&padr.1=Achenkirch%2C%20Tirol%2C%20%C3%96sterreich&details=route_information&details=max_speed";

    private final KurvigerUrlFormat format = new KurvigerUrlFormat();

    @Test
    public void testFindURL() {
        String url = format.findURL(INPUT1);
        assertNotNull(url);
        assertTrue(url.startsWith("point=32.64013"));
        assertNull(format.findURL("don't care"));
    }

    @Test
    public void testFindURLKurvigerComVariants() {
        assertTrue(format.findURL("https://kurviger.com/?point=1.0,2.0").startsWith("point=1.0"));
        assertTrue(format.findURL("https://kurviger.com/plan?point=1.0,2.0").startsWith("point=1.0"));
        assertTrue(format.findURL("https://kurviger.com/de/plan?point=1.0,2.0").startsWith("point=1.0"));
        assertTrue(format.findURL("https://www.kurviger.com/?point=1.0,2.0").startsWith("point=1.0"));
    }

    @Test
    public void testFindURLInMiddleOfText() {
        String url = format.findURL("Check out this route: https://kurviger.com/?point=1.0,2.0&point=3.0,4.0 isn't it nice?");
        assertEquals("point=1.0,2.0&point=3.0,4.0", url);
    }

    @Test
    public void testFindURLReturnsNullWithoutPointParameter() {
        assertNull(format.findURL("https://kurviger.com/?overlay=location&ovd=lat%3D47.50533%26lng%3D11.707278"));
    }

    @Test
    public void testFindURLShortLink() {
        assertEquals("SHORTLINK:https://kurv.gr/RyGCR", format.findURL("https://kurv.gr/RyGCR"));
    }

    @Test
    public void testFindURLShortLinkInUrlFile() {
        String text = "[InternetShortcut]\nURL=https://kurv.gr/RyGCR\nIconIndex=0\n";
        assertEquals("SHORTLINK:https://kurv.gr/RyGCR", format.findURL(text));
    }

    @Test
    public void testFindURLPrefersFullLinkOverShortLink() {
        String text = "Full: https://kurviger.com/?point=1.0,2.0 Short: https://kurv.gr/RyGCR";
        String url = format.findURL(text);
        assertEquals("point=1.0,2.0", url);
    }

    @Test
    public void testParsePositions() {
        String url = format.findURL(INPUT1);
        Map<String, List<String>> parameters = format.parseURLParameters(url, UTF8_ENCODING);
        List<Wgs84Position> positions = format.parsePositions(parameters);
        assertNotNull(positions);
        assertEquals(17, positions.size());
        Wgs84Position position1 = positions.get(1);
        assertDoubleEquals(-16.8338, position1.getLongitude());
        assertDoubleEquals(32.70498, position1.getLatitude());
        Wgs84Position position3 = positions.get(3);
        assertDoubleEquals(-16.86777, position3.getLongitude());
        assertDoubleEquals(32.66431, position3.getLatitude());
    }

    @Test
    public void testFindURLInUrlFileDoesNotGlueNextLineToName() {
        String text = "[InternetShortcut]\r\nURL=https://kurviger.com/?point=47.1,9.1&padr.0=Achenkirch\r\nIconIndex=0\r\n";
        Map<String, List<String>> parameters = format.parseURLParameters(format.findURL(text), UTF8_ENCODING);
        assertEquals("Achenkirch", format.parsePositions(parameters).get(0).getDescription());
    }

    @Test
    public void testParsePositionsFromRealLink() {
        String url = format.findURL(REAL_LINK);
        assertNotNull(url);
        Map<String, List<String>> parameters = format.parseURLParameters(url, UTF8_ENCODING);
        List<Wgs84Position> positions = format.parsePositions(parameters);

        assertEquals(2, positions.size());
        assertDoubleEquals(46.798221, positions.get(0).getLatitude());
        assertDoubleEquals(13.496331, positions.get(0).getLongitude());
        assertEquals("Spittal an der Drau, Kärnten, Österreich", positions.get(0).getDescription());
        assertDoubleEquals(47.527624, positions.get(1).getLatitude());
        assertDoubleEquals(11.705603, positions.get(1).getLongitude());
        assertEquals("Achenkirch, Tirol, Österreich", positions.get(1).getDescription());
    }

    @Test
    public void testParsePositionsPnameWinsOverPadr() {
        Map<String, List<String>> parameters = format.parseURLParameters(
                "point=47.1,9.1&point=47.2,9.2&pname.0=Start&padr.0=Fallback", UTF8_ENCODING);
        List<Wgs84Position> positions = format.parsePositions(parameters);
        assertEquals(2, positions.size());
        assertEquals("Start", positions.get(0).getDescription());
    }

    @Test
    public void testParsePositionsIgnoresDescriptionIndexBeyondPointCount() {
        Map<String, List<String>> parameters = format.parseURLParameters(
                "point=47.1,9.1&point=47.2,9.2&point=47.3,9.3&pname.7=Unused", UTF8_ENCODING);
        List<Wgs84Position> positions = format.parsePositions(parameters);
        assertEquals(3, positions.size());
    }

    @Test
    public void testParsePositionsSkipsUnparsablePointAndKeepsDescriptionIndex() {
        Map<String, List<String>> parameters = format.parseURLParameters(
                "point=47.1,9.1&point=bad&point=47.3,9.3&pname.2=C", UTF8_ENCODING);
        List<Wgs84Position> positions = format.parsePositions(parameters);
        assertEquals(2, positions.size());
        assertEquals("C", positions.get(1).getDescription());
    }

    @Test
    public void testParsePositionsDocumentTitleWithCommaDoesNotThrow() {
        Map<String, List<String>> parameters = format.parseURLParameters(
                "point=47.1,9.1&document_title=Alps,Tour", UTF8_ENCODING);
        assertDoesNotThrow(() -> format.parsePositions(parameters));
    }

    @Test
    public void testParsePositionsFromUrlFileWithTrailingLine() {
        String text = "[InternetShortcut]\nURL=https://kurviger.com/?point=47.1,9.1&point=47.2,9.2\nIconIndex=0\n";
        String url = format.findURL(text);
        assertNotNull(url);
        Map<String, List<String>> parameters = format.parseURLParameters(url, UTF8_ENCODING);
        List<Wgs84Position> positions = format.parsePositions(parameters);
        assertEquals(2, positions.size());
        assertDoubleEquals(9.2, positions.get(1).getLongitude());
    }

    @Test
    public void testProcessURLRouteNameComesFromDocumentTitle() {
        ParserContextImpl<Wgs84Route> context = new ParserContextImpl<>();
        format.processURL("point=47.1,9.1&point=47.2,9.2&document_title=My%20Route", UTF8_ENCODING, context);
        assertEquals(1, context.getRoutes().size());
        assertEquals("My Route", context.getRoutes().get(0).getName());
    }

    @Test
    public void testProcessURLShortLinkResolvesToRouteAndCallsStubOnce() {
        List<String> calledWith = new ArrayList<>();
        format.setRedirectResolver(url -> {
            calledWith.add(url);
            return REAL_LINK;
        });

        ParserContextImpl<Wgs84Route> context = new ParserContextImpl<>();
        String url = format.findURL("https://kurv.gr/RyGCR");
        format.processURL(url, UTF8_ENCODING, context);

        assertEquals(1, context.getRoutes().size());
        assertEquals(2, context.getRoutes().get(0).getPositions().size());
        assertEquals(singletonList("https://kurv.gr/RyGCR"), calledWith);
    }

    @Test
    public void testProcessURLShortLinkResolvingToOldKurvigerDeLinkWorks() {
        format.setRedirectResolver(url -> "https://kurviger.de/?point=1.0,2.0");

        ParserContextImpl<Wgs84Route> context = new ParserContextImpl<>();
        String url = format.findURL("https://kurv.gr/RyGCR");
        format.processURL(url, UTF8_ENCODING, context);

        assertEquals(1, context.getRoutes().size());
        assertEquals(1, context.getRoutes().get(0).getPositions().size());
    }

    @Test
    public void testProcessURLShortLinkResolvingToNullAppendsNoRoute() {
        format.setRedirectResolver(url -> null);
        assertAppendsNoRouteForShortLink();
    }

    @Test
    public void testProcessURLShortLinkResolvingToUnrelatedUrlAppendsNoRoute() {
        format.setRedirectResolver(url -> "https://example.com/");
        assertAppendsNoRouteForShortLink();
    }

    @Test
    public void testProcessURLShortLinkResolvingToAnotherShortLinkAppendsNoRoute() {
        format.setRedirectResolver(url -> "https://kurv.gr/other");
        assertAppendsNoRouteForShortLink();
    }

    @Test
    public void testProcessURLShortLinkResolvingThrowsIOExceptionAppendsNoRoute() {
        format.setRedirectResolver(url -> {
            throw new IOException("boom");
        });
        assertAppendsNoRouteForShortLink();
    }

    private void assertAppendsNoRouteForShortLink() {
        ParserContextImpl<Wgs84Route> context = new ParserContextImpl<>();
        String url = format.findURL("https://kurv.gr/RyGCR");
        assertDoesNotThrow(() -> format.processURL(url, UTF8_ENCODING, context));
        assertTrue(context.getRoutes().isEmpty());
    }

    @Test
    public void testCreateURL() {
        List<Wgs84Position> positions = new ArrayList<>();
        positions.add(asWgs84Position(10.02571156, 53.57497745));
        positions.add(asWgs84Position(10.20026067, 53.57662034));
        positions.add(asWgs84Position(10.35735078, 53.59171021));
        positions.add(asWgs84Position(10.45696089, 53.64781001));
        String expected = "https://kurviger.com/?point=53.574977,10.025711&point=53.576620,10.200260&point=53.591710,10.357350&point=53.647810,10.456960";
        String actual = format.createURL(positions, 0, positions.size());
        assertEquals(expected, actual);
    }

    @Test
    public void testCreateURLRoundTrip() {
        List<Wgs84Position> positions = new ArrayList<>();
        positions.add(asWgs84Position(10.025711, 53.574977));
        positions.add(asWgs84Position(10.200260, 53.576620));
        String written = format.createURL(positions, 0, positions.size());

        String url = format.findURL(written);
        assertNotNull(url);
        Map<String, List<String>> parameters = format.parseURLParameters(url, UTF8_ENCODING);
        List<Wgs84Position> read = format.parsePositions(parameters);

        assertEquals(2, read.size());
        assertDoubleEquals(53.574977, read.get(0).getLatitude());
        assertDoubleEquals(10.025711, read.get(0).getLongitude());
        assertDoubleEquals(53.576620, read.get(1).getLatitude());
        assertDoubleEquals(10.200260, read.get(1).getLongitude());
    }
}
