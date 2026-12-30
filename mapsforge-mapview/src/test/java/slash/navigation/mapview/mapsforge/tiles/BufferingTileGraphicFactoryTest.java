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
package slash.navigation.mapview.mapsforge.tiles;

import org.junit.jupiter.api.Test;
import org.mapsforge.core.graphics.GraphicFactory;
import org.mapsforge.core.graphics.TileBitmap;
import slash.navigation.maps.tileserver.helpers.TileUsage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mapsforge.map.awt.graphics.AwtGraphicFactory.INSTANCE;

public class BufferingTileGraphicFactoryTest {
    private static byte[] png() throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB), "png", outputStream);
        return outputStream.toByteArray();
    }

    /**
     * Like {@code sun.net.www.MeteredStream}: reading and closing share a lock, and a read from a
     * slow connection holds it. Like {@code NioSocketImpl}, the read ignores an interrupt but
     * re-asserts it on the reading thread when it returns.
     */
    private static class SlowHttpStream extends InputStream {
        private final ReentrantLock lock = new ReentrantLock();
        private final CountDownLatch reading = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final byte[] bytes;
        private int position = 0;

        private SlowHttpStream(byte[] bytes) {
            this.bytes = bytes;
        }

        public int read() throws IOException {
            byte[] buffer = new byte[1];
            int count = read(buffer, 0, 1);
            return count < 0 ? -1 : buffer[0] & 0xff;
        }

        public int read(byte[] buffer, int offset, int length) {
            lock.lock();
            try {
                if (position == 0) {
                    reading.countDown();
                    boolean interrupted = false;
                    while (true) {
                        try {
                            release.await();
                            break;
                        } catch (InterruptedException e) {
                            interrupted = true;
                        }
                    }
                    if (interrupted)
                        Thread.currentThread().interrupt();
                }
                if (position >= bytes.length)
                    return -1;
                int count = Math.min(length, bytes.length - position);
                System.arraycopy(bytes, position, buffer, offset, count);
                position += count;
                return count;
            } finally {
                lock.unlock();
            }
        }

        public void close() {
            lock.lock();
            lock.unlock();
        }
    }

    /**
     * Like mapsforge's {@code PausableThread}: interrupt() is synchronized on the thread.
     */
    private static class DownloadThread extends Thread {
        private DownloadThread(Runnable runnable) {
            super(runnable);
        }

        public synchronized void interrupt() {
            super.interrupt();
        }
    }

    @Test
    public void interruptingADownloadDoesNotWaitForTheSlowStream() throws Exception {
        GraphicFactory factory = new BufferingTileGraphicFactory(INSTANCE, new TileUsage.Counter());
        SlowHttpStream stream = new SlowHttpStream(png());
        AtomicReference<Exception> failure = new AtomicReference<>();
        DownloadThread thread = new DownloadThread(() -> {
            try {
                factory.createTileBitmap(stream, 256, false);
            } catch (Exception e) {
                failure.set(e);
            }
        });
        thread.setDaemon(true);
        thread.start();
        assertTrue(stream.reading.await(5, SECONDS));

        // what PausableThread.finish() does when TileDownloadLayer.onDestroy() runs on the event thread
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            synchronized (thread) {
                thread.interrupt();
            }
        }, "interrupting a tile download must not wait for the network read");

        stream.release.countDown();
        thread.join(SECONDS.toMillis(5));
        assertFalse(thread.isAlive(), "download thread must finish once the read returns");
        // decoding a tile of a destroyed layer may fail on the interrupt; the tile is discarded anyway
        assertTrue(failure.get() == null || failure.get() instanceof IOException, String.valueOf(failure.get()));
    }

    @Test
    public void decodesTheTileFromTheWholeStream() throws IOException {
        GraphicFactory factory = new BufferingTileGraphicFactory(INSTANCE, new TileUsage.Counter());

        TileBitmap bitmap = factory.createTileBitmap(new java.io.ByteArrayInputStream(png()), 256, false);

        assertNotNull(bitmap);
        assertEquals(256, bitmap.getWidth());
        assertEquals(256, bitmap.getHeight());
    }
}
