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

import javax.swing.*;

/**
 * Decides which notification to show. A newer notification replaces an older one, but an important one stays
 * until it times out or is clicked; the newest of the others is shown afterwards.
 *
 * @author Christian Pesch
 */

class NotificationQueue {
    static final int DISPLAY_TIMEOUT = 2 * 1000;
    // long enough to read the message and click it
    static final int IMPORTANT_DISPLAY_TIMEOUT = 10 * 1000;

    /**
     * @param displayTimeout how long to show the notification in milliseconds
     */
    record Notification(String message, Action action, boolean important, int displayTimeout) {
        Notification(String message, Action action, boolean important) {
            this(message, action, important, important ? IMPORTANT_DISPLAY_TIMEOUT : DISPLAY_TIMEOUT);
        }
    }

    private Notification next;
    private Notification nextImportant;
    private Notification shown;
    private long hideAt;

    synchronized void add(Notification notification) {
        if (notification.important())
            nextImportant = notification;
        else
            next = notification;
    }

    /**
     * @param now the current time in milliseconds
     * @return the notification to show now, or null for none
     */
    synchronized Notification update(long now) {
        if (nextImportant != null) {
            show(nextImportant, now);
            nextImportant = null;
        } else if (next != null && (shown == null || !shown.important() || now > hideAt)) {
            show(next, now);
            next = null;
        } else if (now > hideAt)
            shown = null;
        return shown;
    }

    private void show(Notification notification, long now) {
        this.shown = notification;
        this.hideAt = now + notification.displayTimeout();
    }

    /**
     * @return the action of the notification that is shown, or null; an important one has served its purpose
     */
    synchronized Action click() {
        if (shown == null)
            return null;
        if (shown.important())
            hideAt = 0;
        return shown.action();
    }
}
