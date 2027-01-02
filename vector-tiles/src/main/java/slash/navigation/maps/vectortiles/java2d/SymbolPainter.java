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

import slash.navigation.maps.vectortiles.java2d.Style.Layer;
import slash.navigation.maps.vectortiles.java2d.VectorTile.Feature;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.text.Bidi;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static java.awt.BasicStroke.CAP_ROUND;
import static java.awt.BasicStroke.JOIN_ROUND;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.LINE;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POINT;

/**
 * Places and draws the labels and icons of a {@link Style} for one {@link TileBlock}: texts with halos at
 * points, at the first free of several positions and along lines, icons, and signs that are stretched to
 * their text.
 * <p>
 * The layers are placed from the last to the first, as the last ones are the most important. What does not
 * fit beside what is already there is left out. Texts are drawn with the fonts of Java.
 *
 * @author Christian Pesch
 */

class SymbolPainter {
    private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, true);
    // the font of MapLibre's styles if it is installed
    private static final String FAMILY = "Noto Sans".equals(new Font("Noto Sans", Font.PLAIN, 12).getFamily()) ?
            "Noto Sans" : Font.SANS_SERIF;
    private static final Map<String, Font> FONTS = new ConcurrentHashMap<>();

    // in text sizes, as MapLibre lays out texts: the height of a line and where the baseline is in it
    private static final double LINE_HEIGHT = 1.2;
    private static final double ASCENT = 17 / 24.0;
    private static final double DESCENT = 7 / 24.0;
    // the part of a text along a line in which the line may turn by text-max-angle
    private static final double ANGLE_WINDOW = 0.6;
    private static final double LINE_START = 2;
    // in text sizes: the least length of the line that gives a letter its direction
    private static final double MINIMUM_CHORD = 1.5;

    /**
     * A label, an icon or both, at their final place.
     *
     * @param icon    null if there is none
     * @param iconBox where the icon is drawn, stretched if necessary
     * @param text    the outlines of the letters, null if there is no text
     * @param bounds  the pixels the symbol may touch
     * @param iconRotation in radians clockwise around the middle of the icon
     */
    record Symbol(BufferedImage icon, Rectangle2D iconBox, Shape text, Color color, Color haloColor, float haloWidth,
                  Rectangle2D bounds, double iconRotation, float iconOpacity) {
    }

    private final Style style;

    SymbolPainter(Style style) {
        this.style = style;
    }

    /**
     * @return what to draw for each layer that has something to draw
     */
    Map<Layer, List<Symbol>> place(TileBlock block, Style.Source vectorSource, VectorTile tile, TilePainter.Resources resources) {
        Map<Layer, List<Symbol>> result = new HashMap<>();
        Collisions collisions = new Collisions(block.size());
        // where the texts along lines are, to not repeat one too close, also not in the next layer:
        // the numbers of a road are spread over several layers
        Map<String, List<double[]>> repeated = new HashMap<>();
        // the last layers first, and before all others those with the names that must not be missing
        List<Layer> layers = new ArrayList<>();
        for (boolean kept : new boolean[]{true, false}) {
            for (int i = style.getLayers().size() - 1; i >= 0; i--) {
                Layer layer = style.getLayers().get(i);
                if (layer.getType() == Style.LayerType.SYMBOL && layer.isKeptInTile() == kept)
                    layers.add(layer);
            }
        }
        for (Layer layer : layers) {
            if (!layer.isVisible(block.styleZoom()) || layer.getSource() != vectorSource)
                continue;
            VectorTile.Layer data = tile.getLayer(layer.getSourceLayer());
            if (data == null || data.getFeatures().isEmpty())
                continue;
            List<Symbol> symbols = new Placement(block, layer, data, resources, collisions, repeated).place();
            if (!symbols.isEmpty())
                result.put(layer, symbols);
        }
        return result;
    }

    void paint(Graphics2D graphics, List<Symbol> symbols) {
        // most symbols lie outside when only a band of the image is drawn
        Rectangle clip = graphics.getClipBounds();
        for (Symbol symbol : symbols) {
            if (symbol.icon() == null || clip != null && !clip.intersects(symbol.bounds()))
                continue;
            Rectangle2D box = symbol.iconBox();
            AffineTransform transform = new AffineTransform();
            if (symbol.iconRotation() != 0)
                transform.rotate(symbol.iconRotation(), box.getCenterX(), box.getCenterY());
            transform.translate(box.getX(), box.getY());
            transform.scale(box.getWidth() / symbol.icon().getWidth(), box.getHeight() / symbol.icon().getHeight());
            Composite composite = graphics.getComposite();
            if (symbol.iconOpacity() < 1)
                graphics.setComposite(AlphaComposite.SrcOver.derive(symbol.iconOpacity()));
            graphics.drawImage(symbol.icon(), transform, null);
            graphics.setComposite(composite);
        }
        for (Symbol symbol : symbols) {
            if (symbol.text() == null || clip != null && !clip.intersects(symbol.bounds()))
                continue;
            if (symbol.haloWidth() > 0) {
                graphics.setColor(symbol.haloColor());
                graphics.setStroke(new BasicStroke(2 * symbol.haloWidth(), CAP_ROUND, JOIN_ROUND));
                graphics.draw(symbol.text());
            }
            graphics.setColor(symbol.color());
            graphics.fill(symbol.text());
        }
    }

    /**
     * The boxes of what is placed in a block, in a grid, as there are thousands of them at small scales.
     */
    static class Collisions {
        private static final int CELL = 128;
        private final int size;
        private final int count;
        private final List<List<Rectangle2D>> cells;

        Collisions(int size) {
            this.size = size;
            this.count = Math.max(1, (size + CELL - 1) / CELL);
            this.cells = new ArrayList<>(count * count);
            for (int i = 0; i < count * count; i++)
                cells.add(new ArrayList<>(0));
        }

        /**
         * @return the box moved by the shortest way so that it lies in the block with the padding around it,
         * null if it is too large for that
         */
        Rectangle2D moveInside(Rectangle2D box, double padding) {
            if (box.getWidth() + 2 * padding > size || box.getHeight() + 2 * padding > size)
                return null;
            return new Rectangle2D.Double(Math.max(padding, Math.min(size - padding - box.getWidth(), box.getX())),
                    Math.max(padding, Math.min(size - padding - box.getHeight(), box.getY())), box.getWidth(), box.getHeight());
        }

        boolean isInside(Rectangle2D box) {
            return box.getMinX() >= 0 && box.getMinY() >= 0 && box.getMaxX() <= size && box.getMaxY() <= size;
        }

        private int cell(double coordinate) {
            return Math.max(0, Math.min(count - 1, (int) Math.floor(coordinate / CELL)));
        }

        boolean isFree(Rectangle2D box) {
            for (int y = cell(box.getMinY()), toY = cell(box.getMaxY()); y <= toY; y++) {
                for (int x = cell(box.getMinX()), toX = cell(box.getMaxX()); x <= toX; x++) {
                    for (Rectangle2D other : cells.get(y * count + x)) {
                        if (other.intersects(box))
                            return false;
                    }
                }
            }
            return true;
        }

        void add(Rectangle2D box) {
            for (int y = cell(box.getMinY()), toY = cell(box.getMaxY()); y <= toY; y++) {
                for (int x = cell(box.getMinX()), toX = cell(box.getMaxX()); x <= toX; x++) {
                    cells.get(y * count + x).add(box);
                }
            }
        }
    }

    /**
     * One line of a text.
     */
    private record Run(String text, Font font, double width) {
        Shape getOutline(double x, double baseline) {
            char[] characters = text.toCharArray();
            // letters that join or run from right to left
            if (Font.textRequiresLayout(characters, 0, characters.length))
                return new TextLayout(text, font, CONTEXT).getOutline(AffineTransform.getTranslateInstance(x, baseline));
            return font.createGlyphVector(CONTEXT, characters).getOutline((float) x, (float) baseline);
        }
    }

    /**
     * The text and the icon of one feature, before they have a place.
     */
    private record Label(String text, Font font, double textSize, List<Run> runs, double width, double height,
                         BufferedImage icon, double iconWidth, double iconHeight) {
        boolean hasText() {
            return !runs.isEmpty();
        }
    }

    /**
     * @param spacing what the letters are apart in addition, in sizes of the text
     */
    private static Font getFont(String name, double size, String text, double spacing) {
        int fontStyle = (name.contains("Bold") ? Font.BOLD : Font.PLAIN) | (name.contains("Italic") ? Font.ITALIC : Font.PLAIN);
        Font font = FONTS.computeIfAbsent(FAMILY + fontStyle, key -> new Font(FAMILY, fontStyle, 1));
        // a font that is installed has no replacements for the scripts it lacks, the fonts of Java have
        if (!FAMILY.equals(Font.SANS_SERIF) && font.canDisplayUpTo(text) >= 0)
            font = FONTS.computeIfAbsent(Font.SANS_SERIF + fontStyle, key -> new Font(Font.SANS_SERIF, fontStyle, 1));
        font = font.deriveFont((float) size);
        return spacing != 0 ? font.deriveFont(Map.of(TextAttribute.TRACKING, (float) spacing)) : font;
    }

    /**
     * @return the glyphs of a line of text in the order they are seen from left to right, in several parts
     * if the text has letters that run from right to left or that join
     */
    static List<GlyphVector> layout(Font font, String text) {
        char[] characters = text.toCharArray();
        if (!Font.textRequiresLayout(characters, 0, characters.length))
            return List.of(font.createGlyphVector(CONTEXT, characters));

        Bidi bidi = new Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
        byte[] levels = new byte[bidi.getRunCount()];
        Integer[] runs = new Integer[levels.length];
        for (int i = 0; i < levels.length; i++) {
            levels[i] = (byte) bidi.getRunLevel(i);
            runs[i] = i;
        }
        Bidi.reorderVisually(levels, 0, runs, 0, runs.length);
        List<GlyphVector> result = new ArrayList<>();
        for (int run : runs) {
            result.add(font.layoutGlyphVector(CONTEXT, characters, bidi.getRunStart(run), bidi.getRunLimit(run),
                    (bidi.getRunLevel(run) & 1) == 0 ? Font.LAYOUT_LEFT_TO_RIGHT : Font.LAYOUT_RIGHT_TO_LEFT));
        }
        return result;
    }

    private static double getWidth(Font font, String text) {
        return font.getStringBounds(text, CONTEXT).getWidth();
    }

    /**
     * Breaks a text into lines of about the same width that are not much wider than the maximum,
     * as MapLibre does: at spaces and after hyphens.
     */
    static List<String> wrap(String text, Font font, double maximumWidth) {
        List<String> result = new ArrayList<>();
        for (String paragraph : text.split("\n")) {
            paragraph = paragraph.trim().replaceAll(" +", " ");
            if (paragraph.isEmpty())
                continue;
            double width = getWidth(font, paragraph);
            // the parts between which a line may end; a part keeps its hyphen and loses its space
            List<String> parts = new ArrayList<>();
            int from = 0;
            for (int i = 0; i < paragraph.length(); i++) {
                char character = paragraph.charAt(i);
                boolean hyphen = character == '-' && i > from && i + 1 < paragraph.length() && Character.isLetter(paragraph.charAt(i + 1));
                if (character == ' ' || hyphen) {
                    parts.add(paragraph.substring(from, i + 1));
                    from = i + 1;
                }
            }
            parts.add(paragraph.substring(from));
            if (width <= maximumWidth || parts.size() == 1) {
                result.add(paragraph);
                continue;
            }

            double target = width / Math.ceil(width / maximumWidth);
            double[] widths = new double[parts.size()];
            for (int i = 0; i < widths.length; i++)
                widths[i] = getWidth(font, parts.get(i));
            // the least badness of the lines up to a part, and where the last of these lines starts
            double[] badness = new double[widths.length + 1];
            int[] starts = new int[widths.length + 1];
            for (int end = 1; end <= widths.length; end++) {
                badness[end] = Double.MAX_VALUE;
                double lineWidth = 0;
                for (int start = end - 1; start >= 0; start--) {
                    lineWidth += widths[start];
                    double difference = (lineWidth - target) * (lineWidth - target);
                    // a short last line is better than a long one
                    if (end == widths.length)
                        difference = lineWidth < target ? difference / 2 : difference * 2;
                    if (badness[start] + difference < badness[end]) {
                        badness[end] = badness[start] + difference;
                        starts[end] = start;
                    }
                }
            }
            List<String> lines = new ArrayList<>();
            for (int end = widths.length; end > 0; end = starts[end])
                lines.add(0, String.join("", parts.subList(starts[end], end)).trim());
            result.addAll(lines);
        }
        return result;
    }

    /**
     * Joins lines that continue each other, as roads come in pieces which are too short for their names.
     *
     * @param lines x and y by turns
     */
    static List<double[]> merge(List<double[]> lines) {
        Map<Long, Integer> starts = new HashMap<>(), ends = new HashMap<>();
        List<double[]> result = new ArrayList<>();
        for (double[] line : lines) {
            if (line.length < 4)
                continue;
            long start = getKey(line[0], line[1]), end = getKey(line[line.length - 2], line[line.length - 1]);
            if (start == end) {
                result.add(line);
                continue;
            }
            Integer before = ends.get(start), after = starts.get(end);
            if (before != null && after != null && !before.equals(after)) {
                ends.remove(start);
                starts.remove(end);
                double[] joined = join(join(result.get(before), line), result.get(after));
                result.set(before, joined);
                result.set(after, null);
                ends.put(getKey(joined[joined.length - 2], joined[joined.length - 1]), before);
            } else if (before != null) {
                ends.remove(start);
                result.set(before, join(result.get(before), line));
                ends.put(end, before);
            } else if (after != null) {
                starts.remove(end);
                result.set(after, join(line, result.get(after)));
                starts.put(start, after);
            } else {
                starts.put(start, result.size());
                ends.put(end, result.size());
                result.add(line);
            }
        }
        result.removeIf(line -> line == null);
        return result;
    }

    private static long getKey(double x, double y) {
        return Math.round(x * 16) << 32 ^ Math.round(y * 16) & 0xffffffffL;
    }

    private static double[] join(double[] first, double[] second) {
        double[] result = new double[first.length + second.length - 2];
        System.arraycopy(first, 0, result, 0, first.length);
        System.arraycopy(second, 2, result, first.length, second.length - 2);
        return result;
    }

    private static Rectangle2D getBox(String anchor, double x, double y, double width, double height) {
        return new Rectangle2D.Double(anchor.contains("left") ? x : anchor.contains("right") ? x - width : x - width / 2,
                anchor.contains("top") ? y : anchor.contains("bottom") ? y - height : y - height / 2, width, height);
    }

    private static Rectangle2D grow(Rectangle2D box, double by) {
        return new Rectangle2D.Double(box.getX() - by, box.getY() - by, box.getWidth() + 2 * by, box.getHeight() + 2 * by);
    }

    /**
     * Places the symbols of one layer.
     */
    private static class Placement {
        private final TileBlock block;
        private final Layer layer;
        private final VectorTile.Layer data;
        private final TilePainter.Resources resources;
        private final Collisions collisions;
        private final double zoom;
        private final double pixelRatio;
        private final double scale;
        private final Map<String, List<double[]>> repeated;
        private final List<Symbol> symbols = new ArrayList<>();

        private Placement(TileBlock block, Layer layer, VectorTile.Layer data, TilePainter.Resources resources, Collisions collisions,
                          Map<String, List<double[]>> repeated) {
            this.repeated = repeated;
            this.block = block;
            this.layer = layer;
            this.data = data;
            this.resources = resources;
            this.collisions = collisions;
            this.zoom = block.styleZoom();
            this.pixelRatio = block.pixelRatio();
            this.scale = block.vectorSize() / data.getExtent();
        }

        private List<Symbol> place() {
            List<Feature> features = new ArrayList<>();
            for (Feature feature : data.getFeatures()) {
                if (layer.matches(zoom, feature))
                    features.add(feature);
            }
            if (layer.has("symbol-sort-key"))
                features.sort(Comparator.comparingDouble(feature -> layer.getNumber("symbol-sort-key", zoom, feature, 0)));

            if ("line".equals(layer.getString("symbol-placement", zoom, null, "point")))
                placeAtLines(features);
            else
                placeAtPoints(features);
            return symbols;
        }

        /**
         * A symbol that crosses the edge of the image would be cut off: its other part belongs to the next
         * image, which is drawn on its own. So symbols stay inside unless the style insists.
         */
        private boolean isAvoidingEdges(Feature feature) {
            return layer.getBoolean("symbol-avoid-edges", zoom, feature, true);
        }

        private double getPixels(String property, Feature feature, double defaultValue) {
            return layer.getNumber(property, zoom, feature, defaultValue) * pixelRatio;
        }

        private String getText(String property, Feature feature) {
            Object value = layer.getValue(property, zoom, feature);
            if (value == null)
                return "";
            if (value instanceof Double number && number == Math.rint(number) && Math.abs(number) < 1e15)
                return Long.toString(number.longValue());
            return value.toString();
        }

        /**
         * @param wrap whether a long text is broken into lines
         */
        private Label createLabel(Feature feature, boolean wrap) {
            String text = getText("text-field", feature).trim();
            if ("uppercase".equals(layer.getString("text-transform", zoom, feature, "none")))
                text = text.toUpperCase(Locale.ROOT);
            else if ("lowercase".equals(layer.getString("text-transform", zoom, feature, "none")))
                text = text.toLowerCase(Locale.ROOT);

            double textSize = getPixels("text-size", feature, 16);
            Font font = null;
            List<Run> runs = new ArrayList<>();
            double width = 0;
            if (!text.isEmpty() && textSize > 0) {
                Object fonts = layer.getValue("text-font", zoom, feature);
                font = getFont(fonts instanceof List<?> list && !list.isEmpty() ? String.valueOf(list.get(0)) : "", textSize, text,
                        layer.getNumber("text-letter-spacing", zoom, feature, 0));
                List<String> lines = wrap ? wrap(text, font, layer.getNumber("text-max-width", zoom, feature, 10) * textSize) : List.of(text);
                for (String line : lines) {
                    Run run = new Run(line, font, getWidth(font, line));
                    runs.add(run);
                    width = Math.max(width, run.width());
                }
            }

            BufferedImage icon = null;
            double iconWidth = 0, iconHeight = 0;
            String name = getText("icon-image", feature);
            Sprite.Image image = name.isEmpty() ? null : resources.getImage(name);
            if (image != null) {
                double iconScale = getPixels("icon-size", feature, 1) / image.pixelRatio();
                icon = image.image();
                iconWidth = icon.getWidth() * iconScale;
                iconHeight = icon.getHeight() * iconScale;
                if (iconWidth <= 0)
                    icon = null;
            }
            return new Label(text, font, textSize, runs, width, runs.size() * LINE_HEIGHT * textSize, icon, iconWidth, iconHeight);
        }

        private void placeAtPoints(List<Feature> features) {
            for (Feature feature : features) {
                Label label = createLabel(feature, true);
                if (!label.hasText() && label.icon() == null)
                    continue;

                for (double[] line : feature.getLines(scale)) {
                    if (line.length < 2)
                        continue;
                    if (feature.getType() == POINT || feature.getType() == LINE)
                        // a line has its symbol at its start
                        placeAt(label, feature, line[0] - block.vectorOffsetX(), line[1] - block.vectorOffsetY(), 0);
                    else {
                        double[] center = getCenter(line);
                        placeAt(label, feature, center[0] - block.vectorOffsetX(), center[1] - block.vectorOffsetY(), 0);
                        // only the outer ring of an area
                        break;
                    }
                }
            }
        }

        /**
         * @return the center of gravity of a ring
         */
        private static double[] getCenter(double[] ring) {
            double area = 0, x = 0, y = 0;
            double minimumX = Double.MAX_VALUE, minimumY = Double.MAX_VALUE, maximumX = -Double.MAX_VALUE, maximumY = -Double.MAX_VALUE;
            for (int i = 0; i + 1 < ring.length; i += 2) {
                int next = (i + 2) % ring.length;
                double cross = ring[i] * ring[next + 1] - ring[next] * ring[i + 1];
                area += cross;
                x += (ring[i] + ring[next]) * cross;
                y += (ring[i + 1] + ring[next + 1]) * cross;
                minimumX = Math.min(minimumX, ring[i]);
                maximumX = Math.max(maximumX, ring[i]);
                minimumY = Math.min(minimumY, ring[i + 1]);
                maximumY = Math.max(maximumY, ring[i + 1]);
            }
            if (Math.abs(area) < 1e-9)
                return new double[]{(minimumX + maximumX) / 2, (minimumY + maximumY) / 2};
            return new double[]{x / (3 * area), y / (3 * area)};
        }

        private boolean isFree(Rectangle2D box, boolean avoidEdges) {
            return (!avoidEdges || collisions.isInside(box)) && collisions.isFree(box);
        }

        /**
         * @return where a text is moved to from its point: to the side its anchor says
         */
        private double[] getVariableOffset(String anchor, Feature feature, double textSize) {
            double x, y;
            if (layer.has("text-radial-offset")) {
                double radial = layer.getNumber("text-radial-offset", zoom, feature, 0) * textSize;
                boolean corner = anchor.contains("-");
                x = y = corner ? radial / Math.sqrt(2) : radial;
            } else {
                double[] offset = getOffset(feature, textSize);
                x = Math.abs(offset[0]);
                y = Math.abs(offset[1]);
            }
            // the text is as close to the point above it as below it
            double baseline = DESCENT * textSize;
            return new double[]{anchor.contains("left") ? x : anchor.contains("right") ? -x : 0,
                    anchor.contains("top") ? y - baseline : anchor.contains("bottom") ? -y + baseline : 0};
        }

        private double[] getOffset(Feature feature, double textSize) {
            float[] offset = layer.getNumbers("text-offset", zoom, feature);
            return offset != null && offset.length == 2 ? new double[]{offset[0] * textSize, offset[1] * textSize} : new double[2];
        }

        /**
         * Places text and icon at a point of the image of the block if there is room.
         */
        /**
         * @param direction of the line below the symbol in radians, 0 if there is none
         */
        private void placeAt(Label label, Feature feature, double x, double y, double direction) {
            if (x < 0 || y < 0 || x >= block.size() || y >= block.size())
                return;

            boolean avoidEdges = isAvoidingEdges(feature);
            double textPadding = getPixels("text-padding", feature, 2);
            double iconPadding = getPixels("icon-padding", feature, 2);
            boolean fit = label.hasText() && label.icon() != null && !"none".equals(layer.getString("icon-text-fit", zoom, feature, "none"));
            float[] fitPadding = fit ? layer.getNumbers("icon-text-fit-padding", zoom, feature) : null;

            Rectangle2D textBox = null, iconBox = null;
            String textAnchor = "center";
            boolean iconAtEdge = false;
            double iconRotation = 0;
            // what the icon covers if it is turned
            Rectangle2D iconArea = null;
            if (label.hasText()) {
                List<?> anchors = layer.getValue("text-variable-anchor", zoom, feature) instanceof List<?> list && !list.isEmpty() ? list : null;
                List<Rectangle2D> boxes = new ArrayList<>();
                List<String> names = new ArrayList<>();
                for (Object candidate : anchors != null ? anchors : List.of(layer.getString("text-anchor", zoom, feature, "center"))) {
                    String anchor = String.valueOf(candidate);
                    double[] offset = anchors != null ? getVariableOffset(anchor, feature, label.textSize()) : getOffset(feature, label.textSize());
                    Rectangle2D box = getBox(anchor, x + offset[0], y + offset[1], label.width(), label.height());
                    boxes.add(box);
                    names.add(anchor);
                    Rectangle2D sign = fit ? fit(box, fitPadding) : null;
                    if (fit ? isFree(grow(sign, iconPadding), avoidEdges) : isFree(grow(box, textPadding), avoidEdges)) {
                        textBox = box;
                        textAnchor = anchor;
                        iconBox = sign;
                        break;
                    }
                }
                // an important name at the edge of the tile: moved into it
                for (int i = 0; textBox == null && !fit && avoidEdges && layer.isKeptInTile() && i < boxes.size(); i++) {
                    Rectangle2D box = collisions.moveInside(boxes.get(i), textPadding);
                    if (box != null && !box.equals(boxes.get(i)) && collisions.isFree(grow(box, textPadding))) {
                        textBox = box;
                        textAnchor = names.get(i);
                    }
                }
            }
            if (label.icon() != null && !fit) {
                iconBox = getBox(layer.getString("icon-anchor", zoom, feature, "center"), x, y, label.iconWidth(), label.iconHeight());
                // an icon on a line turns with it unless the style keeps it upright
                String alignment = layer.getString("icon-rotation-alignment", zoom, feature, "auto");
                iconRotation = Math.toRadians(layer.getNumber("icon-rotate", zoom, feature, 0)) +
                        (alignment.equals("viewport") ? 0 : direction);
                Rectangle2D turned = iconRotation == 0 ? iconBox : AffineTransform.getRotateInstance(iconRotation,
                        iconBox.getCenterX(), iconBox.getCenterY()).createTransformedShape(iconBox).getBounds2D();
                iconAtEdge = avoidEdges && !collisions.isInside(grow(turned, iconPadding));
                boolean overlap = layer.getBoolean("icon-allow-overlap", zoom, feature, false);
                if (overlap ? iconAtEdge : !isFree(grow(turned, iconPadding), avoidEdges))
                    iconBox = null;
                else
                    iconArea = turned;
            }

            if (label.hasText() && textBox == null && !(iconBox != null && layer.getBoolean("text-optional", zoom, feature, false)))
                return;
            // the dot of a place at the very edge is given up for its name
            boolean iconOptional = layer.getBoolean("icon-optional", zoom, feature, false) || layer.isKeptInTile() && iconAtEdge;
            if (label.icon() != null && iconBox == null && !(textBox != null && iconOptional))
                return;

            Path2D text = null;
            if (textBox != null) {
                String justify = layer.getString("text-justify", zoom, feature, "center");
                if (justify.equals("auto"))
                    justify = textAnchor.contains("left") ? "left" : textAnchor.contains("right") ? "right" : "center";
                double share = justify.equals("left") ? 0 : justify.equals("right") ? 1 : 0.5;
                double lineHeight = LINE_HEIGHT * label.textSize();
                double baseline = textBox.getY() + (lineHeight - label.textSize()) / 2 + ASCENT * label.textSize();
                text = new Path2D.Float();
                for (Run run : label.runs()) {
                    text.append(run.getOutline(textBox.getX() + (label.width() - run.width()) * share, baseline), false);
                    baseline += lineHeight;
                }
                collisions.add(grow(textBox, textPadding));
            }
            if (iconBox != null)
                collisions.add(grow(iconArea != null ? iconArea : iconBox, iconPadding));
            add(label, feature, iconBox, text, iconRotation, iconArea);
        }

        /**
         * @param padding what the sign is larger than its text: top, right, bottom, left
         */
        private Rectangle2D fit(Rectangle2D textBox, float[] padding) {
            double top = 0, right = 0, bottom = 0, left = 0;
            if (padding != null && padding.length == 4) {
                top = padding[0] * pixelRatio;
                right = padding[1] * pixelRatio;
                bottom = padding[2] * pixelRatio;
                left = padding[3] * pixelRatio;
            }
            return new Rectangle2D.Double(textBox.getX() - left, textBox.getY() - top,
                    textBox.getWidth() + left + right, textBox.getHeight() + top + bottom);
        }

        /**
         * @param iconArea what a turned icon covers, null if it is not turned
         */
        private void add(Label label, Feature feature, Rectangle2D iconBox, Shape text, double iconRotation, Rectangle2D iconArea) {
            // without a color the halo is transparent
            double haloWidth = text != null && layer.has("text-halo-color") ?
                    Math.min(getPixels("text-halo-width", feature, 0), label.textSize() / 4) : 0;
            Rectangle2D bounds = text != null ? grow(text.getBounds2D(), haloWidth + 1) : null;
            if (iconBox != null) {
                Rectangle2D area = iconArea != null ? iconArea : iconBox;
                bounds = bounds != null ? bounds.createUnion(area) : area;
            }
            symbols.add(new Symbol(iconBox != null ? label.icon() : null, iconBox, text,
                    text != null ? layer.getColor("text-color", zoom, feature, Color.BLACK) : null,
                    haloWidth > 0 ? layer.getColor("text-halo-color", zoom, feature, Color.BLACK) : null, (float) haloWidth, bounds,
                    iconBox != null ? iconRotation : 0,
                    iconBox != null ? (float) Math.clamp(layer.getNumber("icon-opacity", zoom, feature, 1), 0, 1) : 1));
        }

        private record Group(Feature feature, List<double[]> lines) {
        }

        private void placeAtLines(List<Feature> features) {
            // the pieces of a road with the same name and sign are one road
            Map<String, Group> groups = new LinkedHashMap<>();
            for (Feature feature : features) {
                if (feature.getType() == POINT)
                    continue;
                String key = getText("text-field", feature) + '\n' + getText("icon-image", feature);
                if (key.length() == 1)
                    continue;
                groups.computeIfAbsent(key, k -> new Group(feature, new ArrayList<>())).lines().addAll(feature.getLines(scale));
            }

            // a text along the line, or upright like a sign
            boolean alongLine = "map".equals(layer.getString("text-rotation-alignment", zoom, null, "map"));
            for (Group group : groups.values()) {
                Feature feature = group.feature();
                Label label = createLabel(feature, false);
                if (!label.hasText() && label.icon() == null)
                    continue;
                boolean along = alongLine && label.hasText();
                double length = Math.max(label.width(), label.iconWidth());
                double spacing = getPixels("symbol-spacing", feature, 250);
                if (spacing - length < spacing / 4)
                    spacing = length + spacing / 4;
                if (spacing <= 0)
                    continue;
                double first = (length / 2 + LINE_START * label.textSize()) % spacing;
                double maximumAngle = Math.toRadians(layer.getNumber("text-max-angle", zoom, feature, 45));

                for (double[] line : merge(group.lines())) {
                    Track track = new Track(line, block.vectorOffsetX(), block.vectorOffsetY());
                    List<Double> anchors = new ArrayList<>();
                    for (double distance = first; distance < track.getLength(); distance += spacing)
                        anchors.add(distance);
                    if (anchors.isEmpty())
                        anchors.add(track.getLength() / 2);
                    // icons without a text, like the arrows of one-way roads, belong on every line
                    List<double[]> same = label.hasText() ? repeated.computeIfAbsent(label.text(), k -> new ArrayList<>()) : null;
                    for (double distance : anchors) {
                        // the symbol has to fit onto its line, which must not turn sharply below it
                        if (distance - length / 2 < 0 || distance + length / 2 > track.getLength() || label.hasText() &&
                                track.turnsMoreThan(maximumAngle, distance - length / 2, distance + length / 2, ANGLE_WINDOW * label.textSize()))
                            continue;
                        double[] point = track.locate(distance);
                        if (same != null && isTooClose(same, point, spacing))
                            continue;
                        int count = symbols.size();
                        if (along)
                            placeAlong(label, feature, track, distance);
                        else
                            placeAt(label, feature, point[0], point[1], label.hasText() ? 0 : point[2]);
                        if (same != null && symbols.size() > count)
                            same.add(point);
                    }
                }
            }
        }

        private static boolean isTooClose(List<double[]> points, double[] point, double distance) {
            for (double[] other : points) {
                if (Math.hypot(other[0] - point[0], other[1] - point[1]) < distance)
                    return true;
            }
            return false;
        }

        private void placeAlong(Label label, Feature feature, Track track, double distance) {
            double from = distance - label.width() / 2, to = distance + label.width() / 2;
            double[] middle = track.locate(distance);
            if (middle[0] < 0 || middle[1] < 0 || middle[0] >= block.size() || middle[1] >= block.size())
                return;

            // never upside down
            boolean flip = track.locate(from)[0] > track.locate(to)[0];
            boolean avoidEdges = isAvoidingEdges(feature);
            double padding = getPixels("text-padding", feature, 2);
            double textSize = label.textSize();
            // moves the text along and beside the line
            double[] offset = getOffset(feature, textSize);
            Path2D text = new Path2D.Float();
            List<Rectangle2D> boxes = new ArrayList<>();
            double start = 0;
            AffineTransform last = null;
            for (GlyphVector glyphs : layout(label.font(), label.text())) {
                for (int i = 0; i < glyphs.getNumGlyphs(); i++) {
                    double advance = glyphs.getGlyphMetrics(i).getAdvanceX();
                    Shape outline = glyphs.getGlyphOutline(i, (float) start, 0);
                    // a mark without a width of its own stays with its letter
                    if (advance <= 0 && last != null) {
                        text.append(last.createTransformedShape(outline), false);
                        continue;
                    }
                    double center = start + glyphs.getGlyphPosition(i).getX() + advance / 2;
                    double at = flip ? to - center : from + center;
                    double[] point = track.locate(at);
                    // the direction of the line below the letter and not at one point of it, for calm letters in bends
                    double direction = track.getDirection(at, Math.max(advance, textSize * MINIMUM_CHORD), point[2]);
                    AffineTransform transform = AffineTransform.getTranslateInstance(point[0], point[1]);
                    transform.rotate(flip ? direction + Math.PI : direction);
                    if (advance > 0) {
                        Rectangle2D box = grow(transform.createTransformedShape(
                                new Rectangle2D.Double(offset[0] - advance / 2, offset[1] - textSize / 2, advance, textSize)).getBounds2D(), padding);
                        if (!isFree(box, avoidEdges))
                            return;
                        boxes.add(box);
                    }
                    // the middle of the letters on the line
                    transform.translate(offset[0] - center, offset[1] + (ASCENT - 0.5) * textSize);
                    text.append(transform.createTransformedShape(outline), false);
                    last = transform;
                }
                start += glyphs.getGlyphPosition(glyphs.getNumGlyphs()).getX();
            }
            for (Rectangle2D box : boxes)
                collisions.add(box);
            add(label, feature, null, text, 0, null);
        }
    }

    /**
     * A line in the pixels of the image of a block, to walk along.
     */
    static class Track {
        private final double[] points;
        // the distance from the start to each point
        private final double[] distances;

        /**
         * @param line x and y by turns
         */
        Track(double[] line, double offsetX, double offsetY) {
            points = new double[line.length];
            distances = new double[line.length / 2];
            for (int i = 0; i + 1 < line.length; i += 2) {
                points[i] = line[i] - offsetX;
                points[i + 1] = line[i + 1] - offsetY;
                if (i > 0)
                    distances[i / 2] = distances[i / 2 - 1] + Math.hypot(points[i] - points[i - 2], points[i + 1] - points[i - 1]);
            }
        }

        double getLength() {
            return distances.length > 0 ? distances[distances.length - 1] : 0;
        }

        /**
         * @return x, y and the direction in radians at this distance from the start
         */
        double[] locate(double distance) {
            int low = 0, high = distances.length - 1;
            while (high - low > 1) {
                int middle = (low + high) >>> 1;
                if (distances[middle] <= distance)
                    low = middle;
                else
                    high = middle;
            }
            double x = points[2 * low], y = points[2 * low + 1];
            double dx = points[2 * high] - x, dy = points[2 * high + 1] - y;
            double length = distances[high] - distances[low];
            double share = length > 0 ? Math.max(0, Math.min(1, (distance - distances[low]) / length)) : 0;
            return new double[]{x + dx * share, y + dy * share, Math.atan2(dy, dx)};
        }

        /**
         * @return the direction in radians from the point half the width before the distance to the one
         * half the width after it, the given one if they are the same
         */
        double getDirection(double distance, double width, double defaultDirection) {
            double[] from = locate(Math.max(0, distance - width / 2)), to = locate(Math.min(getLength(), distance + width / 2));
            double dx = to[0] - from[0], dy = to[1] - from[1];
            return dx == 0 && dy == 0 ? defaultDirection : Math.atan2(dy, dx);
        }

        /**
         * @return whether the line turns by more than the angle within a window between two distances
         */
        boolean turnsMoreThan(double angle, double from, double to, double window) {
            List<double[]> turns = new ArrayList<>();
            double sum = 0;
            for (int i = 1; i + 1 < distances.length; i++) {
                if (distances[i] <= from || distances[i] >= to)
                    continue;
                double before = Math.atan2(points[2 * i + 1] - points[2 * i - 1], points[2 * i] - points[2 * i - 2]);
                double after = Math.atan2(points[2 * i + 3] - points[2 * i + 1], points[2 * i + 2] - points[2 * i]);
                double turn = Math.abs(Math.IEEEremainder(after - before, 2 * Math.PI));
                turns.add(new double[]{distances[i], turn});
                sum += turn;
                while (distances[i] - turns.get(0)[0] > window)
                    sum -= turns.remove(0)[1];
                if (sum > angle)
                    return true;
            }
            return false;
        }
    }
}
