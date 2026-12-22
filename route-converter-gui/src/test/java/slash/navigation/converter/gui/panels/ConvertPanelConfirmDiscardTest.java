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

package slash.navigation.converter.gui.panels;

import org.junit.jupiter.api.Test;

import static javax.swing.JOptionPane.CANCEL_OPTION;
import static javax.swing.JOptionPane.CLOSED_OPTION;
import static javax.swing.JOptionPane.NO_OPTION;
import static javax.swing.JOptionPane.YES_OPTION;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.converter.gui.panels.ConvertPanel.shouldDiscard;

/**
 * Locks the headline fix of PR #513: a "Yes" answer to the unsaved-changes question, followed by a
 * cancelled or failed Save (As), must keep the position lists instead of discarding them. The decision
 * is extracted out of {@link ConvertPanel#confirmDiscard()} into the pure, static
 * {@link ConvertPanel#shouldDiscard} so it can be tested without constructing a whole {@link ConvertPanel},
 * which requires a fully wired {@code BaseRouteConverter} application context.
 */
public class ConvertPanelConfirmDiscardTest {

    @Test
    public void yesFollowedBySuccessfulSaveDiscards() {
        // the save cleared the "modified" flag: safe to discard
        assertTrue(shouldDiscard(YES_OPTION, false));
    }

    @Test
    public void yesFollowedByCancelledOrFailedSaveKeepsThePositionLists() {
        // Save As was cancelled, or saving failed: still modified, so do not discard
        assertFalse(shouldDiscard(YES_OPTION, true));
    }

    @Test
    public void noDiscardsWithoutSaving() {
        assertTrue(shouldDiscard(NO_OPTION, true));
        assertTrue(shouldDiscard(NO_OPTION, false));
    }

    @Test
    public void cancelOrClosedDialogKeepsThePositionLists() {
        assertFalse(shouldDiscard(CANCEL_OPTION, true));
        assertFalse(shouldDiscard(CLOSED_OPTION, true));
    }
}
