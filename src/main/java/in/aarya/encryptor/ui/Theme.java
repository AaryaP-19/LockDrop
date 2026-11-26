package in.aarya.encryptor.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.UIManager;
import java.awt.Color;
import java.util.Map;

/** Light/dark theme handling, plus a few colours that FlatLaf doesn't define. */
public final class Theme {

    private Theme() {
    }

    /** Sets up FlatLaf. Call once at startup, before any window is created. */
    public static void install(boolean dark) {
        // "Extra defaults" are FlatLaf's way to tweak its look; they stay in effect when
        // switching between light and dark later.
        FlatLaf.setGlobalExtraDefaults(Map.of(
                "PasswordField.showRevealButton", "true", // the eye icon to show/hide the password
                "Component.arc", "10",                     // slightly rounder fields and buttons
                "Button.arc", "10",
                "TextComponent.arc", "10",
                "ProgressBar.arc", "10"));
        setLookAndFeel(dark);
    }

    /** Switches between light and dark while the app is running. */
    public static void toggle() {
        setLookAndFeel(!isDark());
        // Existing components keep their old colours until told to refresh.
        FlatLaf.updateUI();
    }

    public static boolean isDark() {
        return FlatLaf.isLafDark();
    }

    private static void setLookAndFeel(boolean dark) {
        if (dark) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }
    }

    // Colours are looked up each time (not stored in fields), so they follow theme changes.

    static Color accent() {
        Color color = UIManager.getColor("Component.accentColor");
        return color != null ? color : new Color(0x2675BF);
    }

    static Color muted() {
        Color color = UIManager.getColor("Label.disabledForeground");
        return color != null ? color : Color.GRAY;
    }

    static Color foreground() {
        Color color = UIManager.getColor("Label.foreground");
        return color != null ? color : Color.BLACK;
    }

    static Color error() {
        return isDark() ? new Color(0xFF7B72) : new Color(0xC62828);
    }

    static Color success() {
        return isDark() ? new Color(0x6CCB79) : new Color(0x2E7D32);
    }

    static Color strength(PasswordStrength strength) {
        boolean dark = isDark();
        switch (strength) {
            case WEAK:
                return dark ? new Color(0xF2555A) : new Color(0xD93A3F);
            case FAIR:
                return dark ? new Color(0xF0A64A) : new Color(0xE07B00);
            case GOOD:
                return dark ? new Color(0xC2CC4E) : new Color(0x8A9F1A);
            default:
                return dark ? new Color(0x5CC77A) : new Color(0x2E9E4F);
        }
    }
}
