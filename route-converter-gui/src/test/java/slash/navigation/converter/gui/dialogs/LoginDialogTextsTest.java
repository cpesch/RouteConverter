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

import java.util.ResourceBundle;

import static java.util.Locale.GERMANY;
import static java.util.Locale.US;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.converter.gui.helpers.ExternalPrograms.PASSWORD_RESET_URL;

/**
 * Checks the "Forgot password?" texts in the login dialog's resource bundles
 * without creating the dialog itself, which needs a display.
 *
 * @author Christian Pesch
 */
public class LoginDialogTextsTest {
    private static final String BUNDLE_NAME = "slash/navigation/converter/gui/RouteConverter";

    @Test
    public void forgotPasswordKeyExistsInEnglishAndGerman() {
        ResourceBundle english = ResourceBundle.getBundle(BUNDLE_NAME, US);
        ResourceBundle german = ResourceBundle.getBundle(BUNDLE_NAME, GERMANY);

        assertFalse(english.getString("forgot-password").isEmpty());
        assertFalse(german.getString("forgot-password").isEmpty());
    }

    @Test
    public void forgotPasswordLinkPointsToPasswordResetUrl() {
        ResourceBundle english = ResourceBundle.getBundle(BUNDLE_NAME, US);
        ResourceBundle german = ResourceBundle.getBundle(BUNDLE_NAME, GERMANY);

        assertTrue(english.getString("forgot-password").contains(PASSWORD_RESET_URL));
        assertTrue(german.getString("forgot-password").contains(PASSWORD_RESET_URL));
    }

    @Test
    public void loginFailureMentionsForgotPasswordLink() {
        ResourceBundle english = ResourceBundle.getBundle(BUNDLE_NAME, US);
        ResourceBundle german = ResourceBundle.getBundle(BUNDLE_NAME, GERMANY);

        String englishLoginFailure = english.getString("login-failure");
        assertTrue(englishLoginFailure.startsWith("<html>"));
        assertTrue(englishLoginFailure.contains("Forgot your password?"));

        String germanLoginFailure = german.getString("login-failure");
        assertTrue(germanLoginFailure.startsWith("<html>"));
        assertTrue(germanLoginFailure.contains("Passwort vergessen?"));
    }
}
