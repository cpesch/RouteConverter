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
package slash.navigation.converter.gui.helpers;

import org.junit.jupiter.api.Test;
import slash.navigation.common.NavigationPosition;
import slash.navigation.converter.gui.models.PositionsModel;
import slash.navigation.photo.PhotoPosition;

import javax.swing.*;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static javax.swing.event.TableModelEvent.ALL_COLUMNS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static slash.navigation.converter.gui.helpers.GeoTagger.notifyPositionUpdatedOnEventDispatchThread;
import static slash.navigation.converter.gui.helpers.TagStrategy.Create_Tagged_Photo_In_Subdirectory;

public class GeoTaggerTest {
    @Test
    public void notifiesOnEventDispatchThreadForKnownPosition() throws Exception {
        NavigationPosition position = mock(NavigationPosition.class);
        PositionsModel positionsModel = mock(PositionsModel.class);
        when(positionsModel.getIndex(position)).thenReturn(3);

        AtomicBoolean firedOnEventDispatchThread = new AtomicBoolean(false);
        AtomicInteger firedFirstIndex = new AtomicInteger(-1);
        AtomicInteger firedLastIndex = new AtomicInteger(-1);
        CountDownLatch fired = new CountDownLatch(1);

        org.mockito.Mockito.doAnswer(invocation -> {
            firedOnEventDispatchThread.set(SwingUtilities.isEventDispatchThread());
            firedFirstIndex.set(invocation.getArgument(0));
            firedLastIndex.set(invocation.getArgument(1));
            fired.countDown();
            return null;
        }).when(positionsModel).fireTableRowsUpdated(anyInt(), anyInt(), org.mockito.ArgumentMatchers.eq(ALL_COLUMNS));

        // called off the EDT, like from the GeoTagger background executor
        notifyPositionUpdatedOnEventDispatchThread(positionsModel, position);

        assertTrue(fired.await(5, TimeUnit.SECONDS), "fireTableRowsUpdated was not invoked");
        assertTrue(firedOnEventDispatchThread.get(), "update was not fired on the EDT");
        assertEquals(3, firedFirstIndex.get());
        assertEquals(3, firedLastIndex.get());
    }

    @Test
    public void doesNotNotifyForUnknownPosition() {
        NavigationPosition position = mock(NavigationPosition.class);
        PositionsModel positionsModel = mock(PositionsModel.class);
        when(positionsModel.getIndex(position)).thenReturn(-1);

        notifyPositionUpdatedOnEventDispatchThread(positionsModel, position);

        org.mockito.Mockito.verify(positionsModel, org.mockito.Mockito.never())
                .fireTableRowsUpdated(anyInt(), anyInt(), anyInt());
    }

    @Test
    public void updateMetaDataThrowsForPhotoWithoutOrigin() {
        // a photo read from an archive (e.g. a ZIP or KMZ) has no file of its own
        PhotoPosition position = new PhotoPosition(1.0, 2.0, null, null, null, "photo.jpg", null,
                null, null, null, null, null, null, null, null, null, null);
        NavigationPosition closestPositionForTagging = mock(NavigationPosition.class);
        GeoTagger geoTagger = new GeoTagger(null, null, null);

        IOException exception = assertThrows(IOException.class, () ->
                geoTagger.updateMetaData(position, closestPositionForTagging, Create_Tagged_Photo_In_Subdirectory));

        assertEquals("No file for photo photo.jpg", exception.getMessage());
    }
}
