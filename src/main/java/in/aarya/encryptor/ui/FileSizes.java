package in.aarya.encryptor.ui;

/** Formats byte counts for people: "1 byte", "512 bytes", "2.4 MB". */
final class FileSizes {

    private static final String[] UNITS = {"KB", "MB", "GB", "TB", "PB"};

    private FileSizes() {
    }

    static String format(long bytes) {
        if (bytes == 1) {
            return "1 byte";
        }
        if (bytes < 1024) {
            return bytes + " bytes";
        }
        double value = bytes;
        int unit = -1;
        do {
            value /= 1024;
            unit++;
        } while (value >= 1024 && unit < UNITS.length - 1);
        // Uses the user's locale, so the decimal separator matches their system (2.4 or 2,4).
        return String.format("%.1f %s", value, UNITS[unit]);
    }
}
