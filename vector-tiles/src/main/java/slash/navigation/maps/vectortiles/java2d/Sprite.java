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
package slash.navigation.maps.vectortiles.java2d;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The images of a style for patterns and icons: one large image and the places of the small ones in it.
 *
 * @author Christian Pesch
 */

class Sprite {
    /**
     * @param pixelRatio the pixels of the image per logical pixel
     */
    record Image(BufferedImage image, double pixelRatio) {
    }

    private final Map<String, Object> index = new HashMap<>();
    private final BufferedImage sheet;
    private final Map<String, Image> images = new ConcurrentHashMap<>();

    /**
     * @param index the parsed JSON document with x, y, width, height and pixelRatio for every name
     */
    Sprite(Map<?, ?> index, BufferedImage sheet) {
        // a parser may read names like "33" as numbers
        for (Map.Entry<?, ?> entry : index.entrySet())
            this.index.put(String.valueOf(entry.getKey()), entry.getValue());
        // a format that Java2D draws and tiles fast
        this.sheet = new BufferedImage(sheet.getWidth(), sheet.getHeight(), BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D graphics = this.sheet.createGraphics();
        graphics.drawImage(sheet, 0, 0, null);
        graphics.dispose();
    }

    /**
     * @return the image with this name, null if there is none
     */
    Image getImage(String name) {
        Image image = images.get(name);
        if (image == null && index.get(name) instanceof Map<?, ?> entry) {
            int x = getInt(entry, "x", 0), y = getInt(entry, "y", 0);
            int width = getInt(entry, "width", 0), height = getInt(entry, "height", 0);
            if (x < 0 || y < 0 || width <= 0 || height <= 0 || x + width > sheet.getWidth() || y + height > sheet.getHeight())
                return null;
            double pixelRatio = entry.get("pixelRatio") instanceof Number number && number.doubleValue() > 0 ? number.doubleValue() : 1;
            image = new Image(sheet.getSubimage(x, y, width, height), pixelRatio);
            images.put(name, image);
        }
        return image;
    }

    private static int getInt(Map<?, ?> map, String key, int defaultValue) {
        return map.get(key) instanceof Number number ? number.intValue() : defaultValue;
    }
}
