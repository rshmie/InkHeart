package io.inkHeart.cli.crypto;

import io.inkHeart.cli.dto.EncryptedPayload;
import org.junit.jupiter.api.Test;

import javax.crypto.AEADBadTagException;
import javax.crypto.SecretKey;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CryptoUtilsTest {

    @Test
    public void testGenerateIV() {
        byte[] iv1 = CryptoUtils.generateIV();
        byte[] iv2 = CryptoUtils.generateIV();
        assertNotNull(iv1);
        assertNotNull(iv2);
        assertEquals(CryptoConstants.IV_SIZE, iv1.length);
        assertFalse(Arrays.equals(iv1, iv2));
    }

    @Test
    public void testEncryptionAndDecryption() throws Exception {
        String plaintext = "Hello, secure world!";
        byte[] iv = CryptoUtils.generateIV();
        SecretKey key = CryptoUtils.newRandomKey();
        byte[] aad = "associatedData".getBytes();

        CryptoUtils.EncryptionResult result = CryptoUtils.encrypt(plaintext, key, iv, ByteBuffer.wrap(aad));
        assertNotNull(result);
        assertNotNull(result.cipherText());
        assertNotNull(result.getCipherTextInBase64());
        assertNotNull(result.getIvInBase64());

        String decrypted = CryptoUtils.decrypt(result.cipherText(), key, iv, ByteBuffer.wrap(aad));
        assertEquals(plaintext, decrypted);
    }

    @Test
    public void testDecryptWithIncorrectAADFails() throws Exception {
        String plaintext = "Sensitive text";
        byte[] iv = CryptoUtils.generateIV();
        SecretKey key = CryptoUtils.newRandomKey();
        byte[] correctAAD = "correctAAD".getBytes();
        byte[] wrongAAD = "wrongAAD".getBytes();

        CryptoUtils.EncryptionResult result = CryptoUtils.encrypt(plaintext, key, iv, ByteBuffer.wrap(correctAAD));
        assertThrows(Exception.class, () -> {
            CryptoUtils.decrypt(result.cipherText(), key, iv, ByteBuffer.wrap(wrongAAD));
        });
    }

    @Test
    public void testSwappedFieldOrEntryFailsToDecrypt() throws Exception {
        SecretKey key = CryptoUtils.newRandomKey();
        UUID entryA = UUID.randomUUID();
        UUID entryB = UUID.randomUUID();
        byte[] iv = CryptoUtils.generateIV();
        CryptoUtils.EncryptionResult title = CryptoUtils.encrypt("Entry A title", key, iv, CryptoUtils.populateAAD(entryA, "title"));

        // Same entry, correct field: works
        assertEquals("Entry A title", CryptoUtils.decrypt(title.cipherText(), key, iv, CryptoUtils.populateAAD(entryA, "title")));
        // Moved into another field of the same entry: rejected
        assertThrows(Exception.class, () -> CryptoUtils.decrypt(title.cipherText(), key, iv, CryptoUtils.populateAAD(entryA, "content")));
        // Moved into another entry: rejected
        assertThrows(Exception.class, () -> CryptoUtils.decrypt(title.cipherText(), key, iv, CryptoUtils.populateAAD(entryB, "title")));
    }

    @Test
    public void testBase64EncodingAndDecoding() {
        String input = "Test string for base64";
        String encoded = CryptoUtils.stringToBase64Encoded(input);
        byte[] decodedBytes = CryptoUtils.base64EncodedToBytes(encoded);
        assertEquals(input, new String(decodedBytes));
    }

    @Test
    public void testBytesToBase64Encoded() {
        byte[] inputBytes = "hello".getBytes();
        byte[] encodedBytes = CryptoUtils.bytesToBase64Encoded(inputBytes);
        assertEquals("aGVsbG8=", new String(encodedBytes));
    }

    @Test
    public void testWrapAndUnwrapKey() throws Exception {
        SecretKey wrappingKey = CryptoUtils.newRandomKey();
        SecretKey accountKey = CryptoUtils.newRandomKey();

        EncryptedPayload wrapped = CryptoUtils.wrapKey(wrappingKey, accountKey, CryptoUtils.accountKeyAAD());
        SecretKey unwrapped = CryptoUtils.unwrapKey(wrappingKey, wrapped, CryptoUtils.accountKeyAAD());

        assertArrayEquals(accountKey.getEncoded(), unwrapped.getEncoded());
    }

    @Test
    public void testUnwrapWithTheWrongKeyFails() throws Exception {
        EncryptedPayload wrapped = CryptoUtils.wrapKey(CryptoUtils.newRandomKey(), CryptoUtils.newRandomKey(), CryptoUtils.accountKeyAAD());

        assertThrows(AEADBadTagException.class,
                () -> CryptoUtils.unwrapKey(CryptoUtils.newRandomKey(), wrapped, CryptoUtils.accountKeyAAD()));
    }

    @Test
    public void testEntryKeyCannotBeMovedToAnotherEntry() throws Exception {
        SecretKey accountKey = CryptoUtils.newRandomKey();
        UUID entryA = UUID.randomUUID();
        EncryptedPayload wrappedForA = CryptoUtils.wrapKey(accountKey, CryptoUtils.newRandomKey(), CryptoUtils.entryKeyAAD(entryA));

        assertNotNull(CryptoUtils.unwrapKey(accountKey, wrappedForA, CryptoUtils.entryKeyAAD(entryA)));
        assertThrows(AEADBadTagException.class,
                () -> CryptoUtils.unwrapKey(accountKey, wrappedForA, CryptoUtils.entryKeyAAD(UUID.randomUUID())));
    }

    @Test
    public void testAccountKeyCannotBePassedOffAsAnEntryKey() throws Exception {
        SecretKey kek = CryptoUtils.newRandomKey();
        EncryptedPayload wrappedAccountKey = CryptoUtils.wrapKey(kek, CryptoUtils.newRandomKey(), CryptoUtils.accountKeyAAD());

        assertThrows(AEADBadTagException.class,
                () -> CryptoUtils.unwrapKey(kek, wrappedAccountKey, CryptoUtils.entryKeyAAD(UUID.randomUUID())));
    }

    @Test
    public void testRandomKeysAreDifferentAndFullLength() {
        SecretKey first = CryptoUtils.newRandomKey();
        SecretKey second = CryptoUtils.newRandomKey();

        assertEquals(CryptoConstants.KEY_SIZE_BYTES, first.getEncoded().length);
        assertFalse(Arrays.equals(first.getEncoded(), second.getEncoded()));
    }

    @Test
    public void testPopulateAAD() {
        UUID uuid = UUID.randomUUID();
        String fieldName = "title";
        ByteBuffer actual = CryptoUtils.populateAAD(uuid, fieldName);
        byte[] fieldBytes = fieldName.getBytes(StandardCharsets.UTF_8);

        ByteBuffer expected = ByteBuffer.allocate(16 + 1 + fieldBytes.length);
        expected.put(uuidToBytes(uuid));
        expected.put((byte) ':');
        expected.put(fieldBytes);
        expected.flip();

        assertEquals(expected, actual);
    }

    private static byte[] uuidToBytes(UUID uuid) {
        ByteBuffer bb = ByteBuffer.allocate(16);
        bb.putLong(uuid.getMostSignificantBits());
        bb.putLong(uuid.getLeastSignificantBits());
        return bb.array();
    }

}