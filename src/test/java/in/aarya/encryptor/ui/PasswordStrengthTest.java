package in.aarya.encryptor.ui;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PasswordStrengthTest {

    @ParameterizedTest(name = "\"{0}\" is {1}")
    @CsvSource(delimiter = '|', value = {
        "Ab1!xyz                      | WEAK",   // shorter than 8 characters
        "password                     | WEAK",   // on the very-common list
        "PASSWORD1                    | WEAK",   // common list ignores case
        "aaaaaaaaaaaaaaaaaaaa         | WEAK",   // long, but only one distinct character
        "abcdefgh                     | WEAK",   // 8 lowercase letters: about 38 bits
        "sunflower7                   | FAIR",
        "Tr0ub4dor&3                  | GOOD",
        "correct horse battery staple | STRONG", // long passphrases score well
    })
    void ratesPasswords(String password, PasswordStrength expected) {
        assertEquals(expected, PasswordStrength.of(password.toCharArray()));
    }
}
