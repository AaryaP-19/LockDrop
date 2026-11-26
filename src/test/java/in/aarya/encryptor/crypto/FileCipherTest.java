package in.aarya.encryptor.crypto;

import in.aarya.encryptor.crypto.CryptoException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link FileCipher}. Every test runs in a fresh temporary folder ({@code @TempDir})
 * that JUnit deletes afterwards, so tests can't affect each other or leave files behind.
 */
class FileCipherTest {

    /** Low PBKDF2 round count so each test takes milliseconds instead of ~1 second. */
    private static final int FAST_ITERATIONS = 1_000;

    private static final int SEG = FileCipher.SEGMENT_SIZE;
    private static final int ENC_SEG = FileCipher.ENCRYPTED_SEGMENT_SIZE;
    private static final int HEADER = FileCipher.HEADER_SIZE;
    private static final int TAG = FileCipher.TAG_SIZE;

    @TempDir
    Path dir;

    @AfterEach
    void clearInterruptFlag() {
        // Make sure a cancellation test can never leak an interrupt into the next test.
        Thread.interrupted();
    }

    // ------------------------------------------------------------------------------------
    // Round trips
    // ------------------------------------------------------------------------------------

    @ParameterizedTest(name = "{0} bytes")
    @ValueSource(ints = {0, 1, SEG - 1, SEG, SEG + 1, 3 * SEG, 1_000_000})
    void encryptThenDecryptGivesBackTheOriginal(int size) throws Exception {
        Path plain = writeRandomFile("plain.bin", size);
        Path enc = dir.resolve("plain.bin.enc");
        Path out = dir.resolve("decrypted.bin");

        AtomicLong encryptDone = new AtomicLong(-1);
        AtomicLong encryptTotal = new AtomicLong(-1);
        FileCipher.encrypt(plain, enc, password(), (done, total) -> {
            encryptDone.set(done);
            encryptTotal.set(total);
        }, FAST_ITERATIONS);

        // Size check doubles as a check of the file format: header + data + one tag per segment.
        int segments = size == 0 ? 1 : (size + SEG - 1) / SEG;
        assertEquals((long) HEADER + size + (long) TAG * segments, Files.size(enc));
        assertTrue(FileCipher.looksEncrypted(enc));
        assertEquals(size, encryptDone.get(), "progress should reach the full size");
        assertEquals(size, encryptTotal.get());

        AtomicLong decryptDone = new AtomicLong(-1);
        FileCipher.decrypt(enc, out, password(), (done, total) -> decryptDone.set(done));

        assertArrayEquals(Files.readAllBytes(plain), Files.readAllBytes(out));
        assertEquals(Files.size(enc), decryptDone.get());
        assertNoTempFiles();
    }

    @Test
    void publicApiUsesDefaultIterationsAndRoundTrips() throws Exception {
        Path plain = writeRandomFile("plain.bin", 5_000);
        Path enc = dir.resolve("plain.bin.enc");
        Path out = dir.resolve("out.bin");

        FileCipher.encrypt(plain, enc, password(), null);
        FileCipher.decrypt(enc, out, password(), null);

        assertEquals(FileCipher.DEFAULT_ITERATIONS, readIterations(enc));
        assertArrayEquals(Files.readAllBytes(plain), Files.readAllBytes(out));
    }

    @Test
    void nonAsciiPasswordsWork() throws Exception {
        char[] unicode = "pässwörd ñ 密码 🔒".toCharArray();
        Path plain = writeRandomFile("plain.bin", 1_000);
        Path enc = dir.resolve("plain.bin.enc");
        Path out = dir.resolve("out.bin");

        FileCipher.encrypt(plain, enc, unicode, null, FAST_ITERATIONS);
        FileCipher.decrypt(enc, out, "pässwörd ñ 密码 🔒".toCharArray(), null);

        assertArrayEquals(Files.readAllBytes(plain), Files.readAllBytes(out));
    }

    @Test
    void samePasswordTwiceGivesDifferentOutput() throws Exception {
        Path plain = writeRandomFile("plain.bin", 10_000);
        Path enc1 = dir.resolve("one.enc");
        Path enc2 = dir.resolve("two.enc");

        FileCipher.encrypt(plain, enc1, password(), null, FAST_ITERATIONS);
        FileCipher.encrypt(plain, enc2, password(), null, FAST_ITERATIONS);

        // Random salt and nonce prefix make each encryption unique, which hides from an
        // observer whether two encrypted files have the same content.
        assertFalse(Arrays.equals(Files.readAllBytes(enc1), Files.readAllBytes(enc2)));

        Path out1 = dir.resolve("out1.bin");
        Path out2 = dir.resolve("out2.bin");
        FileCipher.decrypt(enc1, out1, password(), null);
        FileCipher.decrypt(enc2, out2, password(), null);
        assertArrayEquals(Files.readAllBytes(plain), Files.readAllBytes(out1));
        assertArrayEquals(Files.readAllBytes(plain), Files.readAllBytes(out2));
    }

    @Test
    void existingTargetIsReplacedOnSuccess() throws Exception {
        Path plain = writeRandomFile("plain.bin", 1_000);
        Path enc = encrypt(plain);
        Path out = dir.resolve("out.bin");
        Files.write(out, "old content".getBytes(StandardCharsets.UTF_8));

        FileCipher.decrypt(enc, out, password(), null);

        assertArrayEquals(Files.readAllBytes(plain), Files.readAllBytes(out));
    }

    // ------------------------------------------------------------------------------------
    // Wrong password and tampering: must always fail and never produce output
    // ------------------------------------------------------------------------------------

    @Test
    void wrongPasswordFailsAndCreatesNoOutput() throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 100_000));
        Path out = dir.resolve("out.bin");

        CryptoException e = assertThrows(CryptoException.class,
                () -> FileCipher.decrypt(enc, out, "not the password".toCharArray(), null));

        assertEquals(Reason.WRONG_PASSWORD_OR_DAMAGED, e.getReason());
        assertEquals(CryptoException.WRONG_PASSWORD_MESSAGE, e.getMessage());
        assertFalse(Files.exists(out), "no output file may be created");
        assertNoTempFiles();
    }

    @ParameterizedTest(name = "flip at body offset {0}")
    @ValueSource(ints = {0, 1, ENC_SEG - 1, ENC_SEG + 10, 2 * ENC_SEG + 5})
    void flippedByteInBodyFails(int bodyOffset) throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 2 * SEG + 1_000));
        flipByte(enc, HEADER + bodyOffset);
        assertDecryptFails(enc, Reason.WRONG_PASSWORD_OR_DAMAGED);
    }

    @Test
    void flippedLastByteFails() throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 5_000));
        flipByte(enc, (int) Files.size(enc) - 1); // inside the final tag
        assertDecryptFails(enc, Reason.WRONG_PASSWORD_OR_DAMAGED);
    }

    static IntStream headerOffsets() {
        return IntStream.range(0, HEADER);
    }

    @ParameterizedTest(name = "flip at header offset {0}")
    @MethodSource("headerOffsets")
    void flippedByteInHeaderFails(int offset) throws Exception {
        // Every header byte is protected: magic/version/iterations are checked directly, and
        // the whole header is GCM associated data, so any change breaks the tag check.
        Path enc = encrypt(writeRandomFile("plain.bin", 3_000));
        flipByte(enc, offset);
        assertDecryptFails(enc, null);
    }

    @ParameterizedTest(name = "plaintext size {0}")
    @ValueSource(ints = {3 * SEG, 2 * SEG + 500})
    void droppedLastSegmentFails(int size) throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", size));
        truncate(enc, HEADER + 2L * ENC_SEG); // keep only the first two segments
        assertDecryptFails(enc, Reason.WRONG_PASSWORD_OR_DAMAGED);
    }

    @ParameterizedTest(name = "cut {0} bytes")
    @ValueSource(ints = {1, TAG, TAG + 1, 1_000})
    void cutOffBytesFail(int bytesToCut) throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", SEG + 2_000));
        truncate(enc, Files.size(enc) - bytesToCut);
        assertDecryptFails(enc, Reason.WRONG_PASSWORD_OR_DAMAGED);
    }

    @Test
    void fileCutDownToHeaderFails() throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 1_000));
        truncate(enc, HEADER);
        assertDecryptFails(enc, Reason.WRONG_PASSWORD_OR_DAMAGED);
    }

    @Test
    void fileCutInsideHeaderFails() throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 1_000));
        truncate(enc, HEADER - 5);
        assertDecryptFails(enc, Reason.WRONG_PASSWORD_OR_DAMAGED);
    }

    @ParameterizedTest(name = "append {0} bytes")
    @ValueSource(ints = {1, TAG, 100, ENC_SEG})
    void appendedBytesFail(int extra) throws Exception {
        // Two cases are covered by the sizes: a last segment that is full and one that isn't.
        for (int size : new int[] {SEG, SEG + 300}) {
            Path enc = encrypt(writeRandomFile("plain" + size + ".bin", size));
            byte[] junk = new byte[extra];
            new Random(extra).nextBytes(junk);
            Files.write(enc, junk, java.nio.file.StandardOpenOption.APPEND);
            assertDecryptFails(enc, Reason.WRONG_PASSWORD_OR_DAMAGED);
        }
    }

    @Test
    void appendedCopyOfLastSegmentFails() throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 2 * SEG));
        byte[] all = Files.readAllBytes(enc);
        byte[] lastSegment = Arrays.copyOfRange(all, HEADER + ENC_SEG, all.length);
        Files.write(enc, lastSegment, java.nio.file.StandardOpenOption.APPEND);
        assertDecryptFails(enc, Reason.WRONG_PASSWORD_OR_DAMAGED);
    }

    @ParameterizedTest(name = "swap segments {0} and {0}+1")
    @ValueSource(ints = {0, 1})
    void swappedSegmentsFail(int first) throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 3 * SEG + 100));
        byte[] all = Files.readAllBytes(enc);
        int a = HEADER + first * ENC_SEG;
        int b = a + ENC_SEG;
        byte[] segmentA = Arrays.copyOfRange(all, a, a + ENC_SEG);
        System.arraycopy(all, b, all, a, ENC_SEG);
        System.arraycopy(segmentA, 0, all, b, ENC_SEG);
        Files.write(enc, all);
        assertDecryptFails(enc, Reason.WRONG_PASSWORD_OR_DAMAGED);
    }

    @Test
    void existingTargetIsUntouchedWhenDecryptionFails() throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 3 * SEG));
        Path out = dir.resolve("important.txt");
        byte[] precious = "do not overwrite me".getBytes(StandardCharsets.UTF_8);
        Files.write(out, precious);

        // Wrong password fails at the first segment...
        assertThrows(CryptoException.class, () -> FileCipher.decrypt(enc, out, "wrong-password".toCharArray(), null));
        assertArrayEquals(precious, Files.readAllBytes(out));

        // ...damage in the LAST segment fails only after earlier segments were written to
        // the temporary file. The target must still be untouched.
        flipByte(enc, (int) Files.size(enc) - 1);
        assertThrows(CryptoException.class, () -> FileCipher.decrypt(enc, out, password(), null));
        assertArrayEquals(precious, Files.readAllBytes(out));
        assertNoTempFiles();
    }

    // ------------------------------------------------------------------------------------
    // Invalid input
    // ------------------------------------------------------------------------------------

    @Test
    void nonEncryptedFileIsRejected() throws Exception {
        Path plain = dir.resolve("notes.txt");
        Files.write(plain, "just some ordinary text".getBytes(StandardCharsets.UTF_8));
        assertFalse(FileCipher.looksEncrypted(plain));
        assertDecryptFails(plain, Reason.NOT_ENCRYPTED);
    }

    @Test
    void emptyFileIsRejectedForDecryption() throws Exception {
        Path empty = Files.createFile(dir.resolve("empty.bin"));
        assertFalse(FileCipher.looksEncrypted(empty));
        assertDecryptFails(empty, Reason.NOT_ENCRYPTED);
    }

    @Test
    void unknownVersionIsRejected() throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 100));
        byte[] all = Files.readAllBytes(enc);
        all[4] = 2; // format version 2 doesn't exist yet
        Files.write(enc, all);
        assertDecryptFails(enc, Reason.UNSUPPORTED_FORMAT);
    }

    @Test
    void tooManyIterationsAreRejectedWithoutHashing() throws Exception {
        Path enc = encrypt(writeRandomFile("plain.bin", 100));
        byte[] all = Files.readAllBytes(enc);
        ByteBuffer.wrap(all).putInt(5, FileCipher.MAX_ITERATIONS + 1);
        Files.write(enc, all);
        // Rejected straight away; actually running 10M+ rounds would take many seconds.
        assertTimeout(Duration.ofSeconds(2), () -> assertDecryptFails(enc, Reason.UNSUPPORTED_FORMAT));
    }

    @Test
    void sameInputAndOutputIsRejected() throws Exception {
        Path plain = writeRandomFile("plain.bin", 1_000);
        byte[] before = Files.readAllBytes(plain);

        CryptoException e = assertThrows(CryptoException.class,
                () -> FileCipher.encrypt(plain, plain, password(), null, FAST_ITERATIONS));
        assertEquals(Reason.SAME_FILE, e.getReason());

        // A different spelling of the same path must be caught too.
        Path sneaky = dir.resolve("sub").resolve("..").resolve("plain.bin");
        e = assertThrows(CryptoException.class,
                () -> FileCipher.encrypt(plain, sneaky, password(), null, FAST_ITERATIONS));
        assertEquals(Reason.SAME_FILE, e.getReason());

        Path enc = encrypt(plain);
        e = assertThrows(CryptoException.class, () -> FileCipher.decrypt(enc, enc, password(), null));
        assertEquals(Reason.SAME_FILE, e.getReason());

        assertArrayEquals(before, Files.readAllBytes(plain), "input must be unchanged");
    }

    @Test
    void looksEncryptedChecksMagicBytes() throws Exception {
        Path shortFile = dir.resolve("short.bin");
        Files.write(shortFile, new byte[] {'A', 'E', 'N'});
        assertFalse(FileCipher.looksEncrypted(shortFile));

        Path enc = encrypt(writeRandomFile("plain.bin", 0));
        assertTrue(FileCipher.looksEncrypted(enc));
    }

    // ------------------------------------------------------------------------------------
    // Cancellation
    // ------------------------------------------------------------------------------------

    @Test
    void cancellingEncryptionLeavesNoFiles() throws Exception {
        Path plain = writeRandomFile("big.bin", 5 * SEG);
        Path enc = dir.resolve("big.bin.enc");

        // Simulates the Cancel button: interrupt the working thread after the first segment.
        ProgressListener cancelAfterFirstSegment = (done, total) -> Thread.currentThread().interrupt();

        assertThrows(InterruptedException.class,
                () -> FileCipher.encrypt(plain, enc, password(), cancelAfterFirstSegment, FAST_ITERATIONS));
        assertFalse(Files.exists(enc));
        assertNoTempFiles();
    }

    @Test
    void cancellingDecryptionLeavesNoFiles() throws Exception {
        Path enc = encrypt(writeRandomFile("big.bin", 5 * SEG));
        Path out = dir.resolve("out.bin");

        assertThrows(InterruptedException.class,
                () -> FileCipher.decrypt(enc, out, password(), (done, total) -> Thread.currentThread().interrupt()));
        assertFalse(Files.exists(out));
        assertNoTempFiles();
    }

    @Test
    void cancelledBeforeStartWritesNothing() throws Exception {
        Path plain = writeRandomFile("plain.bin", 100);
        Path enc = dir.resolve("plain.bin.enc");

        Thread.currentThread().interrupt();
        assertThrows(InterruptedException.class,
                () -> FileCipher.encrypt(plain, enc, password(), null, FAST_ITERATIONS));
        assertFalse(Files.exists(enc));
        assertFalse(Thread.currentThread().isInterrupted(), "the interrupt should be consumed");
    }

    // ------------------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------------------

    /** A fresh array each time, because callers are allowed to wipe the one they pass in. */
    private static char[] password() {
        return "correct horse battery staple".toCharArray();
    }

    private Path writeRandomFile(String name, int size) throws IOException {
        byte[] data = new byte[size];
        new Random(size).nextBytes(data); // seeded, so a failing test is reproducible
        return Files.write(dir.resolve(name), data);
    }

    private Path encrypt(Path plain) throws Exception {
        Path enc = dir.resolve(plain.getFileName() + ".enc");
        FileCipher.encrypt(plain, enc, password(), null, FAST_ITERATIONS);
        return enc;
    }

    /** Decrypting must fail (with the given reason, unless null) and leave no files behind. */
    private void assertDecryptFails(Path enc, Reason expected) throws IOException {
        Path out = dir.resolve("should-not-exist.bin");
        CryptoException e = assertThrows(CryptoException.class,
                () -> FileCipher.decrypt(enc, out, password(), null));
        if (expected != null) {
            assertEquals(expected, e.getReason(), e.getMessage());
        }
        assertFalse(Files.exists(out), "no output file may be created");
        assertNoTempFiles();
    }

    private void assertNoTempFiles() throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> leftovers = files.filter(p -> p.getFileName().toString().endsWith(".tmp"))
                    .collect(Collectors.toList());
            assertTrue(leftovers.isEmpty(), "temporary files left behind: " + leftovers);
        }
    }

    private static void flipByte(Path file, int offset) throws IOException {
        byte[] all = Files.readAllBytes(file);
        all[offset] ^= 0x01; // flip a single bit: the smallest possible change
        Files.write(file, all);
    }

    private static void truncate(Path file, long newSize) throws IOException {
        byte[] all = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(all, (int) newSize));
    }

    private static int readIterations(Path enc) throws IOException {
        return ByteBuffer.wrap(Files.readAllBytes(enc)).getInt(5);
    }
}
