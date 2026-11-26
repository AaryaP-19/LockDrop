package in.aarya.encryptor.ui;

/**
 * A rough password-strength rating shown under the password field while encrypting.
 *
 * <p>It estimates how many guesses a brute-force attack would need ("bits of entropy" =
 * length &times; log2(number of possible characters)) and rejects a few obvious cases. It is
 * only a nudge toward longer passwords: real attackers also use dictionaries and common
 * patterns, so even "Strong" is not a guarantee. For a password you will remember, several
 * random words ("correct horse battery staple") work well.
 *
 * <p>No Swing code here, so it can be unit-tested directly.
 */
public enum PasswordStrength {
    WEAK("Weak"),
    FAIR("Fair"),
    GOOD("Good"),
    STRONG("Strong");

    /** Shorter passwords are refused when encrypting. */
    public static final int MIN_LENGTH = 8;

    /** A few passwords that appear at the top of every leaked-password list. */
    private static final String[] VERY_COMMON = {
        "password", "password1", "password123", "12345678", "123456789", "1234567890",
        "qwertyuiop", "qwerty123", "iloveyou", "11111111", "00000000", "abc12345",
        "abcd1234", "letmein1", "welcome1", "admin123", "passw0rd", "sunshine",
    };

    private final String label;

    PasswordStrength(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /**
     * Rates a password. Works on the char[] directly (never turns it into a String) because
     * Strings can't be wiped from memory and may stay around until garbage collection.
     */
    public static PasswordStrength of(char[] password) {
        if (password.length < MIN_LENGTH || isVeryCommon(password) || distinctCharacters(password) <= 3) {
            return WEAK;
        }
        boolean lower = false;
        boolean upper = false;
        boolean digit = false;
        boolean other = false;
        for (char c : password) {
            if (c >= 'a' && c <= 'z') {
                lower = true;
            } else if (c >= 'A' && c <= 'Z') {
                upper = true;
            } else if (c >= '0' && c <= '9') {
                digit = true;
            } else {
                other = true; // symbols, spaces, accented letters, ...
            }
        }
        int poolSize = (lower ? 26 : 0) + (upper ? 26 : 0) + (digit ? 10 : 0) + (other ? 33 : 0);
        double bits = password.length * (Math.log(poolSize) / Math.log(2));
        if (bits < 40) {
            return WEAK;
        } else if (bits < 60) {
            return FAIR;
        } else if (bits < 80) {
            return GOOD;
        }
        return STRONG;
    }

    private static int distinctCharacters(char[] password) {
        int distinct = 0;
        for (int i = 0; i < password.length; i++) {
            boolean seenBefore = false;
            for (int j = 0; j < i && !seenBefore; j++) {
                seenBefore = password[j] == password[i];
            }
            if (!seenBefore) {
                distinct++;
            }
        }
        return distinct;
    }

    private static boolean isVeryCommon(char[] password) {
        for (String common : VERY_COMMON) {
            if (equalsIgnoreCase(password, common)) {
                return true;
            }
        }
        return false;
    }

    private static boolean equalsIgnoreCase(char[] chars, String text) {
        if (chars.length != text.length()) {
            return false;
        }
        for (int i = 0; i < chars.length; i++) {
            if (Character.toLowerCase(chars[i]) != Character.toLowerCase(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
