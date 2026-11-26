package in.aarya.encryptor.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import in.aarya.encryptor.ui.Icons.Glyph;

import javax.swing.AbstractAction;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The large area at the top of the window: drag a file onto it, or click it to browse.
 * After a file is chosen it shows the file's name, size and whether it is encrypted.
 *
 * <p>It only reports what happened through {@link Listener}; deciding what to do with the
 * file is the window's job. Keeping it that way makes the component simple and reusable.
 */
final class DropZone extends JPanel {

    interface Listener {
        /** Called on the Swing thread with whatever was dropped (may be empty or several files). */
        void filesDropped(List<File> files);

        /** The user clicked the zone (or pressed Space/Enter on it). */
        void browseRequested();
    }

    private static final System.Logger LOG = System.getLogger(DropZone.class.getName());
    private static final int MAX_NAME_LENGTH = 48;

    private final Listener listener;
    private final JLabel iconLabel = new JLabel();
    private final JLabel titleLabel = new JLabel();
    private final JLabel detailLabel = new JLabel();
    private final JLabel hintLabel = new JLabel();

    private boolean dragOver;
    private boolean hover;

    DropZone(Listener listener) {
        super(new GridBagLayout()); // a GridBagLayout with one child centres it
        this.listener = listener;
        setOpaque(false);
        setFocusable(true); // reachable with Tab, so it also works without a mouse
        setBorder(new EmptyBorder(UIScale.scale(20), UIScale.scale(20), UIScale.scale(20), UIScale.scale(20)));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        getAccessibleContext().setAccessibleName("Choose a file: drop it here or press Space to browse");

        titleLabel.putClientProperty(FlatClientProperties.STYLE_CLASS, "h3");
        detailLabel.putClientProperty(FlatClientProperties.STYLE, "foreground: $Label.disabledForeground");
        hintLabel.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        hintLabel.putClientProperty(FlatClientProperties.STYLE, "foreground: $Label.disabledForeground");

        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        for (JLabel label : new JLabel[] {iconLabel, titleLabel, detailLabel, hintLabel}) {
            label.setAlignmentX(Component.CENTER_ALIGNMENT);
            content.add(label);
        }
        iconLabel.setBorder(new EmptyBorder(0, 0, UIScale.scale(10), 0));
        detailLabel.setBorder(new EmptyBorder(UIScale.scale(4), 0, 0, 0));
        hintLabel.setBorder(new EmptyBorder(UIScale.scale(10), 0, 0, 0));
        add(content);

        installMouseAndKeyboard();
        // A DropTarget makes this component accept drag-and-drop from Explorer/Finder.
        setDropTarget(new DropTarget(this, DnDConstants.ACTION_COPY, new FileDropHandler(), true));
        showEmpty();
    }

    void showEmpty() {
        iconLabel.setIcon(Icons.icon(Glyph.UPLOAD_FILE, 40, () -> isEnabled() ? Theme.accent() : Theme.muted()));
        titleLabel.setText("Drop a file here");
        titleLabel.setToolTipText(null);
        detailLabel.setText("or click to browse");
        hintLabel.setText("Any type of file works: documents, photos, archives...");
        repaint();
    }

    void showFile(String fileName, String details, boolean encrypted) {
        Glyph glyph = encrypted ? Glyph.LOCKED : Glyph.UNLOCKED;
        iconLabel.setIcon(Icons.icon(glyph, 40, () -> encrypted ? Theme.accent() : Theme.muted()));
        titleLabel.setText(shorten(fileName));
        titleLabel.setToolTipText(fileName); // the full name, in case it was shortened
        detailLabel.setText(details);
        hintLabel.setText("Drop another file or click to change");
        repaint();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setCursor(Cursor.getPredefinedCursor(enabled ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
        hintLabel.setVisible(enabled); // "click to change" would be misleading while disabled
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        // "Large drop zone": never smaller than this, however little text it shows.
        Dimension size = super.getPreferredSize();
        return new Dimension(Math.max(size.width, UIScale.scale(520)), Math.max(size.height, UIScale.scale(200)));
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            float stroke = UIScale.scale(1.5f);
            float arc = UIScale.scale(18f);
            RoundRectangle2D shape = new RoundRectangle2D.Float(stroke / 2, stroke / 2,
                    getWidth() - stroke, getHeight() - stroke, arc, arc);

            boolean active = isEnabled() && (dragOver || hover || isFocusOwner());
            Color accent = Theme.accent();

            // Background: the text-field colour, tinted with the accent colour when active.
            g2.setColor(UIManager.getColor("TextField.background"));
            g2.fill(shape);
            if (active) {
                g2.setColor(withAlpha(accent, dragOver ? 46 : 20));
                g2.fill(shape);
            }

            // Dashed outline: the usual visual hint that something can be dropped here.
            float dash = UIScale.scale(7f);
            g2.setStroke(new BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f,
                    new float[] {dash, dash * 0.8f}, 0f));
            g2.setColor(active ? accent : UIManager.getColor("Component.borderColor"));
            g2.draw(shape);
        } finally {
            g2.dispose();
        }
    }

    private void installMouseAndKeyboard() {
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (isEnabled() && SwingUtilities.isLeftMouseButton(e)) {
                    requestFocusInWindow();
                    listener.browseRequested();
                }
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                repaint();
            }
        });
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                repaint();
            }
        });
        AbstractAction browse = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (isEnabled()) {
                    listener.browseRequested();
                }
            }
        };
        getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "browse");
        getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "browse");
        getActionMap().put("browse", browse);
    }

    private void setDragOver(boolean dragOver) {
        if (this.dragOver != dragOver) {
            this.dragOver = dragOver;
            repaint();
        }
    }

    /** Shortens very long names in the middle, keeping the end where the extension is. */
    private static String shorten(String name) {
        if (name.length() <= MAX_NAME_LENGTH) {
            return name;
        }
        int keepEnd = 18;
        return name.substring(0, MAX_NAME_LENGTH - keepEnd - 1) + "…" + name.substring(name.length() - keepEnd);
    }

    private static Color withAlpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
    }

    private final class FileDropHandler extends DropTargetAdapter {
        @Override
        public void dragEnter(DropTargetDragEvent e) {
            checkDrag(e);
        }

        @Override
        public void dragOver(DropTargetDragEvent e) {
            checkDrag(e);
        }

        @Override
        public void dragExit(DropTargetEvent e) {
            setDragOver(false);
        }

        private void checkDrag(DropTargetDragEvent e) {
            boolean acceptable = isEnabled() && e.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            if (acceptable) {
                e.acceptDrag(DnDConstants.ACTION_COPY);
            } else {
                e.rejectDrag(); // shows the "not allowed" cursor, e.g. while a file is being processed
            }
            setDragOver(acceptable);
        }

        @Override
        public void drop(DropTargetDropEvent e) {
            setDragOver(false);
            if (!isEnabled() || !e.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                e.rejectDrop();
                return;
            }
            e.acceptDrop(DnDConstants.ACTION_COPY);
            List<File> files = new ArrayList<>();
            try {
                Object data = e.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                if (data instanceof List) {
                    for (Object item : (List<?>) data) {
                        if (item instanceof File) {
                            files.add((File) item);
                        }
                    }
                }
                e.dropComplete(true);
            } catch (UnsupportedFlavorException | IOException ex) {
                // The listener receives an empty list and tells the user the drop didn't work.
                LOG.log(System.Logger.Level.WARNING, "Could not read dropped files", ex);
                e.dropComplete(false);
            }
            // Handle the files after the drop has finished: showing a dialog while the drop is
            // still in progress would also freeze the app the file was dragged from.
            SwingUtilities.invokeLater(() -> listener.filesDropped(files));
        }
    }
}
