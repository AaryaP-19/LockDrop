package in.aarya.encryptor.ui;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Suggests where to save the result, so the user usually doesn't have to type a name.
 *
 * <ul>
 *   <li>Encrypt: {@code report.pdf} becomes {@code report.pdf.enc}. The original extension is
 *       kept inside the name, so decrypting can restore it.</li>
 *   <li>Decrypt: {@code report.pdf.enc} becomes {@code report.pdf}, or
 *       {@code report (decrypted).pdf} if {@code report.pdf} already exists (usually the
 *       original), so the suggestion doesn't point at a file that is already there.</li>
 * </ul>
 * The extension is never added or changed behind the user's back; whatever they pick in the
 * "Change..." dialog is used exactly.
 */
final class OutputNames {

    static final String ENCRYPTED_SUFFIX = ".enc";
    private static final String DECRYPTED_MARKER = " (decrypted)";

    private OutputNames() {
    }

    static Path suggest(Path input, boolean encrypt) {
        return encrypt ? forEncryption(input) : forDecryption(input);
    }

    static Path forEncryption(Path input) {
        return input.resolveSibling(input.getFileName() + ENCRYPTED_SUFFIX);
    }

    static Path forDecryption(Path input) {
        String name = input.getFileName().toString();
        boolean hasSuffix = name.length() > ENCRYPTED_SUFFIX.length()
                && name.regionMatches(true, name.length() - ENCRYPTED_SUFFIX.length(),
                                      ENCRYPTED_SUFFIX, 0, ENCRYPTED_SUFFIX.length());
        String base = hasSuffix ? name.substring(0, name.length() - ENCRYPTED_SUFFIX.length()) : name;

        Path candidate = input.resolveSibling(base);
        // Without an ".enc" suffix the candidate IS the input, which exists, so we fall through
        // to the "(decrypted)" name and never suggest overwriting the input.
        if (!Files.exists(candidate)) {
            return candidate;
        }
        return input.resolveSibling(insertBeforeExtension(base, DECRYPTED_MARKER));
    }

    /** {@code "report.pdf"} becomes {@code "report (decrypted).pdf"}; {@code "notes"} becomes {@code "notes (decrypted)"}. */
    static String insertBeforeExtension(String name, String marker) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0) {
            return name + marker; // no extension, or a dot-file such as ".config"
        }
        return name.substring(0, dot) + marker + name.substring(dot);
    }
}
