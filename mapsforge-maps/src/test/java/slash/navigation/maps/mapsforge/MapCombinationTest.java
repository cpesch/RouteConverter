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
package slash.navigation.maps.mapsforge;

import org.junit.jupiter.api.Test;
import slash.navigation.maps.mapsforge.impl.MBTilesFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;

import java.io.File;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static slash.navigation.maps.mapsforge.MapCombination.*;

public class MapCombinationTest {
    private static LocalMap map(String description) {
        int index = description.indexOf('/');
        return new MapsforgeFileMap(description, "file:/" + description, new File(description),
                index != -1 ? description.substring(0, index) : description, null);
    }

    private static List<LocalMap> maps(int count) {
        return IntStream.range(0, count).mapToObj(i -> map("mapsforge5/europe/" + i + ".map")).toList();
    }

    @Test
    public void combinesMapsOfOneProvider() {
        assertEquals(POSSIBLE, MapCombination.of(List.of(map("mapsforge5/europe/austria.map"), map("mapsforge5/africa/egypt.map"))));
    }

    @Test
    public void everySingleMapIsPossible() {
        assertEquals(POSSIBLE, MapCombination.of(List.of()));
        assertEquals(POSSIBLE, MapCombination.of(List.of(map("austria.map"))));
        assertEquals(POSSIBLE, MapCombination.of(List.of(mbtiles())));
    }

    private static LocalMap mbtiles() {
        return new MBTilesFileMap("mapsforge5/b.mbtiles", "file:/b.mbtiles", new File("b.mbtiles"), "mapsforge5", null);
    }

    @Test
    public void refusesOtherTypes() {
        assertEquals(OTHER_TYPE, MapCombination.of(List.of(map("mapsforge5/a.map"), mbtiles())));
    }

    @Test
    public void refusesMapsWithoutFolder() {
        assertEquals(NO_FOLDER, MapCombination.of(List.of(map("austria.map"), map("germany.map"))));
        assertEquals(NO_FOLDER, MapCombination.of(List.of(map("mapsforge5/austria.map"), map("germany.map"))));
    }

    @Test
    public void refusesDifferentProviders() {
        assertEquals(DIFFERENT_FOLDERS, MapCombination.of(List.of(map("mapsforge5/austria.map"), map("openandromaps/alps.map"))));
    }

    @Test
    public void limitsTheNumberOfMaps() {
        assertEquals(POSSIBLE, MapCombination.of(maps(MAXIMUM_MAPS)));
        assertEquals(TOO_MANY, MapCombination.of(maps(MAXIMUM_MAPS + 1)));
    }
}
