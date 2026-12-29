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
package slash.navigation.converter.gui.actions;

import org.junit.jupiter.api.Test;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.impl.MBTilesFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.MapsforgeMapSet;

import java.io.File;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static slash.navigation.converter.gui.actions.ShowWithCurrentMapAction.combine;
import static slash.navigation.converter.gui.actions.ShowWithCurrentMapAction.getAddedMaps;

public class ShowWithCurrentMapActionTest {
    private final MapsforgeFileMap austria = map("mapsforge5", "austria.map");
    private final MapsforgeFileMap germany = map("mapsforge5", "germany.map");
    private final MapsforgeFileMap france = map("mapsforge5", "france.map");
    private final MapsforgeFileMap alps = map("openandromaps", "alps.map");

    private static MapsforgeFileMap map(String provider, String name) {
        String description = provider != null ? provider + "/" + name : name;
        return new MapsforgeFileMap(description, "file:/" + description, new File(description), provider, null);
    }

    @Test
    public void addsNewMapsToASingleMap() {
        List<MapsforgeFileMap> added = getAddedMaps(germany, List.of(germany), List.of(austria, france, germany));
        assertEquals(List.of(austria, france), added);
        assertEquals(List.of(austria, france, germany), combine(germany, added).getMaps());
    }

    @Test
    public void addsNewMapsToAMapSet() {
        LocalMap displayed = MapsforgeMapSet.of(List.of(austria, germany));
        List<MapsforgeFileMap> added = getAddedMaps(displayed, List.of(austria, germany), List.of(austria, france, germany));
        assertEquals(List.of(austria, france, germany), combine(displayed, added).getMaps());
    }

    @Test
    public void addsMapsWhoseFileHasChanged() {
        MapsforgeFileMap update = map("mapsforge5", "austria.map");
        assertEquals(List.of(update), getAddedMaps(germany, List.of(austria, germany), List.of(update, germany)));
    }

    @Test
    public void ignoresMapsThatAreDisplayedAlready() {
        MapsforgeFileMap update = map("mapsforge5", "germany.map");
        List<MapsforgeFileMap> added = getAddedMaps(germany, List.of(austria, germany), List.of(austria, update));
        assertEquals(List.of(), added);
        assertNull(combine(germany, added));
    }

    @Test
    public void ignoresMapsOfOtherProvidersAndTypes() {
        LocalMap tiles = new MBTilesFileMap("mapsforge5/tiles.mbtiles", "file:/tiles.mbtiles", new File("tiles.mbtiles"), "mapsforge5", null);
        assertEquals(List.of(france), getAddedMaps(germany, List.of(germany), List.of(alps, france, germany, tiles)));
    }

    @Test
    public void addsNothingIfNoOfflineMapIsDisplayed() {
        LocalMap tiles = new MBTilesFileMap("mapsforge5/tiles.mbtiles", "file:/tiles.mbtiles", new File("tiles.mbtiles"), "mapsforge5", null);
        assertEquals(List.of(), getAddedMaps(null, List.of(), List.of(austria)));
        assertEquals(List.of(), getAddedMaps(tiles, List.of(tiles), List.of(austria, tiles)));
    }

    @Test
    public void doesNotCombineMapsWithoutFolder() {
        MapsforgeFileMap first = map(null, "first.map");
        MapsforgeFileMap second = map(null, "second.map");
        assertNull(combine(first, getAddedMaps(first, List.of(first), List.of(first, second))));
    }

    @Test
    public void doesNotCombineMoreMapsThanPossible() {
        List<MapsforgeFileMap> maps = IntStream.range(0, 16).mapToObj(i -> map("mapsforge5", "map" + i + ".map")).toList();
        assertEquals(16, combine(maps.get(0), maps.subList(1, 16)).getMaps().size());
        assertNull(combine(germany, maps));
    }
}
