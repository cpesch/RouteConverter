/*
    This file is part of BaseRouteConverter.

    BaseRouteConverter is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    BaseRouteConverter is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with BaseRouteConverter; if not, write to the Free Software
    Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA  02110-1301  USA

    Copyright (C) 2007 Christian Pesch. All Rights Reserved.
*/
package slash.navigation.converter.gui.dialogs;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.converter.gui.dialogs.OptionsDialog.isApiKeyTestResultStale;

public class OptionsDialogTest {
    @Test
    public void testResultIsNotStaleWhenKeyFieldIsUnchanged() {
        assertFalse(isApiKeyTestResultStale("k", "k"));
    }

    @Test
    public void testResultIsStaleWhenKeyFieldHasBeenEdited() {
        assertTrue(isApiKeyTestResultStale("k", "k2"));
    }

    @Test
    public void testResultIsStaleWhenKeyFieldHasBeenCleared() {
        assertTrue(isApiKeyTestResultStale("k", null));
    }
}
