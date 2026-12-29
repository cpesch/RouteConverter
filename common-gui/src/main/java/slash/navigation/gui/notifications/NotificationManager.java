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

import slash.navigation.gui.Application;
import slash.navigation.gui.notifications.NotificationQueue.Notification;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import static java.lang.System.currentTimeMillis;
import static java.lang.Thread.sleep;
import static javax.swing.BorderFactory.createEtchedBorder;
import static slash.common.helpers.ThreadHelper.invokeInAwtEventQueue;
import static slash.common.helpers.ThreadHelper.safeJoin;
import static slash.navigation.gui.helpers.WindowHelper.getFrame;

/**
 * Manages the notifications of an {@link Application}.
 *
 * @author Christian Pesch
 */

public class NotificationManager {
    private final JWindow window;
    private final JLabel label = new JLabel();

    private static final Object notificationMutex = new Object();
    private boolean running = true;
    private final NotificationQueue queue = new NotificationQueue();
    private Thread notificationUpdater;

    public NotificationManager() {
        label.setForeground(new Color(238, 238, 238));
        label.setFont(label.getFont().deriveFont(13f));
        label.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                Action action = queue.click();
                if (action != null)
                    action.actionPerformed(new ActionEvent(e, 4711, "notify"));
            }
        });

        window = new JWindow(getFrame());
        JPanel contentPane = (JPanel) window.getContentPane();
        contentPane.add(label);
        contentPane.setBackground(new Color(0, 7 * 16 + 9, 13 * 16));
        contentPane.setBorder(new CompoundBorder(createEtchedBorder(), new EmptyBorder(2, 3, 2, 3)));

        initializeNotificationUpdater();
    }

    private void initializeNotificationUpdater() {
        notificationUpdater = new Thread(() -> {
            Notification shown = null;

            while (true) {
                synchronized (notificationMutex) {
                    if (!running)
                        break;

                    // during startup, keep the notifications until there is a window to show them in
                    Notification notification = isFrameShowing() ? queue.update(currentTimeMillis()) : null;
                    if (notification == null && shown != null)
                        invokeInAwtEventQueue(this::hide);
                    else if (notification != null && (shown == null || !shown.message().equals(notification.message())))
                        invokeInAwtEventQueue(() -> show(notification.message()));
                    shown = notification;
                }

                try {
                    sleep(1000);
                } catch (InterruptedException e) {
                    // intentionally left empty
                }
            }
        }, "NotificationUpdater");
        notificationUpdater.start();
    }

    private static boolean isFrameShowing() {
        JFrame frame = getFrame();
        return frame != null && frame.isShowing();
    }

    private void show(String message) {
        label.setText(message);
        JFrame frame = getFrame();
        if(frame == null)
            return;

        Point locationOnScreen = frame.getLocationOnScreen();
        Dimension frameSize = getFrame().getSize();
        window.pack();
        window.setLocation(locationOnScreen.x + frameSize.width - label.getWidth() - 25,
                locationOnScreen.y + frameSize.height - label.getHeight() - 25);
        window.setVisible(true);
    }

    private void hide() {
        window.setVisible(false);
        label.setText("");
    }

    public void showNotification(String message, Action action) {
        queue.add(new Notification(message, action, false));
    }

    /**
     * Shows a message that asks the user to do something: longer than others, which don't replace it.
     */
    public void showImportantNotification(String message, Action action) {
        queue.add(new Notification(message, action, true));
    }

    /**
     * @param displayTimeout how long to show the message in milliseconds
     */
    public void showImportantNotification(String message, Action action, int displayTimeout) {
        queue.add(new Notification(message, action, true, displayTimeout));
    }

    public void dispose() {
        synchronized (notificationMutex) {
            this.running = false;
            notificationMutex.notifyAll();
        }

        if (notificationUpdater != null) {
            try {
                safeJoin(notificationUpdater);
            } catch (InterruptedException e) {
                // intentionally left empty
            }
        }
    }
}
