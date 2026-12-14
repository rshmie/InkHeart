package io.inkHeart.cli.crypto;

import io.inkHeart.cli.crypto.KeyDerivation.PasswordKeys;
import io.inkHeart.cli.dto.KdfParams;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class KeyDerivationTest {
    private static final char[] PASSWORD = "correct horse battery staple".toCharArray();
    private static final KdfParams DEFAULTS = KdfParams.defaults();

    @Test
    void samePasswordAndSaltGiveTheSameKeys() {
        byte[] salt = CryptoUtils.randomBytes(CryptoConstants.KDF_SALT_SIZE);

        PasswordKeys first = KeyDerivation.derivePasswordKeys(PASSWORD, salt, DEFAULTS);
        PasswordKeys second = KeyDerivation.derivePasswordKeys(PASSWORD, salt, DEFAULTS);

        assertArrayEquals(first.authKey(), second.authKey());
        assertArrayEquals(first.kek(), second.kek());
    }

    @Test
    void twoUsersWithTheSamePasswordGetDifferentKeys() {
        // Before the salt was added, both users would have had the identical encryption key
        PasswordKeys alice = KeyDerivation.derivePasswordKeys(PASSWORD, CryptoUtils.randomBytes(16), DEFAULTS);
        PasswordKeys bob = KeyDerivation.derivePasswordKeys(PASSWORD, CryptoUtils.randomBytes(16), DEFAULTS);

        assertFalse(Arrays.equals(alice.authKey(), bob.authKey()));
        assertFalse(Arrays.equals(alice.kek(), bob.kek()));
    }

    @Test
    void authKeyAndKeyEncryptionKeyAreDifferent() {
        PasswordKeys keys = KeyDerivation.derivePasswordKeys(PASSWORD, CryptoUtils.randomBytes(16), DEFAULTS);

        assertFalse(Arrays.equals(keys.authKey(), keys.kek()));
        assertEquals(CryptoConstants.KEY_SIZE_BYTES, keys.authKey().length);
        assertEquals(CryptoConstants.KEY_SIZE_BYTES, keys.kek().length);
    }

    @Test
    void differentPasswordsGiveDifferentKeys() {
        byte[] salt = CryptoUtils.randomBytes(16);
        PasswordKeys right = KeyDerivation.derivePasswordKeys(PASSWORD, salt, DEFAULTS);
        PasswordKeys wrong = KeyDerivation.derivePasswordKeys("correct horse battery stapl".toCharArray(), salt, DEFAULTS);

        assertFalse(Arrays.equals(right.kek(), wrong.kek()));
    }

    @Test
    void refusesWeakerOrAbsurdSettingsFromTheServer() {
        byte[] salt = CryptoUtils.randomBytes(16);
        for (KdfParams unsafe : new KdfParams[]{
                new KdfParams(1, 1024, 3, 1),        // too little memory: a downgrade
                new KdfParams(1, 65536, 1, 1),       // too few iterations
                new KdfParams(1, 4_000_000, 3, 1),   // ~4 GB: would hang the client
                new KdfParams(2, 65536, 3, 1),       // unknown version
                null}) {
            assertThrows(IllegalArgumentException.class, () -> KeyDerivation.derivePasswordKeys(PASSWORD, salt, unsafe),
                    "should refuse " + unsafe);
        }
    }

    @Test
    void refusesAMissingOrShortSalt() {
        assertThrows(IllegalArgumentException.class, () -> KeyDerivation.derivePasswordKeys(PASSWORD, null, DEFAULTS));
        assertThrows(IllegalArgumentException.class, () -> KeyDerivation.derivePasswordKeys(PASSWORD, new byte[4], DEFAULTS));
    }

    @Test
    void wipeClearsTheKeys() {
        PasswordKeys keys = KeyDerivation.derivePasswordKeys(PASSWORD, CryptoUtils.randomBytes(16), DEFAULTS);
        keys.wipe();

        assertArrayEquals(new byte[CryptoConstants.KEY_SIZE_BYTES], keys.authKey());
        assertArrayEquals(new byte[CryptoConstants.KEY_SIZE_BYTES], keys.kek());
    }
}
