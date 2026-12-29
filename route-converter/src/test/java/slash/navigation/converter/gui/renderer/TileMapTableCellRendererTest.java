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
package slash.navigation.converter.gui.renderer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import slash.navigation.converter.gui.BaseRouteConverter;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.maps.tileserver.ApiKeyResolver.KeyState;

import javax.swing.*;
import java.util.ListResourceBundle;
import java.util.ResourceBundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mockStatic;
import static slash.navigation.maps.mapsforge.models.TileMapTableModel.DESCRIPTION_COLUMN;
import static slash.navigation.maps.tileserver.ApiKeyResolver.KeyState.MISSING;
import static slash.navigation.maps.tileserver.ApiKeyResolver.KeyState.NOT_KEYED;
import static slash.navigation.maps.tileserver.ApiKeyResolver.KeyState.PRESENT;
import static slash.navigation.maps.tileserver.ApiKeyResolver.KeyState.WATERMARK;

public class TileMapTableCellRendererTest {
    private static final ResourceBundle BUNDLE = new ListResourceBundle() {
        protected Object[][] getContents() {
            return new Object[][]{
                    {"needs-key", "needs key"},
                    {"watermark", "watermark"},
            };
        }
    };

    private final TileMapTableCellRenderer renderer = new TileMapTableCellRenderer(map -> false);
    private final JTable table = new JTable();
    private MockedStatic<BaseRouteConverter> mockedBaseRouteConverter;

    @BeforeEach
    public void setUp() {
        mockedBaseRouteConverter = mockStatic(BaseRouteConverter.class);
        mockedBaseRouteConverter.when(BaseRouteConverter::getBundle).thenReturn(BUNDLE);
    }

    @AfterEach
    public void tearDown() {
        mockedBaseRouteConverter.close();
    }

    private String descriptionFor(KeyState keyState) {
        TileDownloadMap map = new TileDownloadMap("OpenTopoMap", "https://opentopomap.org", true, null, null) {
            public KeyState getKeyState() {
                return keyState;
            }
        };
        JLabel label = (JLabel) renderer.getTableCellRendererComponent(table, map, false, false, 0, DESCRIPTION_COLUMN);
        return label.getText();
    }

    @Test
    public void notKeyedHasNoSuffix() {
        assertEquals("OpenTopoMap", descriptionFor(NOT_KEYED));
    }

    @Test
    public void presentHasNoSuffix() {
        assertEquals("OpenTopoMap", descriptionFor(PRESENT));
    }

    @Test
    public void missingAppendsNeedsKey() {
        assertEquals("OpenTopoMap (needs key)", descriptionFor(MISSING));
    }

    @Test
    public void watermarkAppendsWatermark() {
        assertEquals("OpenTopoMap (watermark)", descriptionFor(WATERMARK));
    }
}
