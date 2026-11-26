package in.aarya.encryptor.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * Four coloured bars plus a word (Weak / Fair / Good / Strong). The word matters: colour
 * alone would not work for colour-blind users.
 */
final class StrengthMeter extends JPanel {

    private static final int BAR_COUNT = PasswordStrength.values().length;

    private final Bars bars = new Bars();
    private final JLabel label = new JLabel(" ");
    private PasswordStrength strength; // null while the password field is empty

    StrengthMeter() {
        super(new BorderLayout(UIScale.scale(10), 0));
        setOpaque(false);
        label.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        // Fixed-width bars on the left, so the bars don't jump when the word changes length.
        add(bars, BorderLayout.WEST);
        add(label, BorderLayout.CENTER);
    }

    void setStrength(PasswordStrength strength) {
        this.strength = strength;
        label.setText(strength == null ? " " : strength.label());
        label.setForeground(strength == null ? null : Theme.strength(strength));
        bars.repaint();
    }

    private final class Bars extends JComponent {
        @Override
        public Dimension getPreferredSize() {
            return new Dimension(UIScale.scale(160), UIScale.scale(14));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                float gap = UIScale.scale(4f);
                float height = UIScale.scale(6f);
                float y = (getHeight() - height) / 2f;
                float width = (getWidth() - gap * (BAR_COUNT - 1)) / BAR_COUNT;
                int filled = strength == null ? 0 : strength.ordinal() + 1;
                Color empty = UIManager.getColor("Component.borderColor");
                for (int i = 0; i < BAR_COUNT; i++) {
                    g2.setColor(i < filled ? Theme.strength(strength) : empty);
                    g2.fill(new RoundRectangle2D.Float(i * (width + gap), y, width, height, height, height));
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
