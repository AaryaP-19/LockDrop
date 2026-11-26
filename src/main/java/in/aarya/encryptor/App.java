package in.aarya.encryptor;

import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Entry point. Temporary placeholder while the project is being rebuilt step by step;
 * the real window is added in step 3.
 */
public final class App {

    private App() {
    }

    public static void main(String[] args) {
        // All Swing work must happen on the Event Dispatch Thread (EDT).
        SwingUtilities.invokeLater(() -> {
            FlatLightLaf.setup();
            JOptionPane.showMessageDialog(null, "File Encryptor: rebuild in progress.");
        });
    }
}
