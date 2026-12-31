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

package slash.navigation.fit;

import com.garmin.fit.GpsMetadataMesg;
import org.junit.jupiter.api.Test;
import slash.navigation.base.Wgs84Position;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.common.TestCase.runInLocale;

public class MesgParserTest {
    private GpsMetadataMesg createGpsMetadataMesg() {
        GpsMetadataMesg mesg = new GpsMetadataMesg();
        mesg.setPositionLat(1);
        mesg.setPositionLong(2);
        return mesg;
    }

    @Test
    public void descriptionsUseLatinDigitsInEveryLocale() throws Throwable {
        // String.format("%s %d", ...) writes Arabic-Indic digits here
        runInLocale(Locale.forLanguageTag("ar-EG"), () -> {
            MesgParser parser = new MesgParser();
            parser.onMesg(createGpsMetadataMesg());
            parser.onMesg(createGpsMetadataMesg());

            List<Wgs84Position> positions = parser.getPositions();
            assertEquals(2, positions.size());
            String first = positions.get(0).getDescription();
            String second = positions.get(1).getDescription();
            assertTrue(first.endsWith(" 1"), first);
            assertTrue(second.endsWith(" 2"), second);
        });
    }
}
