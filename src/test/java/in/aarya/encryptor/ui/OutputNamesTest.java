package in.aarya.encryptor.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OutputNamesTest {

    @TempDir
    Path dir;

    @Test
    void encryptionAppendsEnc() {
        assertEquals(dir.resolve("report.pdf.enc"), OutputNames.forEncryption(dir.resolve("report.pdf")));
    }

    @Test
    void decryptionStripsEncWhenTheNameIsFree() throws Exception {
        Path enc = Files.createFile(dir.resolve("report.pdf.enc"));
        assertEquals(dir.resolve("report.pdf"), OutputNames.forDecryption(enc));
    }

    @Test
    void decryptionStripsUppercaseEncToo() throws Exception {
        Path enc = Files.createFile(dir.resolve("photo.jpg.ENC"));
        assertEquals(dir.resolve("photo.jpg"), OutputNames.forDecryption(enc));
    }

    @Test
    void decryptionAvoidsAnExistingFile() throws Exception {
        Path enc = Files.createFile(dir.resolve("report.pdf.enc"));
        Files.createFile(dir.resolve("report.pdf")); // e.g. the original is still there
        assertEquals(dir.resolve("report (decrypted).pdf"), OutputNames.forDecryption(enc));
    }

    @Test
    void decryptionWithoutEncSuffixNeverSuggestsTheInput() throws Exception {
        Path renamed = Files.createFile(dir.resolve("secret.bin"));
        assertEquals(dir.resolve("secret (decrypted).bin"), OutputNames.forDecryption(renamed));
    }

    @Test
    void fileWithoutExtension() throws Exception {
        Path enc = Files.createFile(dir.resolve("notes.enc"));
        Files.createFile(dir.resolve("notes"));
        assertEquals(dir.resolve("notes (decrypted)"), OutputNames.forDecryption(enc));
    }

    @Test
    void markerGoesBeforeTheExtension() {
        assertEquals("a (x).txt", OutputNames.insertBeforeExtension("a.txt", " (x)"));
        assertEquals("archive.tar (x).gz", OutputNames.insertBeforeExtension("archive.tar.gz", " (x)"));
        assertEquals("README (x)", OutputNames.insertBeforeExtension("README", " (x)"));
        assertEquals(".config (x)", OutputNames.insertBeforeExtension(".config", " (x)"));
    }
}
