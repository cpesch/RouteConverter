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
package slash.navigation.datasources;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.navigation.datasources.helpers.DataSourceService;
import slash.navigation.download.FileAndChecksum;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static slash.navigation.datasources.DataSourceManager.asFragments;
import static slash.navigation.datasources.DataSourceManager.extractDirectory;
import static slash.navigation.datasources.DataSourceManager.queueFragments;
import static slash.navigation.datasources.DataSourceManager.queueTarget;
import static slash.navigation.download.Action.Copy;
import static slash.navigation.download.Action.Extract;
import static slash.navigation.download.Action.Flatten;

/**
 * Where the fragments of an Extract download are expected on disk. The queue rebuilt from the
 * catalog at startup must expect them where the first download extracted them, under the data
 * source directory, not its parent (otherwise every extracted theme shows "Outdated").
 */
public class DataSourceManagerFragmentsTest {
    private static final String CATALOG = """
            <?xml version="1.0" encoding="UTF-8"?>
            <catalog xmlns="http://api.routeconverter.com/v1/schemas/datasource-catalog">
                <datasource id="routeconverter-themes" name="RouteConverter Themes"
                            baseUrl="https://static.routeconverter.com/themes/" directory="themes/routeconverter" action="Extract">
                    <theme uri="TOTM_2026_01_10.zip">
                        <checksum contentLength="274627" lastModified="2026-01-10T05:38:58Z" sha1="50B6B35D085BFCECC290EC3BF635FCD68237BE21"/>
                        <fragment key="TOTM/Totm.xml">
                            <checksum contentLength="197982" lastModified="2026-01-10T05:38:58Z" sha1="A"/>
                        </fragment>
                        <fragment key="TOTM/symbols/s_zoo.svg">
                            <checksum contentLength="1398" lastModified="2026-01-10T05:38:58Z" sha1="B"/>
                        </fragment>
                    </theme>
                </datasource>
                <datasource id="openandromaps" name="OpenAndroMaps"
                            baseUrl="https://ftp.gwdg.de/pub/misc/openstreetmap/openandromaps/mapsV5/" directory="maps/openandromaps5" action="Extract">
                    <map uri="europe/Germany.zip">
                        <checksum contentLength="1" lastModified="2026-01-10T05:38:58Z" sha1="C"/>
                        <fragment key="Germany_oam.osm.map">
                            <checksum contentLength="1" lastModified="2026-01-10T05:38:58Z" sha1="D"/>
                        </fragment>
                    </map>
                </datasource>
                <datasource id="srtm1" name="NASA SRTM 1"
                            baseUrl="https://static.routeconverter.com/srtm/version2_1/SRTM1/" directory="srtm1" action="Flatten">
                    <file uri="Region_04/N33W118.hgt.zip">
                        <checksum contentLength="1" lastModified="2026-01-10T05:38:58Z" sha1="E"/>
                        <fragment key="N33W118.hgt">
                            <checksum contentLength="1" lastModified="2026-01-10T05:38:58Z" sha1="F"/>
                        </fragment>
                    </file>
                </datasource>
            </catalog>
            """;

    private final DataSourceService service = new DataSourceService();
    private final File root = new File("root");

    @BeforeEach
    public void setUp() throws Exception {
        service.load(new ByteArrayInputStream(CATALOG.getBytes(UTF_8)));
    }

    private List<FileAndChecksum> fragmentsFor(String url, String directory) {
        Downloadable downloadable = service.getDownloadable(url);
        return asFragments(extractDirectory(new File(root, directory), downloadable.getUri()), downloadable.getFragments());
    }

    @Test
    public void themeFragmentsLiveUnderTheDataSourceDirectory() {
        List<FileAndChecksum> fragments = fragmentsFor("https://static.routeconverter.com/themes/TOTM_2026_01_10.zip",
                "themes/routeconverter");
        assertEquals(2, fragments.size());
        assertEquals(new File(root, "themes/routeconverter/TOTM/Totm.xml"), fragments.get(0).getFile());
        assertEquals(new File(root, "themes/routeconverter/TOTM/symbols/s_zoo.svg"), fragments.get(1).getFile());
    }

    @Test
    public void uriDirectoryIsPartOfTheExtractDirectory() {
        assertEquals(new File(root, "maps/openandromaps5/europe"),
                extractDirectory(new File(root, "maps/openandromaps5"), "europe/Germany.zip"));
        List<FileAndChecksum> fragments = fragmentsFor(
                "https://ftp.gwdg.de/pub/misc/openstreetmap/openandromaps/mapsV5/europe/Germany.zip", "maps/openandromaps5");
        assertEquals(new File(root, "maps/openandromaps5/europe/Germany_oam.osm.map"), fragments.get(0).getFile());
    }

    @Test
    public void queueRebuiltFromTheCatalogExpectsExtractFragmentsUnderTheDataSourceDirectory() {
        // the regression: these were expected under root/themes/TOTM/..., one directory too high
        Downloadable downloadable = service.getDownloadable("https://static.routeconverter.com/themes/TOTM_2026_01_10.zip");
        File directory = new File(root, "themes/routeconverter");
        assertEquals(directory, queueTarget(Extract, directory, downloadable.getUri()));
        List<FileAndChecksum> fragments = queueFragments(Extract, directory, downloadable);
        assertEquals(new File(root, "themes/routeconverter/TOTM/Totm.xml"), fragments.get(0).getFile());
        assertEquals(new File(root, "themes/routeconverter/TOTM/symbols/s_zoo.svg"), fragments.get(1).getFile());
    }

    @Test
    public void queueRebuiltFromTheCatalogMatchesTheFirstDownloadForUriDirectories() {
        Downloadable downloadable = service.getDownloadable(
                "https://ftp.gwdg.de/pub/misc/openstreetmap/openandromaps/mapsV5/europe/Germany.zip");
        File directory = new File(root, "maps/openandromaps5");
        assertEquals(new File(root, "maps/openandromaps5/europe"), queueTarget(Extract, directory, downloadable.getUri()));
        assertEquals(new File(root, "maps/openandromaps5/europe/Germany_oam.osm.map"),
                queueFragments(Extract, directory, downloadable).get(0).getFile());
    }

    @Test
    public void copyKeepsItsTarget() {
        Downloadable downloadable = service.getDownloadable("https://static.routeconverter.com/themes/TOTM_2026_01_10.zip");
        File directory = new File(root, "dir");
        assertEquals(new File(root, "dir/TOTM_2026_01_10.zip"), queueTarget(Copy, directory, downloadable.getUri()));
    }

    @Test
    public void flattenIgnoresTheUriDirectory() {
        // elevation tiles are read from the data source directory itself, there is no Region_04 below it
        Downloadable downloadable = service.getDownloadable(
                "https://static.routeconverter.com/srtm/version2_1/SRTM1/Region_04/N33W118.hgt.zip");
        File directory = new File(root, "srtm1");
        assertEquals(directory, queueTarget(Flatten, directory, downloadable.getUri()));
        assertEquals(new File(root, "srtm1/N33W118.hgt"), queueFragments(Flatten, directory, downloadable).get(0).getFile());
    }

    @Test
    public void uriWithoutDirectoryExtractsIntoTheDataSourceDirectory() {
        assertEquals(new File(root, "themes/routeconverter"),
                extractDirectory(new File(root, "themes/routeconverter"), "TOTM_2026_01_10.zip"));
    }
}
