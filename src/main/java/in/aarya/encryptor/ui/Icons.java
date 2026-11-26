package in.aarya.encryptor.ui;

import com.formdev.flatlaf.util.UIScale;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Small icons drawn with Java2D code instead of loaded from image files.
 *
 * <p>Why: the old app referenced logo.GIF and wait.GIF, which didn't exist, so nothing showed.
 * Drawn icons can't go missing, stay sharp at any screen scaling, and are coloured at paint
 * time, so they follow the light/dark theme automatically.
 */
final class Icons {

    enum Glyph { UPLOAD_FILE, LOCKED, UNLOCKED, MOON, SUN }

    private static final Color APP_ICON_BACKGROUND = new Color(0x2675BF);

    private Icons() {
    }

    /** An icon whose colour is asked for each time it is painted. */
    static Icon icon(Glyph glyph, int size, Supplier<Color> color) {
        return new GlyphIcon(glyph, size, color);
    }

    /** The window/taskbar icon in several sizes; the OS picks the best one. */
    static List<Image> appIcons() {
        List<Image> images = new ArrayList<>();
        for (int size : new int[] {16, 20, 24, 32, 40, 48, 64, 128, 256}) {
            BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                float arc = size * 0.35f;
                g.setColor(APP_ICON_BACKGROUND);
                g.fill(new RoundRectangle2D.Float(0, 0, size, size, arc, arc));
                float inner = size * 0.74f;
                float offset = (size - inner) / 2f;
                g.translate(offset, offset - size * 0.02f);
                paint(g, Glyph.LOCKED, inner, Color.WHITE);
            } finally {
                g.dispose(); // Graphics objects hold native resources; always release them
            }
            images.add(image);
        }
        return images;
    }

    /** Paints a glyph designed on a 24 x 24 grid, scaled to {@code size} pixels. */
    static void paint(Graphics2D graphics, Glyph glyph, float size, Color color) {
        // Work on a copy so the scale/stroke changes don't leak to the caller's Graphics.
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.scale(size / 24f, size / 24f);
            g.setColor(color);
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (glyph) {
                case LOCKED:
                    g.fill(lockBody());
                    g.draw(shackle(false));
                    break;
                case UNLOCKED:
                    g.fill(lockBody());
                    g.draw(shackle(true));
                    break;
                case UPLOAD_FILE:
                    paintUploadFile(g);
                    break;
                case MOON:
                    Area moon = new Area(new Ellipse2D.Float(4, 4, 16, 16));
                    moon.subtract(new Area(new Ellipse2D.Float(9.5f, 1f, 15, 15)));
                    g.fill(moon);
                    break;
                case SUN:
                    paintSun(g);
                    break;
                default:
                    throw new IllegalArgumentException("Unknown glyph " + glyph);
            }
        } finally {
            g.dispose();
        }
    }

    private static Shape lockBody() {
        Area body = new Area(new RoundRectangle2D.Float(4.5f, 10.5f, 15f, 10.5f, 4f, 4f));
        // Cut out a keyhole (a circle plus a short slot).
        body.subtract(new Area(new Ellipse2D.Float(10.6f, 13.2f, 2.8f, 2.8f)));
        body.subtract(new Area(new RoundRectangle2D.Float(11.3f, 14.8f, 1.4f, 3.4f, 1.4f, 1.4f)));
        return body;
    }

    private static Shape shackle(boolean open) {
        // Open lock: the shackle is lifted, so its right leg no longer reaches the body.
        float top = open ? 4.5f : 7.5f;
        Path2D path = new Path2D.Float();
        path.moveTo(8, 10.5f);
        path.lineTo(8, top);
        path.append(new Arc2D.Float(8, top - 4, 8, 8, 180, -180, Arc2D.OPEN), true);
        path.lineTo(16, open ? top + 2 : 10.5f);
        return path;
    }

    private static void paintUploadFile(Graphics2D g) {
        Path2D page = new Path2D.Float();
        page.moveTo(14, 3);
        page.lineTo(7, 3);
        page.quadTo(5, 3, 5, 5);
        page.lineTo(5, 19);
        page.quadTo(5, 21, 7, 21);
        page.lineTo(17, 21);
        page.quadTo(19, 21, 19, 19);
        page.lineTo(19, 8);
        page.closePath();
        g.draw(page);

        Path2D fold = new Path2D.Float();
        fold.moveTo(14, 3);
        fold.lineTo(14, 8);
        fold.lineTo(19, 8);
        g.draw(fold);

        Path2D arrow = new Path2D.Float();
        arrow.moveTo(12, 18);
        arrow.lineTo(12, 11.5f);
        arrow.moveTo(9.5f, 14);
        arrow.lineTo(12, 11.5f);
        arrow.lineTo(14.5f, 14);
        g.draw(arrow);
    }

    private static void paintSun(Graphics2D g) {
        g.draw(new Ellipse2D.Float(8, 8, 8, 8));
        for (int i = 0; i < 8; i++) {
            double angle = Math.toRadians(i * 45);
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            g.draw(new Line2D.Double(12 + cos * 6.8, 12 + sin * 6.8, 12 + cos * 9.3, 12 + sin * 9.3));
        }
    }

    private static final class GlyphIcon implements Icon {
        private final Glyph glyph;
        private final int size;
        private final Supplier<Color> color;

        GlyphIcon(Glyph glyph, int size, Supplier<Color> color) {
            this.glyph = glyph;
            this.size = size;
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.translate(x, y);
                paint(g2, glyph, getIconWidth(), color.get());
            } finally {
                g2.dispose();
            }
        }

        // UIScale applies FlatLaf's scale factor (e.g. a larger font setting), so icons
        // grow together with the text.
        @Override
        public int getIconWidth() {
            return UIScale.scale(size);
        }

        @Override
        public int getIconHeight() {
            return UIScale.scale(size);
        }
    }
}
