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
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.TexturePaint;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static java.awt.BasicStroke.CAP_BUTT;
import static java.awt.BasicStroke.CAP_ROUND;
import static java.awt.BasicStroke.CAP_SQUARE;
import static java.awt.BasicStroke.JOIN_BEVEL;
import static java.awt.BasicStroke.JOIN_MITER;
import static java.awt.BasicStroke.JOIN_ROUND;
import static java.awt.RenderingHints.KEY_ANTIALIASING;
import static java.awt.RenderingHints.KEY_INTERPOLATION;
import static java.awt.RenderingHints.KEY_STROKE_CONTROL;
import static java.awt.RenderingHints.VALUE_ANTIALIAS_OFF;
import static java.awt.RenderingHints.VALUE_ANTIALIAS_ON;
import static java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR;
import static java.awt.RenderingHints.VALUE_STROKE_PURE;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POINT;
import static slash.navigation.maps.vectortiles.java2d.VectorTile.POLYGON;

/**
 * Draws the layers of a {@link Style} for one {@link TileBlock} with Java2D: background, raster images,
 * areas with colors and patterns, lines with edges, dashes and offsets, and with a {@link SymbolPainter}
 * labels and icons.
 * <p>
 * What to draw is prepared once. Drawing it, which takes most of the time, is shared between the
 * processors: each one draws a band of the image.
 *
 * @author Christian Pesch
 */

class TilePainter {
    // MapLibre's default for line-miter-limit
    private static final float MITER_LIMIT = 2;
    // around areas, one pixel wide like in MapLibre
    private static final BasicStroke OUTLINE = new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL);
    private static final float MINIMUM_DASH = 0.1f;
    // more gain little, as preparing what to draw is not shared
    private static final int MAXIMUM_BANDS = 4;

    /**
     * A tile of a raster source.
     *
     * @param left the left edge within the image of the block in pixels
     * @param size the edge length in pixels
     */
    record Raster(BufferedImage image, double left, double top, double size) {
    }

    /**
     * What the painter needs besides the vector tile.
     */
    interface Resources {
        /**
         * @return the image of the sprite with this name for a pattern or an icon, null if there is none
         */
        Sprite.Image getImage(String name);

        /**
         * @return the tiles of the raster source that cover the block, without those that are missing
         */
        List<Raster> getRasters(Style.Source source);
    }

    private final Style style;
    private final SymbolPainter symbolPainter;

    TilePainter(Style style) {
        this.style = style;
        this.symbolPainter = new SymbolPainter(style);
    }

    /**
     * @param graphics     draws into the image of the block
     * @param vectorSource the source of the vector tile
     * @param tile         the vector tile of the block
     */
    void paint(BufferedImage image, TileBlock block, Style.Source vectorSource, VectorTile tile, Resources resources) {
        List<Command> commands = prepare(block, vectorSource, tile, resources);
        paint(image, commands, Math.max(1, Math.min(MAXIMUM_BANDS, Runtime.getRuntime().availableProcessors())));
    }

    /**
     * Draws the commands in their order: those that follow each other and allow it in bands at the same time.
     *
     * @param bands the number of bands, one below the other
     */
    void paint(BufferedImage image, List<Command> commands, int bands) {
        int from = 0;
        while (from < commands.size()) {
            boolean whole = commands.get(from) instanceof WholeCommand;
            int to = from + 1;
            while (!whole && to < commands.size() && !(commands.get(to) instanceof WholeCommand))
                to++;
            List<Command> run = commands.subList(from, to);
            if (whole || bands == 1)
                paint(image, run, 0, 1);
            else
                IntStream.range(0, bands).parallel().forEach(band -> paint(image, run, band, bands));
            from = to;
        }
    }

    private void paint(BufferedImage image, List<Command> commands, int band, int bands) {
        int from = (int) ((long) image.getHeight() * band / bands), to = (int) ((long) image.getHeight() * (band + 1) / bands);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(KEY_ANTIALIASING, VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(KEY_STROKE_CONTROL, VALUE_STROKE_PURE);
            graphics.setRenderingHint(KEY_INTERPOLATION, VALUE_INTERPOLATION_BILINEAR);
            graphics.clipRect(0, from, image.getWidth(), to - from);
            for (Command command : commands) {
                Graphics2D copy = (Graphics2D) graphics.create();
                try {
                    command.paint(copy);
                } finally {
                    copy.dispose();
                }
            }
        } finally {
            graphics.dispose();
        }
    }

    /**
     * One step of drawing, like all areas of a layer with the same color. It may change the graphics it gets.
     */
    interface Command {
        void paint(Graphics2D graphics);
    }

    /**
     * A step that has to draw the whole image at once: without smooth edges Java2D fills an area
     * slightly differently when it is cut into bands.
     */
    private record WholeCommand(Command command) implements Command {
        public void paint(Graphics2D graphics) {
            command.paint(graphics);
        }
    }

    /**
     * @return what to draw for the block, in the pixels of its image, from bottom to top
     */
    List<Command> prepare(TileBlock block, Style.Source vectorSource, VectorTile tile, Resources resources) {
        List<Command> commands = new ArrayList<>();
        double zoom = block.styleZoom();
        // all labels and icons find their places before the first one is drawn
        Map<Layer, List<SymbolPainter.Symbol>> symbols = symbolPainter.place(block, vectorSource, tile, resources);
        for (Layer layer : style.getLayers()) {
            if (!layer.isVisible(zoom))
                continue;

            switch (layer.getType()) {
                case BACKGROUND -> {
                    Color color = layer.getColor("background-color", zoom, null, Color.BLACK);
                    commands.add(graphics -> {
                        graphics.setColor(color);
                        graphics.fillRect(0, 0, block.size(), block.size());
                    });
                }
                case RASTER -> paintRaster(commands, zoom, layer, resources);
                case SYMBOL -> {
                    List<SymbolPainter.Symbol> placed = symbols.get(layer);
                    if (placed != null)
                        commands.add(graphics -> symbolPainter.paint(graphics, placed));
                }
                case FILL, LINE -> {
                    VectorTile.Layer data = layer.getSource() == vectorSource ? tile.getLayer(layer.getSourceLayer()) : null;
                    if (data == null || data.getFeatures().isEmpty())
                        continue;

                    // these draw in the coordinates of the vector tile
                    List<Command> vector = new ArrayList<>();
                    if (layer.getType() == Style.LayerType.FILL)
                        paintFill(vector, block, layer, data, resources);
                    else
                        paintLine(vector, block, layer, data);
                    for (Command command : vector) {
                        Command translated = graphics -> {
                            graphics.translate(-block.vectorOffsetX(), -block.vectorOffsetY());
                            command.paint(graphics);
                        };
                        commands.add(command instanceof WholeCommand ? new WholeCommand(translated) : translated);
                    }
                }
            }
        }
        return commands;
    }

    private void paintRaster(List<Command> commands, double zoom, Layer layer, Resources resources) {
        float opacity = getOpacity(layer, "raster-opacity", zoom, null);
        if (opacity <= 0)
            return;

        for (Raster raster : resources.getRasters(layer.getSource())) {
            AffineTransform transform = AffineTransform.getTranslateInstance(raster.left(), raster.top());
            transform.scale(raster.size() / raster.image().getWidth(), raster.size() / raster.image().getHeight());
            commands.add(graphics -> {
                graphics.setComposite(AlphaComposite.SrcOver.derive(opacity));
                graphics.drawImage(raster.image(), transform, null);
            });
        }
    }

    private static float getOpacity(Layer layer, String property, double zoom, Feature feature) {
        return (float) Math.max(0, Math.min(1, layer.getNumber(property, zoom, feature, 1)));
    }

    private void paintFill(List<Command> commands, TileBlock block, Layer layer, VectorTile.Layer data, Resources resources) {
        double zoom = block.styleZoom();
        double scale = block.vectorSize() / data.getExtent();

        Paint pattern = null;
        if (layer.has("fill-pattern")) {
            String name = layer.getString("fill-pattern", zoom, null, null);
            Sprite.Image image = name != null ? resources.getImage(name) : null;
            // like MapLibre, which does not fall back to the color
            if (image == null)
                return;
            double imageScale = block.patternScale() / image.pixelRatio();
            pattern = new TexturePaint(image.image(), new Rectangle2D.Double(0, 0,
                    image.image().getWidth() * imageScale, image.image().getHeight() * imageScale));
        }

        List<Feature> features = new ArrayList<>();
        for (Feature feature : data.getFeatures()) {
            if (feature.getType() == POLYGON && layer.matches(zoom, feature))
                features.add(feature);
        }
        if (features.isEmpty())
            return;
        if (layer.has("fill-sort-key"))
            features.sort(Comparator.comparingDouble(feature -> layer.getNumber("fill-sort-key", zoom, feature, 0)));

        boolean antialias = layer.getBoolean("fill-antialias", zoom, null, true);
        // the same for all features of the layer
        Color outline = antialias && pattern == null && layer.has("fill-outline-color") ?
                layer.getColor("fill-outline-color", zoom, null, null) : null;
        float[] translate = layer.getNumbers("fill-translate", zoom, null);
        AffineTransform shift = translate != null && translate.length == 2 && (translate[0] != 0 || translate[1] != 0) ?
                AffineTransform.getTranslateInstance(translate[0] * block.pixelRatio(), translate[1] * block.pixelRatio()) : null;

        // the features are drawn in their order; neighbours that look the same go into one path
        boolean colorPerFeature = layer.isFeatureDependent("fill-color");
        boolean opacityPerFeature = layer.isFeatureDependent("fill-opacity");
        Color color = colorPerFeature ? null : layer.getColor("fill-color", zoom, null, Color.BLACK);
        float opacity = opacityPerFeature ? 0 : getOpacity(layer, "fill-opacity", zoom, null);
        Path2D path = new Path2D.Float(Path2D.WIND_NON_ZERO);
        Color pathColor = null;
        float pathOpacity = 0;
        for (Feature feature : features) {
            Color featureColor = colorPerFeature ? layer.getColor("fill-color", zoom, feature, Color.BLACK) : color;
            float featureOpacity = opacityPerFeature ? getOpacity(layer, "fill-opacity", zoom, feature) : opacity;
            if (!featureColor.equals(pathColor) || featureOpacity != pathOpacity) {
                fill(commands, path, pattern != null ? pattern : pathColor, pathOpacity, antialias, outline, shift);
                path = new Path2D.Float(Path2D.WIND_NON_ZERO);
                pathColor = featureColor;
                pathOpacity = featureOpacity;
            }
            feature.appendTo(path, scale);
        }
        fill(commands, path, pattern != null ? pattern : pathColor, pathOpacity, antialias, outline, shift);
    }

    /**
     * @param outline the color of a line of one pixel around the areas, null for none
     * @param shift   moves the areas, null if they stay where they are
     */
    private static void fill(List<Command> commands, Path2D path, Paint paint, float opacity, boolean antialias,
                             Color outline, AffineTransform shift) {
        if (paint == null || opacity <= 0 || path.getCurrentPoint() == null)
            return;
        if (shift != null)
            path.transform(shift);
        Command command = graphics -> {
            if (!antialias)
                graphics.setRenderingHint(KEY_ANTIALIASING, VALUE_ANTIALIAS_OFF);
            graphics.setComposite(AlphaComposite.SrcOver.derive(opacity));
            graphics.setPaint(paint);
            graphics.fill(path);
            if (outline != null) {
                graphics.setColor(outline);
                graphics.setStroke(OUTLINE);
                graphics.draw(path);
            }
        };
        commands.add(antialias ? command : new WholeCommand(command));
    }

    private record LineKey(Color color, double width) {
    }

    private void paintLine(List<Command> commands, TileBlock block, Layer layer, VectorTile.Layer data) {
        double zoom = block.styleZoom();
        double scale = block.vectorSize() / data.getExtent();
        double pixelRatio = block.pixelRatio();

        float opacity = getOpacity(layer, "line-opacity", zoom, null);
        if (opacity <= 0)
            return;
        boolean colorPerFeature = layer.isFeatureDependent("line-color");
        boolean widthPerFeature = layer.isFeatureDependent("line-width");
        Color color = colorPerFeature ? null : layer.getColor("line-color", zoom, null, Color.BLACK);
        double width = widthPerFeature ? 0 : layer.getNumber("line-width", zoom, null, 1);
        if (!widthPerFeature && width <= 0)
            return;
        double offset = layer.getNumber("line-offset", zoom, null, 0) * pixelRatio;

        Map<LineKey, Path2D> paths = new LinkedHashMap<>();
        for (Feature feature : data.getFeatures()) {
            if (feature.getType() == POINT || !layer.matches(zoom, feature))
                continue;
            double featureWidth = widthPerFeature ? layer.getNumber("line-width", zoom, feature, 1) : width;
            if (featureWidth <= 0)
                continue;
            Color featureColor = colorPerFeature ? layer.getColor("line-color", zoom, feature, Color.BLACK) : color;
            Path2D path = paths.computeIfAbsent(new LineKey(featureColor, featureWidth), key -> new Path2D.Float());
            if (offset != 0) {
                for (double[] line : feature.getLines(scale))
                    appendOffset(path, line, offset);
            } else
                feature.appendTo(path, scale);
        }
        if (paths.isEmpty())
            return;

        double gap = Math.max(0, layer.getNumber("line-gap-width", zoom, null, 0));
        float[] dashes = layer.getNumbers("line-dasharray", zoom, null);
        int cap = switch (layer.getString("line-cap", zoom, null, "butt")) {
            case "round" -> CAP_ROUND;
            case "square" -> CAP_SQUARE;
            default -> CAP_BUTT;
        };
        int join = switch (layer.getString("line-join", zoom, null, "miter")) {
            case "round" -> JOIN_ROUND;
            case "bevel" -> JOIN_BEVEL;
            default -> JOIN_MITER;
        };

        for (Map.Entry<LineKey, Path2D> entry : paths.entrySet()) {
            double lineWidth = entry.getKey().width() * pixelRatio;
            // round ends and corners take most of the time and cannot be seen at thin lines
            float[] dash = null;
            if (dashes != null) {
                // a dash pattern counts in line widths
                dash = new float[dashes.length];
                for (int i = 0; i < dash.length; i++)
                    dash[i] = Math.max(MINIMUM_DASH, (float) (dashes[i] * lineWidth));
            }

            Color lineColor = entry.getKey().color();
            Path2D path = entry.getValue();
            // a line on each side of a gap: one wide line, of which the gap is covered later or cut out now
            BasicStroke stroke = new BasicStroke((float) (gap * pixelRatio + (gap == 0 ? 1 : 2) * lineWidth), cap, join, MITER_LIMIT, dash, 0);
            if (gap == 0 || layer.isGapCovered()) {
                commands.add(graphics -> {
                    graphics.setColor(lineColor);
                    graphics.setComposite(AlphaComposite.SrcOver.derive(opacity));
                    graphics.setStroke(stroke);
                    graphics.draw(path);
                });
            } else
                paintEdges(commands, block, path, lineColor, stroke,
                        new BasicStroke((float) (gap * pixelRatio), cap, join, MITER_LIMIT), opacity);
        }
    }

    /**
     * Draws the wide line into an image of its own, removes the gap from it and puts the rest onto the map.
     */
    private void paintEdges(List<Command> commands, TileBlock block, Path2D path, Color color, BasicStroke outer, BasicStroke inner, float opacity) {
        // in the pixels of the image of the block; miters reach up to the limit times half the width
        Rectangle2D bounds = path.getBounds2D();
        double margin = outer.getLineWidth() / 2 * MITER_LIMIT + 1;
        Rectangle area = new Rectangle2D.Double(bounds.getX() - block.vectorOffsetX() - margin, bounds.getY() - block.vectorOffsetY() - margin,
                bounds.getWidth() + 2 * margin, bounds.getHeight() + 2 * margin).getBounds().intersection(new Rectangle(0, 0, block.size(), block.size()));
        if (area.isEmpty())
            return;

        BufferedImage image = new BufferedImage(area.width, area.height, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D edges = image.createGraphics();
        edges.setRenderingHint(KEY_ANTIALIASING, VALUE_ANTIALIAS_ON);
        edges.setRenderingHint(KEY_STROKE_CONTROL, VALUE_STROKE_PURE);
        edges.translate(-area.x - block.vectorOffsetX(), -area.y - block.vectorOffsetY());
        edges.setColor(color);
        edges.setStroke(outer);
        edges.draw(path);
        if (inner.getLineWidth() > 0) {
            edges.setComposite(AlphaComposite.DstOut);
            edges.setStroke(inner);
            edges.draw(path);
        }
        edges.dispose();

        AffineTransform transform = AffineTransform.getTranslateInstance(area.x + block.vectorOffsetX(), area.y + block.vectorOffsetY());
        commands.add(graphics -> {
            graphics.setComposite(AlphaComposite.SrcOver.derive(opacity));
            graphics.drawImage(image, transform, null);
        });
    }

    /**
     * Adds a line that runs beside the given one, with mitered or, at sharp turns, beveled corners.
     *
     * @param line   x and y by turns
     * @param offset the distance in pixels: positive to the right in the direction of the line, negative to the left
     */
    static void appendOffset(Path2D path, double[] line, double offset) {
        // without points that repeat, which have no direction
        double[] points = new double[line.length];
        int length = 0;
        for (int i = 0; i + 1 < line.length; i += 2) {
            if (length == 0 || line[i] != points[length - 2] || line[i + 1] != points[length - 1]) {
                points[length++] = line[i];
                points[length++] = line[i + 1];
            }
        }
        if (length < 4)
            return;

        // the normal of the segment before a point: to the right, as y grows downwards
        double beforeX = 0, beforeY = 0;
        for (int i = 0; i < length; i += 2) {
            double x = points[i], y = points[i + 1];
            double afterX = beforeX, afterY = beforeY;
            if (i + 2 < length) {
                double dx = points[i + 2] - x, dy = points[i + 3] - y;
                double distance = Math.hypot(dx, dy);
                afterX = -dy / distance;
                afterY = dx / distance;
            }

            if (i == 0)
                path.moveTo(x + afterX * offset, y + afterY * offset);
            else {
                double miterX = beforeX + afterX, miterY = beforeY + afterY;
                double miterLength = Math.hypot(miterX, miterY);
                // the cosine of half the angle of the turn
                double cosine = miterLength / 2;
                if (cosine * MITER_LIMIT < 1) {
                    path.lineTo(x + beforeX * offset, y + beforeY * offset);
                    path.lineTo(x + afterX * offset, y + afterY * offset);
                } else
                    path.lineTo(x + miterX / miterLength * offset / cosine, y + miterY / miterLength * offset / cosine);
            }
            beforeX = afterX;
            beforeY = afterY;
        }
    }
}
