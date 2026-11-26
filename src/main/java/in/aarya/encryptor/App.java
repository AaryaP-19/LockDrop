package in.aarya.encryptor;

import in.aarya.encryptor.ui.MainWindow;
import in.aarya.encryptor.ui.Theme;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.lang.System.Logger.Level;
import java.util.concurrent.atomic.AtomicBoolean;

/** Entry point of the File Encryptor desktop app. */
public final class App {

    private static final System.Logger LOG = System.getLogger(App.class.getName());

    private App() {
    }

    public static void main(String[] args) {
        installLastResortErrorHandler();

        // Swing is not thread-safe: every UI object must be created and used on the Event
        // Dispatch Thread (EDT). invokeLater queues this code to run there.
        SwingUtilities.invokeLater(() -> {
            Theme.install(false); // start in the light theme; the header button switches
            new MainWindow().show();
        });
    }

    /**
     * Expected problems (wrong password, missing file, ...) are handled where they happen.
     * This catches anything nobody expected (a bug), so it is logged and the user is told,
     * instead of the error silently disappearing.
     */
    private static void installLastResortErrorHandler() {
        AtomicBoolean dialogShown = new AtomicBoolean(); // show at most one dialog, never a flood
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            LOG.log(Level.ERROR, "Unexpected error on thread " + thread.getName(), error);
            if (dialogShown.compareAndSet(false, true)) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null,
                        "Something unexpected went wrong:\n" + error
                        + "\n\nThe app may not work correctly. Please restart it.",
                        "File Encryptor", JOptionPane.ERROR_MESSAGE));
            }
        });
    }
}
