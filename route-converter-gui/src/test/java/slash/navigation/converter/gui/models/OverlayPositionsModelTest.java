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

package slash.navigation.converter.gui.models;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import slash.navigation.base.BaseRoute;
import slash.navigation.base.Wgs84Position;
import slash.navigation.gui.helpers.ImageHelper;

import javax.imageio.IIOException;
import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;
import static slash.navigation.base.RouteCharacteristics.Waypoints;
import static slash.navigation.converter.gui.models.PositionColumns.DESCRIPTION_COLUMN_INDEX;
import static slash.navigation.converter.gui.models.PositionColumns.PHOTO_COLUMN_INDEX;
import static slash.navigation.converter.gui.models.PositionColumns.TIME_COLUMN_INDEX;
import static slash.navigation.gui.helpers.ImageHelper.resize;

public class OverlayPositionsModelTest {
    private final PositionsModel delegate = mock(PositionsModel.class);
    private final BaseRoute route = mock(BaseRoute.class);
    private final OverlayPositionsModel sut = new OverlayPositionsModel(delegate);

    @Test
    public void isCellEditableIsFalseForTimeColumnOfARoute() {
        when(delegate.getRoute()).thenReturn(route);
        when(route.getCharacteristics()).thenReturn(Route);

        assertFalse(sut.isCellEditable(0, TIME_COLUMN_INDEX));
    }

    @Test
    public void isCellEditableIsDelegatedForTimeColumnOfATrack() {
        when(delegate.getRoute()).thenReturn(route);
        when(route.getCharacteristics()).thenReturn(Track);
        when(delegate.isCellEditable(0, TIME_COLUMN_INDEX)).thenReturn(true);

        assertTrue(sut.isCellEditable(0, TIME_COLUMN_INDEX));
    }

    @Test
    public void isCellEditableIsDelegatedForTimeColumnOfWaypoints() {
        when(delegate.getRoute()).thenReturn(route);
        when(route.getCharacteristics()).thenReturn(Waypoints);
        when(delegate.isCellEditable(0, TIME_COLUMN_INDEX)).thenReturn(true);

        assertTrue(sut.isCellEditable(0, TIME_COLUMN_INDEX));
    }

    @Test
    public void isCellEditableIsDelegatedForOtherColumnsOfARoute() {
        when(delegate.getRoute()).thenReturn(route);
        when(route.getCharacteristics()).thenReturn(Route);
        when(delegate.isCellEditable(0, DESCRIPTION_COLUMN_INDEX)).thenReturn(true);

        assertTrue(sut.isCellEditable(0, DESCRIPTION_COLUMN_INDEX));
    }

    @Test
    public void photoThatFailsToLinkShowsNoThumbnailAndIsReadOnce(@TempDir File tempDir) throws IOException {
        assertPhotoThatFailsToDecodeShowsNoThumbnailAndIsReadOnce(tempDir, new UnsatisfiedLinkError("no lcms"));
    }

    @Test
    public void photoThatFailsToDecodeShowsNoThumbnailAndIsReadOnce(@TempDir File tempDir) throws IOException {
        assertPhotoThatFailsToDecodeShowsNoThumbnailAndIsReadOnce(tempDir,
                new IllegalArgumentException(new IIOException("No image data present to read")));
    }

    private void assertPhotoThatFailsToDecodeShowsNoThumbnailAndIsReadOnce(File tempDir, Throwable toThrow) throws IOException {
        File photo = new File(tempDir, "photo.jpg");
        assertTrue(photo.createNewFile());

        Wgs84Position position = mock(Wgs84Position.class);
        when(position.getOrigin(File.class)).thenReturn(photo);
        when(delegate.getPosition(0)).thenReturn(position);

        try (MockedStatic<ImageHelper> mocked = mockStatic(ImageHelper.class)) {
            mocked.when(() -> resize(any(File.class), anyInt())).thenThrow(toThrow);

            assertNull(sut.getValueAt(0, PHOTO_COLUMN_INDEX));
            assertNull(sut.getValueAt(0, PHOTO_COLUMN_INDEX));

            mocked.verify(() -> resize(any(File.class), anyInt()));
        }
    }
}

