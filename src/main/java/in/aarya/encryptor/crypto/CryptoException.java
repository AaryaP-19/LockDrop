package in.aarya.encryptor.crypto;

/**
 * Thrown when a file can't be encrypted or decrypted.
 *
 * <p>The message is always written for the person using the app (plain language, no stack
 * traces), so the UI can show {@link #getMessage()} directly. The technical cause, if any, is
 * kept as {@link #getCause()} for logging and debugging.
 *
 * <p>This is a <em>checked</em> exception (it extends {@code Exception}, not
 * {@code RuntimeException}) so the compiler forces every caller to decide what to do when
 * something goes wrong, instead of failures being silently ignored.
 */
public class CryptoException extends Exception {

    private static final long serialVersionUID = 1L;

    /** What kind of problem happened. Lets callers (and tests) react without parsing text. */
    public enum Reason {
        /** The password is wrong, or the encrypted data was changed, cut short or extended. */
        WRONG_PASSWORD_OR_DAMAGED,
        /** The input doesn't start with this app's file signature. */
        NOT_ENCRYPTED,
        /** The header uses a version or setting this app does not accept. */
        UNSUPPORTED_FORMAT,
        /** Input and output point to the same file; continuing would destroy the input. */
        SAME_FILE,
        /** Reading or writing a file failed (missing file, no permission, disk full, ...). */
        IO_ERROR,
        /** This Java installation lacks AES-GCM or PBKDF2 (should never happen on Java 11+). */
        CRYPTO_UNAVAILABLE
    }

    /**
     * The single message used for both "wrong password" and "file was modified". AES-GCM
     * cannot tell these apart, and giving different answers would leak information.
     */
    public static final String WRONG_PASSWORD_MESSAGE =
            "Wrong password, or the file has been changed or damaged.";

    private final Reason reason;

    public CryptoException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public CryptoException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }

    static CryptoException wrongPasswordOrDamaged(Throwable cause) {
        return new CryptoException(Reason.WRONG_PASSWORD_OR_DAMAGED, WRONG_PASSWORD_MESSAGE, cause);
    }
}
