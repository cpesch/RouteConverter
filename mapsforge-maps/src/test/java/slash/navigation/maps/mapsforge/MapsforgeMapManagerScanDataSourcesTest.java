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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.navigation.datasources.DataSourceManager;
import slash.navigation.datasources.Downloadable;
import slash.navigation.datasources.helpers.DataSourceService;
import slash.navigation.download.Checksum;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.tileserver.TileServerMapManager;

import java.io.ByteArrayInputStream;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The first scan after the start reads the catalog of the last session, the second one the catalog
 * that was updated in the meantime.
 */
public class MapsforgeMapManagerScanDataSourcesTest {
    private static final long OLD_SIZE = 8604287L, NEW_SIZE = 8737112L;
    private final DataSourceManager dataSourceManager = mock(DataSourceManager.class);
    private MapsforgeMapManager mapManager;

    @BeforeEach
    public void setUp() {
        TileServerMapManager tileServerMapManager = mock(TileServerMapManager.class);
        when(tileServerMapManager.getAvailableMapsModel()).thenReturn(new ItemTableModel<>(1));
        when(tileServerMapManager.getAvailableVectorMapsModel()).thenReturn(new ItemTableModel<>(1));
        mapManager = new MapsforgeMapManager(dataSourceManager, tileServerMapManager);
    }

    @AfterEach
    public void tearDown() {
        if (mapManager != null)
            mapManager.dispose();
    }

    private void scan(long... sizes) throws Exception {
        StringBuilder checksums = new StringBuilder();
        for (long size : sizes)
            checksums.append("<checksum lastModified=\"2026-12-02T00:06:50Z\" contentLength=\"").append(size).append("\"/>");
        String xml = "<catalog xmlns=\"http://api.routeconverter.com/v1/schemas/datasource-catalog\">" +
                "<datasource id=\"test\" name=\"Test\" baseUrl=\"https://example.com/\" directory=\"maps/test\" action=\"Extract\">" +
                "<map uri=\"Ruegen.zip\">" + checksums +
                "<fragment key=\"Ruegen.map\">" + checksums + "</fragment></map>" +
                "<theme uri=\"Theme.zip\">" + checksums + "</theme>" +
                "</datasource></catalog>";
        DataSourceService dataSourceService = new DataSourceService();
        dataSourceService.load(new ByteArrayInputStream(xml.getBytes(UTF_8)));
        when(dataSourceManager.getDataSourceService()).thenReturn(dataSourceService);
        mapManager.scanDataSources();
    }

    private static List<Long> sizes(List<Checksum> checksums) {
        return checksums.stream().map(Checksum::getContentLength).toList();
    }

    @Test
    public void testScanOfAnUpdatedCatalogRefreshesTheChecksums() throws Exception {
        scan(OLD_SIZE);
        scan(NEW_SIZE, OLD_SIZE);

        assertEquals(1, mapManager.getDownloadableMapsModel().getRowCount());
        Downloadable map = mapManager.getDownloadableMapsModel().getItem(0).getDownloadable();
        assertEquals(List.of(NEW_SIZE, OLD_SIZE), sizes(map.getChecksums()));
        assertEquals(List.of(NEW_SIZE, OLD_SIZE), sizes(map.getFragments().get(0).getChecksums()));

        assertEquals(1, mapManager.getDownloadableThemesModel().getRowCount());
        Downloadable theme = mapManager.getDownloadableThemesModel().getItem(0).getDownloadable();
        assertEquals(List.of(NEW_SIZE, OLD_SIZE), sizes(theme.getChecksums()));
    }
}
