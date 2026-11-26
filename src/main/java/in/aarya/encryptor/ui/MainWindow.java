package in.aarya.encryptor.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import in.aarya.encryptor.crypto.CryptoException;
import in.aarya.encryptor.crypto.FileCipher;
import in.aarya.encryptor.ui.CipherWorker.Operation;
import in.aarya.encryptor.ui.Icons.Glyph;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * The application window. It builds the UI, keeps track of the current state (chosen file,
 * mode, output path, running operation) and reacts to the user. All the cryptography lives
 * in {@link FileCipher}; this class only decides <em>when</em> to call it.
 *
 * <p>Every method here runs on the Swing Event Dispatch Thread (EDT). The slow work runs in
 * a {@link CipherWorker} so the window never freezes.
 *
 * <p>The class <em>uses</em> a JFrame instead of extending it ("composition over
 * inheritance"): it only exposes what the rest of the app needs, not JFrame's hundreds of
 * methods.
 */
public final class MainWindow {

    private static final System.Logger LOG = System.getLogger(MainWindow.class.getName());
    private static final String APP_NAME = "LockDrop"; // window title and header text
    private static final String CARD_IDLE = "idle";
    private static final String CARD_BUSY = "busy";

    private final JFrame frame = new JFrame(APP_NAME);
    private final DropZone dropZone = new DropZone(new DropZone.Listener() {
        @Override
        public void filesDropped(List<File> files) {
            onFilesDropped(files);
        }

        @Override
        public void browseRequested() {
            browseForFile();
        }
    });
    private final JRadioButton encryptRadio = new JRadioButton("Encrypt");
    private final JRadioButton decryptRadio = new JRadioButton("Decrypt");
    private final JLabel passwordLabel = new JLabel("Password");
    private final JPasswordField passwordField = new JPasswordField(24);
    private final JLabel confirmLabel = new JLabel("Confirm");
    private final JPasswordField confirmField = new JPasswordField(24);
    private final JLabel strengthLabel = new JLabel("Strength");
    private final StrengthMeter strengthMeter = new StrengthMeter();
    private final JLabel outputLabel = new JLabel("Save to");
    private final JTextField outputField = new JTextField();
    private final JButton changeOutputButton = new JButton("Change…");
    private final JLabel messageLabel = new JLabel(" ");
    private final JButton actionButton = new JButton("Encrypt file");
    private final JButton themeButton = new JButton();
    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private final JLabel progressLabel = new JLabel(" ");
    private final JButton cancelButton = new JButton("Cancel");
    private final CardLayout bottomCards = new CardLayout();
    private final JPanel bottomPanel = new JPanel(bottomCards);

    // ---- State -------------------------------------------------------------------------
    private Path selectedFile;              // null until the user picks a file
    private boolean selectedLooksEncrypted;
    private Path outputFile;                // where the result will be saved
    private CipherWorker worker;            // non-null while an operation is running
    private boolean closeWhenFinished;      // the user chose "Stop and close"
    private String noticeText;              // a one-off message, e.g. "Cancelled"
    private File lastFolder;                // file dialogs reopen where the user last was

    public MainWindow() {
        // We decide ourselves what happens on close, so we can ask first while working.
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                requestClose();
            }
        });
        frame.setIconImages(Icons.appIcons());

        JPanel content = new JPanel(new BorderLayout(0, gap(18)));
        content.setBorder(BorderFactory.createEmptyBorder(gap(20), gap(24), gap(20), gap(24)));
        content.add(buildHeader(), BorderLayout.NORTH);
        content.add(buildCenter(), BorderLayout.CENTER);
        content.add(buildBottom(), BorderLayout.SOUTH);
        frame.setContentPane(content);

        wireEvents();
        updateState();

        frame.pack();                           // size the window to fit its contents...
        frame.setMinimumSize(frame.getSize());  // ...and never let it shrink below that
        frame.setLocationRelativeTo(null);      // centre it on the screen
    }

    public void show() {
        frame.setVisible(true);
        dropZone.requestFocusInWindow();
    }

    // ------------------------------------------------------------------------------------
    // Building the UI
    // ------------------------------------------------------------------------------------

    private JComponent buildHeader() {
        JLabel title = new JLabel(APP_NAME);
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h1");
        JLabel subtitle = new JLabel("Protect any file with a password, using AES-256 encryption.");
        // A style (not a fixed colour) so FlatLaf re-applies it when the theme changes.
        subtitle.putClientProperty(FlatClientProperties.STYLE, "foreground: $Label.disabledForeground");

        JPanel text = new JPanel();
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(title);
        text.add(subtitle);

        themeButton.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        updateThemeButton();
        JPanel buttonHolder = new JPanel(new BorderLayout());
        buttonHolder.add(themeButton, BorderLayout.NORTH); // keeps the button at the top, not stretched

        JPanel header = new JPanel(new BorderLayout(gap(12), 0));
        header.add(text, BorderLayout.CENTER);
        header.add(buttonHolder, BorderLayout.EAST);
        return header;
    }

    private JComponent buildCenter() {
        // The drop zone gets any extra space when the window is resized; the form stays compact.
        JPanel center = new JPanel(new BorderLayout(0, gap(18)));
        center.add(dropZone, BorderLayout.CENTER);
        center.add(buildForm(), BorderLayout.SOUTH);
        return center;
    }

    private JComponent buildForm() {
        ButtonGroup modes = new ButtonGroup(); // only one of the two can be selected
        modes.add(encryptRadio);
        modes.add(decryptRadio);
        encryptRadio.setSelected(true);
        encryptRadio.setMnemonic(KeyEvent.VK_E); // Alt+E
        decryptRadio.setMnemonic(KeyEvent.VK_D); // Alt+D
        JPanel modePanel = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        modePanel.add(encryptRadio);
        modePanel.add(Box.createHorizontalStrut(gap(16)));
        modePanel.add(decryptRadio);

        passwordField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Enter a password");
        confirmField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Type the same password again");
        outputField.setEditable(false); // changed only through "Change...", so it is always valid
        outputField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Choose a file first");

        // Labels linked to their fields: screen readers announce them, and Alt+letter jumps there.
        passwordLabel.setLabelFor(passwordField);
        passwordLabel.setDisplayedMnemonic(KeyEvent.VK_P);
        confirmLabel.setLabelFor(confirmField);
        confirmLabel.setDisplayedMnemonic(KeyEvent.VK_C);
        outputLabel.setLabelFor(changeOutputButton);
        outputLabel.setDisplayedMnemonic(KeyEvent.VK_S);

        JPanel outputRow = new JPanel(new BorderLayout(gap(8), 0));
        outputRow.add(outputField, BorderLayout.CENTER);
        outputRow.add(changeOutputButton, BorderLayout.EAST);

        JPanel form = new JPanel(new GridBagLayout());
        int row = 0;
        addRow(form, row++, new JLabel("Mode"), modePanel);
        addRow(form, row++, passwordLabel, passwordField);
        addRow(form, row++, confirmLabel, confirmField);
        addRow(form, row++, strengthLabel, strengthMeter);
        addRow(form, row, outputLabel, outputRow);
        return form;
    }

    /** One form row: a label in the left column, the field filling the right column. */
    private static void addRow(JPanel form, int row, JComponent label, JComponent field) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row;
        c.anchor = GridBagConstraints.LINE_START;
        c.insets = new Insets(row == 0 ? 0 : gap(10), 0, 0, gap(14));
        c.gridx = 0;
        form.add(label, c);

        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(row == 0 ? 0 : gap(10), 0, 0, 0);
        form.add(field, c);
    }

    private JComponent buildBottom() {
        actionButton.putClientProperty(FlatClientProperties.STYLE, "font: +1 bold");
        actionButton.setMargin(new Insets(gap(6), gap(22), gap(6), gap(22)));

        // Idle: a message on the left and the one main button on the right.
        JPanel idle = new JPanel(new BorderLayout(gap(12), 0));
        idle.add(messageLabel, BorderLayout.CENTER);
        idle.add(actionButton, BorderLayout.EAST);

        // Busy: progress text and bar, with Cancel on the right.
        JPanel progressColumn = new JPanel(new BorderLayout(0, gap(6)));
        progressColumn.add(progressLabel, BorderLayout.NORTH);
        progressColumn.add(progressBar, BorderLayout.CENTER);
        JPanel busy = new JPanel(new BorderLayout(gap(12), 0));
        busy.add(progressColumn, BorderLayout.CENTER);
        busy.add(cancelButton, BorderLayout.EAST);

        bottomPanel.add(idle, CARD_IDLE);
        bottomPanel.add(busy, CARD_BUSY);
        return bottomPanel;
    }

    private void wireEvents() {
        encryptRadio.addActionListener(e -> onModeChanged());
        decryptRadio.addActionListener(e -> onModeChanged());
        DocumentListener passwordChanged = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                onInputChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onInputChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onInputChanged();
            }
        };
        passwordField.getDocument().addDocumentListener(passwordChanged);
        confirmField.getDocument().addDocumentListener(passwordChanged);
        changeOutputButton.addActionListener(e -> chooseOutputFile());
        actionButton.addActionListener(e -> startOperation());
        cancelButton.addActionListener(e -> cancelOperation());
        themeButton.addActionListener(e -> {
            Theme.toggle();
            updateThemeButton();
            updateState(); // recolour messages for the new theme
        });
        // Pressing Enter in a password field clicks the main button (when it is enabled).
        frame.getRootPane().setDefaultButton(actionButton);
    }

    // ------------------------------------------------------------------------------------
    // Choosing files
    // ------------------------------------------------------------------------------------

    private void onFilesDropped(List<File> files) {
        if (files.isEmpty()) {
            showError("Can't use that", "The dropped item couldn't be read as a file.");
        } else if (files.size() > 1) {
            showError("One file at a time",
                    "Please drop a single file.\nTo protect several files, put them in a .zip file first.");
        } else {
            selectFile(files.get(0).toPath());
        }
    }

    private void browseForFile() {
        // A new chooser each time, so it always matches the current light/dark theme.
        JFileChooser chooser = new JFileChooser(lastFolder);
        chooser.setDialogTitle("Choose a file to encrypt or decrypt");
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            lastFolder = chooser.getCurrentDirectory();
            selectFile(chooser.getSelectedFile().toPath());
        }
    }

    private void selectFile(Path path) {
        if (worker != null) {
            return; // the drop zone is disabled while working; this is just a safety net
        }
        if (Files.isDirectory(path)) {
            showError("That's a folder",
                    "Folders can't be encrypted directly.\nPut the folder in a .zip file first, then encrypt the .zip.");
            return;
        }
        if (!Files.isRegularFile(path)) {
            showError("File not found", "\"" + path + "\" could not be found.");
            return;
        }
        long size;
        boolean encrypted;
        try {
            size = Files.size(path);
            encrypted = FileCipher.looksEncrypted(path);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Could not inspect " + path, e);
            showError("Can't open the file",
                    "\"" + path.getFileName() + "\" could not be read.\nIt may be open in another program, "
                    + "or you may not have permission.");
            return;
        }

        selectedFile = path.toAbsolutePath().normalize();
        selectedLooksEncrypted = encrypted;
        lastFolder = selectedFile.getParent().toFile();
        dropZone.showFile(selectedFile.getFileName().toString(),
                FileSizes.format(size) + "  ·  " + (encrypted ? "Encrypted" : "Not encrypted"), encrypted);

        // Pick the mode automatically; the user can still switch with the radio buttons.
        (encrypted ? decryptRadio : encryptRadio).setSelected(true);
        noticeText = null;
        suggestOutputFile();
        updateState();
        passwordField.requestFocusInWindow();
    }

    private void suggestOutputFile() {
        outputFile = selectedFile == null ? null : OutputNames.suggest(selectedFile, isEncryptMode());
        showOutputPath();
    }

    private void showOutputPath() {
        outputField.setText(outputFile == null ? "" : outputFile.toString());
        outputField.setCaretPosition(outputField.getText().length()); // show the end: the file name
        outputField.setToolTipText(outputFile == null ? null : outputFile.toString());
    }

    private void chooseOutputFile() {
        if (outputFile == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser(outputFile.getParent().toFile());
        chooser.setDialogTitle(isEncryptMode() ? "Save the encrypted file as" : "Save the decrypted file as");
        chooser.setSelectedFile(outputFile.toFile());
        if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) {
            return; // cancelled: change nothing (the old app wrote a file even then)
        }
        Path chosen = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        if (chosen.equals(selectedFile)) {
            showError("Choose a different file",
                    "The result can't be saved over the file you are " + (isEncryptMode() ? "encrypting" : "decrypting")
                    + ".\nPlease choose another name.");
            return;
        }
        // The name is used exactly as chosen; no extension is added behind the user's back.
        outputFile = chosen;
        showOutputPath();
        updateState();
    }

    // ------------------------------------------------------------------------------------
    // Keeping the UI consistent with the state
    // ------------------------------------------------------------------------------------

    private boolean isEncryptMode() {
        return encryptRadio.isSelected();
    }

    private void onModeChanged() {
        noticeText = null;
        suggestOutputFile();
        updateState();
    }

    private void onInputChanged() {
        noticeText = null;
        updateState();
    }

    /**
     * Brings every component in line with the current state. Calling one method after every
     * change is simpler and less error-prone than updating components piece by piece.
     */
    private void updateState() {
        boolean busy = worker != null;
        boolean encrypt = isEncryptMode();
        boolean hasFile = selectedFile != null;

        // Lock the inputs while working, so nothing changes under the running operation.
        dropZone.setEnabled(!busy);
        encryptRadio.setEnabled(!busy && hasFile);
        decryptRadio.setEnabled(!busy && hasFile);
        passwordField.setEnabled(!busy);
        confirmField.setEnabled(!busy);
        changeOutputButton.setEnabled(!busy && hasFile);

        // "Confirm" and the strength meter only matter when choosing a new password.
        confirmLabel.setVisible(encrypt);
        confirmField.setVisible(encrypt);
        strengthLabel.setVisible(encrypt);
        strengthMeter.setVisible(encrypt);
        actionButton.setText(encrypt ? "Encrypt file" : "Decrypt file");

        // getPassword() returns a copy; wipe it when done (see the finally block).
        char[] password = passwordField.getPassword();
        char[] confirm = confirmField.getPassword();
        try {
            strengthMeter.setStrength(password.length == 0 ? null : PasswordStrength.of(password));
            boolean mismatch = encrypt && confirmMismatch(password, confirm);
            confirmField.putClientProperty(FlatClientProperties.OUTLINE,
                    mismatch ? FlatClientProperties.OUTLINE_ERROR : null);

            Status status = evaluate(encrypt, hasFile, password, confirm, mismatch);
            actionButton.setEnabled(!busy && status.ready);
            String text = noticeText != null ? noticeText : status.text;
            messageLabel.setText(text.isEmpty() ? " " : text);
            messageLabel.setForeground(status.error && noticeText == null ? Theme.error() : Theme.muted());
        } finally {
            Arrays.fill(password, '\0');
            Arrays.fill(confirm, '\0');
        }
    }

    /** What the message line should say, and whether the main button may be pressed. */
    private static final class Status {
        final String text;
        final boolean error;
        final boolean ready;

        Status(String text, boolean error, boolean ready) {
            this.text = text;
            this.error = error;
            this.ready = ready;
        }
    }

    private Status evaluate(boolean encrypt, boolean hasFile, char[] password, char[] confirm, boolean mismatch) {
        if (!hasFile) {
            return new Status("Choose a file to get started.", false, false);
        }
        if (!encrypt) {
            if (!selectedLooksEncrypted) {
                return new Status("This file wasn't encrypted with this app.", true, false);
            }
            if (password.length == 0) {
                return new Status("Enter the password used to encrypt this file.", false, false);
            }
            return new Status("Ready to decrypt.", false, true);
        }
        if (password.length == 0) {
            return new Status("Choose a password. It can't be recovered if forgotten.", false, false);
        }
        if (password.length < PasswordStrength.MIN_LENGTH) {
            return new Status("Use at least " + PasswordStrength.MIN_LENGTH + " characters.", true, false);
        }
        if (mismatch) {
            return new Status("The passwords don't match.", true, false);
        }
        if (confirm.length < password.length) {
            return new Status("Type the password again to confirm it.", false, false);
        }
        if (selectedLooksEncrypted) {
            return new Status("Note: this file is already encrypted.", false, true);
        }
        return new Status("Ready. Remember the password: it can't be recovered.", false, true);
    }

    /** True if the confirmation is wrong; a correct beginning while still typing is not an error. */
    private static boolean confirmMismatch(char[] password, char[] confirm) {
        if (confirm.length == 0) {
            return false;
        }
        if (confirm.length < password.length) {
            return !Arrays.equals(confirm, 0, confirm.length, password, 0, confirm.length);
        }
        return !Arrays.equals(password, confirm);
    }

    private void updateThemeButton() {
        boolean dark = Theme.isDark();
        // Shows what clicking will switch TO.
        themeButton.setText(dark ? "Light mode" : "Dark mode");
        themeButton.setIcon(Icons.icon(dark ? Glyph.SUN : Glyph.MOON, 16, Theme::foreground));
        themeButton.setToolTipText(dark ? "Switch to the light theme" : "Switch to the dark theme");
    }

    // ------------------------------------------------------------------------------------
    // Running the operation
    // ------------------------------------------------------------------------------------

    private void startOperation() {
        if (worker != null || !actionButton.isEnabled()) {
            return;
        }
        boolean encrypt = isEncryptMode();
        if (Files.exists(outputFile) && !confirmReplace(outputFile)) {
            return;
        }

        // getPassword() gives us a fresh copy; the worker wipes it once it is done.
        char[] password = passwordField.getPassword();
        worker = new CipherWorker(encrypt ? Operation.ENCRYPT : Operation.DECRYPT,
                selectedFile, outputFile, password, new WorkerListener());

        // The key derivation (600,000 rounds) takes a moment before any progress is made,
        // so show a moving "indeterminate" bar until the first real progress arrives.
        progressBar.setIndeterminate(true);
        progressBar.setValue(0);
        progressLabel.setText(encrypt ? "Preparing the encryption key…" : "Checking the password…");
        cancelButton.setText("Cancel");
        cancelButton.setEnabled(true);
        bottomCards.show(bottomPanel, CARD_BUSY);
        updateState();
        cancelButton.requestFocusInWindow();
        worker.execute();
    }

    private boolean confirmReplace(Path file) {
        Object[] options = {"Replace", "Cancel"};
        int choice = JOptionPane.showOptionDialog(frame,
                "\"" + file.getFileName() + "\" already exists in this folder.\nDo you want to replace it?",
                "Replace file?", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                options, options[1]); // "Cancel" is the default, because replacing can't be undone
        return choice == 0;
    }

    private void cancelOperation() {
        if (worker == null) {
            return;
        }
        worker.requestCancel();
        cancelButton.setEnabled(false);
        cancelButton.setText("Stopping…");
        progressLabel.setText("Stopping…");
    }

    /** Receives the worker's callbacks; all of them run on the EDT. */
    private final class WorkerListener implements CipherWorker.Listener {
        @Override
        public void progress(long done, long total) {
            if (worker == null) {
                // SwingWorker doesn't promise that every progress update arrives before done(),
                // so a late one can show up after the operation has finished. Ignore it.
                return;
            }
            int percent = total <= 0 ? 100 : (int) Math.min(100, done * 100 / total);
            progressBar.setIndeterminate(false);
            progressBar.setValue(percent);
            if (cancelButton.isEnabled()) { // don't overwrite "Stopping..."
                String verb = worker.operation() == Operation.ENCRYPT ? "Encrypting" : "Decrypting";
                progressLabel.setText(verb + "… " + percent + "%   (" + FileSizes.format(done)
                        + " of " + FileSizes.format(total) + ")");
            }
        }

        @Override
        public void succeeded() {
            boolean encrypted = worker.operation() == Operation.ENCRYPT;
            Path savedTo = outputFile;
            finishOperation();
            // Success: forget the password, so it isn't left sitting in the window.
            passwordField.setText("");
            confirmField.setText("");
            if (!closeIfRequested()) {
                showSuccess(encrypted, savedTo);
            }
        }

        @Override
        public void cancelled() {
            finishOperation();
            if (!closeIfRequested()) {
                noticeText = "Cancelled. No file was written.";
                updateState();
            }
        }

        @Override
        public void failed(Throwable error) {
            finishOperation();
            if (closeIfRequested()) {
                return;
            }
            if (error instanceof CryptoException) {
                CryptoException ce = (CryptoException) error;
                showError(titleFor(ce.getReason()), ce.getMessage());
                if (ce.getReason() == CryptoException.Reason.WRONG_PASSWORD_OR_DAMAGED) {
                    // Make retyping easy: select the old password so typing replaces it.
                    passwordField.selectAll();
                    passwordField.requestFocusInWindow();
                }
            } else {
                // A bug or an unexpected problem: log the details, but still tell the user.
                LOG.log(Level.ERROR, "Unexpected error during operation", error);
                showError("Something went wrong", "An unexpected error occurred:\n" + error);
            }
        }
    }

    private void finishOperation() {
        worker = null;
        bottomCards.show(bottomPanel, CARD_IDLE);
        updateState();
    }

    private static String titleFor(CryptoException.Reason reason) {
        switch (reason) {
            case WRONG_PASSWORD_OR_DAMAGED:
                return "Couldn't decrypt";
            case NOT_ENCRYPTED:
                return "Not an encrypted file";
            case UNSUPPORTED_FORMAT:
                return "Unsupported file";
            case SAME_FILE:
                return "Choose a different file";
            case IO_ERROR:
                return "File problem";
            default:
                return "Encryption not available";
        }
    }

    private void showSuccess(boolean encrypted, Path savedTo) {
        String message = (encrypted ? "The file was encrypted." : "The file was decrypted.")
                + "\n\nSaved as:  " + savedTo.getFileName()
                + "\nFolder:  " + savedTo.getParent()
                + (encrypted ? "\n\nThe original file was not changed or deleted.\n"
                               + "Keep the password safe: without it the encrypted file can't be opened." : "");
        Object[] options = {"Open folder", "Close"};
        int choice = JOptionPane.showOptionDialog(frame, message, "Done", JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE, null, options, options[1]);
        if (choice == 0) {
            openFolder(savedTo.getParent());
        }
    }

    private void openFolder(Path folder) {
        try {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                showError("Can't open the folder", "Opening folders isn't supported here.\nThe file is in:\n" + folder);
                return;
            }
            Desktop.getDesktop().open(folder.toFile());
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "Could not open folder " + folder, e);
            showError("Can't open the folder", "The folder could not be opened.\nThe file is in:\n" + folder);
        }
    }

    private void showError(String title, String message) {
        JOptionPane.showMessageDialog(frame, message, title, JOptionPane.ERROR_MESSAGE);
    }

    // ------------------------------------------------------------------------------------
    // Closing
    // ------------------------------------------------------------------------------------

    private void requestClose() {
        if (worker == null) {
            frame.dispose(); // the last window is gone, so Java ends the program normally
            return;
        }
        String doing = worker.operation() == Operation.ENCRYPT ? "encrypted" : "decrypted";
        Object[] options = {"Stop and close", "Keep working"};
        int choice = JOptionPane.showOptionDialog(frame,
                "A file is still being " + doing + ".\nIf you close now, it will be stopped and no file will be saved.",
                "Stop and close?", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                options, options[1]);
        if (choice == 0) {
            // Don't close right away: let the worker delete its temporary file first.
            // The window closes in the worker callback (see closeIfRequested).
            closeWhenFinished = true;
            cancelOperation();
        }
    }

    private boolean closeIfRequested() {
        if (closeWhenFinished) {
            frame.dispose();
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------------------------

    /** Spacing in pixels, scaled by FlatLaf so the layout grows with larger fonts. */
    private static int gap(int pixels) {
        return UIScale.scale(pixels);
    }
}
