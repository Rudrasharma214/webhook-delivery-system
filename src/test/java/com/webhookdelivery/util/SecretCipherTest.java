package com.webhookdelivery.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class SecretCipherTest {

    private final SecretCipher cipher = new SecretCipher("a-test-key-that-is-at-least-32-characters");

    @Test
    void encryptedValueIsReadBackAndNeverRepeats() {
        String first = cipher.encrypt("whsec_test");

        assertEquals("whsec_test", cipher.decrypt(first));
        assertNotEquals(first, cipher.encrypt("whsec_test"));
    }

    @Test
    void valueSavedBeforeEncryptionIsReturnedUnchanged() {
        assertEquals("whsec_old", cipher.decrypt("whsec_old"));
    }

    @Test
    void anotherKeyCannotDecrypt() {
        SecretCipher other = new SecretCipher("another-key-that-is-at-least-32-characters");

        assertThrows(IllegalStateException.class, () -> other.decrypt(cipher.encrypt("whsec_test")));
    }

    @Test
    void shortKeyIsRefused() {
        assertThrows(IllegalStateException.class, () -> new SecretCipher("short"));
    }
}
