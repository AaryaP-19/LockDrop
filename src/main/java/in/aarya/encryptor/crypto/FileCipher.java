package in.aarya.encryptor.crypto;

import in.aarya.encryptor.crypto.CryptoException.Reason;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.System.Logger.Level;
import java.nio.ByteBuffer;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;

/**
 * Encrypts and decrypts files with a password. Pure logic: no Swing, no dialogs, so it can
 * be tested on its own and reused by any kind of user interface.
 *
 * <h2>How it works</h2>
 * <ol>
 *   <li><b>Password to key.</b> PBKDF2-HMAC-SHA256 with 600,000 rounds and a random 16-byte
 *       salt turns the password into a 256-bit AES key. The many rounds make every password
 *       guess slow for an attacker; the salt gives each file a different key even when the
 *       same password is reused.</li>
 *   <li><b>Encryption.</b> The file is cut into 64 KB segments and each one is encrypted with
 *       AES-256-GCM. GCM also adds a 16-byte authentication tag that detects any change, so a
 *       wrong password or a tampered file is reported instead of producing garbage.</li>
 *   <li><b>Segment order.</b> Each segment's 12-byte nonce is
 *       7 random bytes (fixed for the file) + 4-byte segment number + 1-byte "last segment"
 *       flag. Because position and "is last" are baked into the nonce, segments that are
 *       swapped, removed, cut short or appended no longer verify.</li>
 * </ol>
 *
 * <h2>File format</h2>
 * <pre>
 *  offset  size  field
 *     0      4   magic "AENC" (identifies the file type)
 *     4      1   format version (currently 1)
 *     5      4   PBKDF2 iteration count, big-endian
 *     9     16   salt
 *    25      7   nonce prefix
 *    32    ...   segments: each is AES-GCM ciphertext + 16-byte tag;
 *                every segment holds 64 KB of data except the last, which holds 0..64 KB
 * </pre>
 * The whole 32-byte header is passed to GCM as "associated data" for every segment, so
 * changing any header byte also makes decryption fail.
 *
 * <p>Processing segment by segment keeps memory use flat (a few hundred KB) no matter how
 * large the file is.
 */
public final class FileCipher {

    /** PBKDF2 rounds for new files (OWASP's recommendation for PBKDF2-HMAC-SHA256). */
    public static final int DEFAULT_ITERATIONS = 600_000;

    /** Highest round count accepted when decrypting, so a crafted file can't hang the app. */
    static final int MAX_ITERATIONS = 10_000_000;

    static final byte[] MAGIC = {'A', 'E', 'N', 'C'};
    static final byte VERSION = 1;
    static final int SALT_SIZE = 16;
    static final int NONCE_PREFIX_SIZE = 7;
    /** 4 magic + 1 version + 4 iterations + 16 salt + 7 nonce prefix = 32 bytes. */
    static final int HEADER_SIZE = MAGIC.length + 1 + Integer.BYTES + SALT_SIZE + NONCE_PREFIX_SIZE;

    static final int SEGMENT_SIZE = 64 * 1024;
    /** GCM tag: 16 bytes = 128 bits, the strongest (and recommended) tag size. */
    static final int TAG_SIZE = 16;
    static final int ENCRYPTED_SEGMENT_SIZE = SEGMENT_SIZE + TAG_SIZE;

    /** 12 bytes (96 bits) is the nonce size GCM is designed for. */
    private static final int NONCE_SIZE = 12;
    private static final int KEY_BITS = 256;
    /** The segment number is 4 bytes, so one file can have at most 2^32 segments (256 TB). */
    private static final long MAX_SEGMENTS = 1L << 32;

    private static final String KDF_ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String CIPHER_ALGORITHM = "AES/GCM/NoPadding";

    // SecureRandom draws from the operating system's cryptographic random source.
    // java.util.Random is predictable and must never be used for salts or nonces.
    // One shared instance is fine because SecureRandom is thread-safe.
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final System.Logger LOG = System.getLogger(FileCipher.class.getName());

    private FileCipher() {
        // Only static methods, so no instances are needed.
    }

    // ------------------------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------------------------

    /**
     * Encrypts {@code input} into {@code output}.
     *
     * <p>The output is written to a temporary file next to it and only moved into place once
     * everything succeeded, so an existing {@code output} is replaced only on success. The
     * input file is never modified.
     *
     * <p>The password array is not modified; the caller should wipe it (for example with
     * {@code Arrays.fill(password, '\0')}) as soon as it is no longer needed.
     *
     * @param progress may be {@code null}
     * @throws CryptoException      with a message suitable for showing to the user
     * @throws InterruptedException if the calling thread was interrupted (cancelled); no
     *                              output file is left behind in that case
     */
    public static void encrypt(Path input, Path output, char[] password, ProgressListener progress)
            throws CryptoException, InterruptedException {
        encrypt(input, output, password, progress, DEFAULT_ITERATIONS);
    }

    /**
     * Same as {@link #encrypt(Path, Path, char[], ProgressListener)} but with a chosen round
     * count. Package-private so only tests can use it: they pass a small number so they run
     * in milliseconds instead of seconds.
     */
    static void encrypt(Path input, Path output, char[] password, ProgressListener progress, int iterations)
            throws CryptoException, InterruptedException {
        if (iterations < 1 || iterations > MAX_ITERATIONS) {
            throw new IllegalArgumentException("iterations out of range: " + iterations);
        }
        checkArguments(input, output, password);
        ProgressListener listener = progress != null ? progress : ProgressListener.NONE;

        // Fresh random values for every file: encrypting the same file twice with the same
        // password gives completely different output, and nonces are never reused.
        byte[] salt = randomBytes(SALT_SIZE);
        byte[] noncePrefix = randomBytes(NONCE_PREFIX_SIZE);
        byte[] header = buildHeader(iterations, salt, noncePrefix);

        try (InputStream in = openInput(input)) {
            long totalBytes = Files.size(input);
            SecretKey key = deriveKey(password, salt, iterations);
            checkNotInterrupted(); // key derivation takes a moment; honour a cancel before writing
            writeAtomically(output, out -> {
                out.write(header);
                encryptSegments(in, out, key, header, noncePrefix, totalBytes, listener);
            });
        } catch (IOException e) {
            throw ioFailure(e);
        } catch (GeneralSecurityException e) {
            throw cryptoUnavailable(e);
        }
    }

    /**
     * Decrypts {@code input} (a file made by {@link #encrypt}) into {@code output}.
     *
     * <p>If the password is wrong or the file was modified in any way, a
     * {@link CryptoException} is thrown and no output file is created. An existing
     * {@code output} file is left untouched in that case.
     *
     * @param progress may be {@code null}
     * @throws CryptoException      with a message suitable for showing to the user
     * @throws InterruptedException if the calling thread was interrupted (cancelled)
     */
    public static void decrypt(Path input, Path output, char[] password, ProgressListener progress)
            throws CryptoException, InterruptedException {
        checkArguments(input, output, password);
        ProgressListener listener = progress != null ? progress : ProgressListener.NONE;

        try (InputStream in = openInput(input)) {
            long totalBytes = Files.size(input);
            // Validate the header BEFORE creating any output, so a file that isn't ours
            // is rejected without touching the disk.
            Header header = readHeader(in);
            SecretKey key = deriveKey(password, header.salt, header.iterations);
            checkNotInterrupted();
            writeAtomically(output, out -> decryptSegments(in, out, key, header, totalBytes, listener));
        } catch (IOException e) {
            throw ioFailure(e);
        } catch (GeneralSecurityException e) {
            throw cryptoUnavailable(e);
        }
    }

    /**
     * Quick check whether a file starts with this app's signature ("AENC"). Used by the UI to
     * pick Encrypt or Decrypt automatically. It does not prove the file is intact; only
     * decrypting it does that.
     */
    public static boolean looksEncrypted(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] start = new byte[MAGIC.length];
            return in.readNBytes(start, 0, start.length) == MAGIC.length && Arrays.equals(start, MAGIC);
        }
    }

    // ------------------------------------------------------------------------------------
    // Segment processing
    // ------------------------------------------------------------------------------------

    private static void encryptSegments(InputStream in, OutputStream out, SecretKey key, byte[] header,
                                        byte[] noncePrefix, long totalBytes, ProgressListener listener)
            throws IOException, GeneralSecurityException, CryptoException, InterruptedException {
        Cipher cipher = Cipher.getInstance(CIPHER_ALGORITHM);
        byte[] current = new byte[SEGMENT_SIZE];
        byte[] next = new byte[SEGMENT_SIZE];
        byte[] encrypted = new byte[ENCRYPTED_SEGMENT_SIZE];

        int currentLength = in.readNBytes(current, 0, SEGMENT_SIZE);
        long bytesDone = 0;
        long segment = 0;
        while (true) {
            checkNotInterrupted();
            // Read one segment ahead: we must know whether THIS segment is the last one
            // before encrypting it, because the "last" flag is part of its nonce.
            // A short read means end of file, so there is nothing more to look for.
            int nextLength = currentLength == SEGMENT_SIZE ? in.readNBytes(next, 0, SEGMENT_SIZE) : 0;
            boolean last = nextLength == 0;

            // A new nonce for every segment. Reusing a nonce with the same key would break
            // GCM completely, so every (segment number, last flag) pair is unique.
            cipher.init(Cipher.ENCRYPT_MODE, key, gcmSpec(noncePrefix, segment, last));
            cipher.updateAAD(header);
            int written = cipher.doFinal(current, 0, currentLength, encrypted, 0);
            out.write(encrypted, 0, written);

            bytesDone += currentLength;
            listener.onProgress(bytesDone, totalBytes);
            if (last) {
                return;
            }
            segment++;
            if (segment >= MAX_SEGMENTS) {
                throw new CryptoException(Reason.IO_ERROR, "The file is too large (the limit is 256 TB).");
            }
            // Swap buffers instead of copying: the segment we read ahead becomes the current one.
            byte[] swap = current;
            current = next;
            next = swap;
            currentLength = nextLength;
        }
    }

    private static void decryptSegments(InputStream in, OutputStream out, SecretKey key, Header header,
                                        long totalBytes, ProgressListener listener)
            throws IOException, GeneralSecurityException, CryptoException, InterruptedException {
        Cipher cipher = Cipher.getInstance(CIPHER_ALGORITHM);
        byte[] current = new byte[ENCRYPTED_SEGMENT_SIZE];
        byte[] next = new byte[ENCRYPTED_SEGMENT_SIZE];
        byte[] plain = new byte[ENCRYPTED_SEGMENT_SIZE];

        int currentLength = in.readNBytes(current, 0, ENCRYPTED_SEGMENT_SIZE);
        long bytesDone = HEADER_SIZE;
        long segment = 0;
        while (true) {
            checkNotInterrupted();
            // Same look-ahead as encryption: the segment is the last one only if nothing follows.
            // If someone appended or removed data, our guess of "last" differs from what was
            // used when encrypting, the nonce differs, and the tag check below fails.
            int nextLength = currentLength == ENCRYPTED_SEGMENT_SIZE
                    ? in.readNBytes(next, 0, ENCRYPTED_SEGMENT_SIZE) : 0;
            boolean last = nextLength == 0;
            if (currentLength < TAG_SIZE || segment >= MAX_SEGMENTS) {
                // Too short to even hold a tag: the file was cut off.
                throw CryptoException.wrongPasswordOrDamaged(null);
            }

            cipher.init(Cipher.DECRYPT_MODE, key, gcmSpec(header.noncePrefix, segment, last));
            cipher.updateAAD(header.bytes);
            int written;
            try {
                // doFinal checks the tag and only then returns plaintext, so unverified
                // (possibly garbage) data never reaches the output.
                written = cipher.doFinal(current, 0, currentLength, plain, 0);
            } catch (AEADBadTagException e) {
                throw CryptoException.wrongPasswordOrDamaged(e);
            }
            out.write(plain, 0, written);

            bytesDone += currentLength;
            listener.onProgress(bytesDone, totalBytes);
            if (last) {
                return;
            }
            segment++;
            byte[] swap = current;
            current = next;
            next = swap;
            currentLength = nextLength;
        }
    }

    // ------------------------------------------------------------------------------------
    // Header, key and nonce
    // ------------------------------------------------------------------------------------

    /** The parsed 32-byte header of an encrypted file. */
    private static final class Header {
        final byte[] bytes;       // the raw header, used as GCM associated data
        final int iterations;
        final byte[] salt;
        final byte[] noncePrefix;

        Header(byte[] bytes, int iterations, byte[] salt, byte[] noncePrefix) {
            this.bytes = bytes;
            this.iterations = iterations;
            this.salt = salt;
            this.noncePrefix = noncePrefix;
        }
    }

    static byte[] buildHeader(int iterations, byte[] salt, byte[] noncePrefix) {
        // ByteBuffer writes numbers big-endian by default, which is what the format specifies.
        return ByteBuffer.allocate(HEADER_SIZE)
                .put(MAGIC)
                .put(VERSION)
                .putInt(iterations)
                .put(salt)
                .put(noncePrefix)
                .array();
    }

    private static Header readHeader(InputStream in) throws IOException, CryptoException {
        byte[] bytes = new byte[HEADER_SIZE];
        int length = in.readNBytes(bytes, 0, HEADER_SIZE);
        if (length < MAGIC.length || !Arrays.equals(bytes, 0, MAGIC.length, MAGIC, 0, MAGIC.length)) {
            throw new CryptoException(Reason.NOT_ENCRYPTED,
                    "This file was not encrypted with this app, so it can't be decrypted here.");
        }
        if (length < HEADER_SIZE) {
            throw CryptoException.wrongPasswordOrDamaged(null); // starts like ours but is cut off
        }

        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        buffer.position(MAGIC.length);
        int version = buffer.get() & 0xFF; // "& 0xFF" reads the byte as 0..255 instead of -128..127
        if (version != VERSION) {
            throw new CryptoException(Reason.UNSUPPORTED_FORMAT, version > VERSION
                    ? "This file was made by a newer version of the app (format " + version
                      + ") and can't be opened by this version."
                    : "This file uses an unknown format (version " + version + "). It may be damaged.");
        }
        int iterations = buffer.getInt();
        if (iterations < 1 || iterations > MAX_ITERATIONS) {
            // A huge count would make the app hash for minutes or hours, which an attacker
            // could use to freeze it. Real files from this app never exceed the limit.
            throw new CryptoException(Reason.UNSUPPORTED_FORMAT,
                    "This file's header has an invalid setting. It may be damaged or was not made by this app.");
        }
        byte[] salt = new byte[SALT_SIZE];
        buffer.get(salt);
        byte[] noncePrefix = new byte[NONCE_PREFIX_SIZE];
        buffer.get(noncePrefix);
        return new Header(bytes, iterations, salt, noncePrefix);
    }

    private static SecretKey deriveKey(char[] password, byte[] salt, int iterations) throws CryptoException {
        // PBEKeySpec keeps its own copy of the password; clearPassword() wipes that copy.
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, KEY_BITS);
        byte[] keyBytes = null;
        try {
            keyBytes = SecretKeyFactory.getInstance(KDF_ALGORITHM).generateSecret(spec).getEncoded();
            // SecretKeySpec copies the bytes, so our array can be wiped right after.
            return new SecretKeySpec(keyBytes, "AES");
        } catch (GeneralSecurityException e) {
            throw cryptoUnavailable(e);
        } finally {
            // Best effort only: Java gives no way to wipe every internal copy of a key, but we
            // keep the number of copies lying around in memory as small as we can.
            spec.clearPassword();
            if (keyBytes != null) {
                Arrays.fill(keyBytes, (byte) 0);
            }
        }
    }

    /** Builds the 12-byte nonce: 7-byte prefix + 4-byte segment number + 1-byte last flag. */
    private static GCMParameterSpec gcmSpec(byte[] noncePrefix, long segment, boolean last) {
        byte[] nonce = ByteBuffer.allocate(NONCE_SIZE)
                .put(noncePrefix)
                .putInt((int) segment) // segment < 2^32, so the low 4 bytes hold it exactly
                .put(last ? (byte) 1 : (byte) 0)
                .array();
        return new GCMParameterSpec(TAG_SIZE * 8, nonce);
    }

    private static byte[] randomBytes(int count) {
        byte[] bytes = new byte[count];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    // ------------------------------------------------------------------------------------
    // Files: validation, opening, and safe (atomic) writing
    // ------------------------------------------------------------------------------------

    private static void checkArguments(Path input, Path output, char[] password) throws CryptoException {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(password, "password");
        if (password.length == 0) {
            throw new IllegalArgumentException("password must not be empty");
        }
        if (Files.isDirectory(input)) {
            throw new CryptoException(Reason.IO_ERROR, "\"" + input.getFileName() + "\" is a folder, not a file.");
        }
        if (!Files.isRegularFile(input)) {
            throw new CryptoException(Reason.IO_ERROR, "The file \"" + input + "\" could not be found.");
        }
        if (Files.isDirectory(output)) {
            throw new CryptoException(Reason.IO_ERROR,
                    "\"" + output + "\" is a folder. Please choose a file name to save to.");
        }
        if (isSameFile(input, output)) {
            throw new CryptoException(Reason.SAME_FILE,
                    "The output file must be different from the input file. The input file is never overwritten.");
        }
    }

    private static boolean isSameFile(Path a, Path b) throws CryptoException {
        if (a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize())) {
            return true;
        }
        if (!Files.exists(b)) {
            return false; // a file that doesn't exist yet can't be the input file
        }
        try {
            // Also catches paths that look different but are the same file:
            // different letter case on Windows, "..", symbolic links.
            return Files.isSameFile(a, b);
        } catch (IOException e) {
            throw ioFailure(e);
        }
    }

    private static InputStream openInput(Path input) throws IOException {
        // FileInputStream rather than Files.newInputStream on purpose: NIO channels are closed
        // automatically when the thread is interrupted, which would turn a "Cancel" click into a
        // confusing I/O error. Here cancellation is checked calmly between segments instead.
        return new FileInputStream(input.toFile());
    }

    /** Something that writes the complete output to a stream. */
    @FunctionalInterface
    private interface OutputWriter {
        void writeTo(OutputStream out)
                throws IOException, GeneralSecurityException, CryptoException, InterruptedException;
    }

    /**
     * Writes to a temporary file in the target folder and renames it to {@code output} only
     * after everything succeeded. On any error or cancel the temporary file is deleted, so
     * the user never ends up with a half-written or unverified file, and an existing output
     * file survives a failed attempt.
     */
    private static void writeAtomically(Path output, OutputWriter writer)
            throws IOException, GeneralSecurityException, CryptoException, InterruptedException {
        Path target = output.toAbsolutePath();
        // Same folder (so the same drive): a rename within one drive can be atomic, whereas a
        // move between drives would really be a slow copy. On Linux/macOS createTempFile also
        // makes the file readable only by the current user, a sensible default for secrets.
        Path temp = Files.createTempFile(target.getParent(), target.getFileName() + ".", ".tmp");
        boolean moved = false;
        try {
            try (FileOutputStream out = new FileOutputStream(temp.toFile())) {
                writer.writeTo(out);
                // Make the OS write its caches to the disk before we rename. Otherwise a crash
                // just after the rename could leave a file with the right name but lost data.
                out.getFD().sync();
            } // closed before moving, because Windows can't rename a file that is still open
            checkNotInterrupted(); // last chance to cancel before the result becomes visible
            moveIntoPlace(temp, target);
            moved = true;
        } finally {
            if (!moved) {
                deleteTempFile(temp);
            }
        }
    }

    private static void moveIntoPlace(Path temp, Path target) throws IOException {
        try {
            // ATOMIC_MOVE: the target switches from "old file (or nothing)" to "complete new
            // file" in one step, so no program can ever see a half-finished result.
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            // Some file systems (for example certain network drives) can't do atomic moves.
            // A normal move is still safe here, because the data is already complete on disk.
            LOG.log(Level.DEBUG, "Atomic move not supported; using a normal move", e);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteTempFile(Path temp) {
        try {
            Files.deleteIfExists(temp);
        } catch (IOException e) {
            // We are already reporting another error (or a cancel), so we must not replace it
            // with this one. Record it instead of silently ignoring it.
            LOG.log(Level.WARNING, "Could not delete temporary file " + temp, e);
        }
    }

    private static void checkNotInterrupted() throws InterruptedException {
        // Thread.interrupted() also clears the flag. That's the convention when throwing
        // InterruptedException: the exception itself now carries the "please stop" request.
        if (Thread.interrupted()) {
            throw new InterruptedException("Cancelled");
        }
    }

    // ------------------------------------------------------------------------------------
    // Turning low-level exceptions into messages people can understand
    // ------------------------------------------------------------------------------------

    private static CryptoException ioFailure(IOException e) {
        String detail;
        if (e instanceof NoSuchFileException) {
            detail = "File or folder not found: " + ((NoSuchFileException) e).getFile();
        } else if (e instanceof AccessDeniedException) {
            detail = "Access denied: " + ((AccessDeniedException) e).getFile()
                     + "\nThe file may be open in another program or read-only, or you may not have permission.";
        } else if (e instanceof FileSystemException && ((FileSystemException) e).getReason() != null) {
            FileSystemException fse = (FileSystemException) e;
            detail = fse.getReason() + (fse.getFile() != null ? ": " + fse.getFile() : "");
        } else {
            detail = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
        }
        return new CryptoException(Reason.IO_ERROR, "Could not read or write the file.\n" + detail, e);
    }

    private static CryptoException cryptoUnavailable(GeneralSecurityException e) {
        return new CryptoException(Reason.CRYPTO_UNAVAILABLE,
                "This Java installation can't do AES-256-GCM encryption (" + e.getMessage() + ").", e);
    }
}
