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
package slash.navigation.gui.notifications;

import org.junit.jupiter.api.Test;
import slash.navigation.gui.notifications.NotificationQueue.Notification;

import javax.swing.*;
import java.awt.event.ActionEvent;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static slash.navigation.gui.notifications.NotificationQueue.DISPLAY_TIMEOUT;
import static slash.navigation.gui.notifications.NotificationQueue.IMPORTANT_DISPLAY_TIMEOUT;

public class NotificationQueueTest {
    private static final long NOW = 1000000;
    private final NotificationQueue queue = new NotificationQueue();

    private static Notification notification(String message, boolean important) {
        return new Notification(message, new AbstractAction() {
            public void actionPerformed(ActionEvent e) {
            }
        }, important);
    }

    @Test
    public void testNothingToShow() {
        assertNull(queue.update(NOW));
        assertNull(queue.click());
    }

    @Test
    public void testNewerNotificationReplacesOlder() {
        Notification first = notification("first", false);
        Notification second = notification("second", false);
        queue.add(first);
        assertSame(first, queue.update(NOW));
        queue.add(second);
        assertSame(second, queue.update(NOW + 1));
        assertSame(second, queue.update(NOW + 1 + DISPLAY_TIMEOUT));
        assertNull(queue.update(NOW + 2 + DISPLAY_TIMEOUT));
    }

    @Test
    public void testImportantNotificationIsNotReplaced() {
        Notification important = notification("important", true);
        Notification progress = notification("progress", false);
        queue.add(important);
        queue.add(notification("older progress", false));
        assertSame(important, queue.update(NOW));
        queue.add(progress);
        assertSame(important, queue.update(NOW + IMPORTANT_DISPLAY_TIMEOUT));
        assertSame(progress, queue.update(NOW + 1 + IMPORTANT_DISPLAY_TIMEOUT));
        assertNull(queue.update(NOW + 2 + IMPORTANT_DISPLAY_TIMEOUT + DISPLAY_TIMEOUT));
    }

    @Test
    public void testNotificationWithItsOwnTimeout() {
        Notification offer = new Notification("offer", null, true, 3 * IMPORTANT_DISPLAY_TIMEOUT);
        queue.add(offer);
        assertSame(offer, queue.update(NOW));
        assertSame(offer, queue.update(NOW + 3 * IMPORTANT_DISPLAY_TIMEOUT));
        assertNull(queue.update(NOW + 1 + 3 * IMPORTANT_DISPLAY_TIMEOUT));
    }

    @Test
    public void testClickReturnsActionOfTheShownNotification() {
        Notification important = notification("important", true);
        queue.add(important);
        queue.update(NOW);
        queue.add(notification("progress", false));
        assertSame(important.action(), queue.click());
    }

    @Test
    public void testClickHidesImportantNotification() {
        queue.add(notification("important", true));
        queue.update(NOW);
        queue.click();
        assertNull(queue.update(NOW + 1));
    }
}
