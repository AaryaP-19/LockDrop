package in.aarya.encryptor.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileSizesTest {

    @Test
    void smallSizesAreExactBytes() {
        assertEquals("0 bytes", FileSizes.format(0));
        assertEquals("1 byte", FileSizes.format(1));
        assertEquals("1023 bytes", FileSizes.format(1023));
    }

    @Test
    void largerSizesUseUnits() {
        // Built with String.format so the test also passes where the decimal separator is ",".
        assertEquals(String.format("%.1f KB", 1.0), FileSizes.format(1024));
        assertEquals(String.format("%.1f KB", 1.5), FileSizes.format(1536));
        assertEquals(String.format("%.1f MB", 5.0), FileSizes.format(5L * 1024 * 1024));
        assertEquals(String.format("%.1f GB", 2.0), FileSizes.format(2L * 1024 * 1024 * 1024));
    }
}
