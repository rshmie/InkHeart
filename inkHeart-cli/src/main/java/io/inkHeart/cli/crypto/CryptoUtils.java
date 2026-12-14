package io.inkHeart.cli.crypto;

import io.inkHeart.cli.dto.EncryptedPayload;

import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import static io.inkHeart.cli.crypto.CryptoConstants.*;


/**
 * AES-256-GCM encryption, plus wrapping (encrypting) one key with another.
 * Keys come from {@link KeyDerivation} (password keys) or {@link #newRandomKey()} (account and entry keys).
 */
public class CryptoUtils {
    public static byte[] generateIV() {
        return randomBytes(IV_SIZE);
    }

    public static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        CryptoConstants.secureRandom.nextBytes(bytes);
        return bytes;
    }

    public static SecretKey newRandomKey() {
        byte[] keyBytes = randomBytes(KEY_SIZE_BYTES);
        try {
            return new SecretKeySpec(keyBytes, "AES");
        } finally {
            Arrays.fill(keyBytes, (byte) 0); // SecretKeySpec keeps its own copy
        }
    }

    public static EncryptionResult encrypt(String plainText, SecretKey key, byte[] iv, ByteBuffer aad) throws Exception {
        return encrypt(plainText.getBytes(StandardCharsets.UTF_8), key, iv, aad);
    }

    public static EncryptionResult encrypt(byte[] plainText, SecretKey key, byte[] iv, ByteBuffer aad) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
        cipher.init(Cipher.ENCRYPT_MODE, key, spec);
        if (aad != null) {
            cipher.updateAAD(aad);
        }
        byte[] cipherText = cipher.doFinal(plainText);
        return new EncryptionResult(cipherText, iv, aad);
    }

    public static String decrypt(byte[] cipherText, SecretKey key, byte[] iv, ByteBuffer aad) throws Exception {
        return new String(decryptToBytes(cipherText, key, iv, aad), StandardCharsets.UTF_8);
    }

    public static byte[] decryptToBytes(byte[] cipherText, SecretKey key, byte[] iv, ByteBuffer aad) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
        cipher.init(Cipher.DECRYPT_MODE, key, spec);
        if (aad != null) {
            cipher.updateAAD(aad);
        }
        return cipher.doFinal(cipherText);
    }

    /**
     * Encrypts one key with another. The AAD names what the wrapped key is for, so a wrapped key
     * can't be passed off as a different one (for example, one entry's key as another entry's).
     */
    public static EncryptedPayload wrapKey(SecretKey wrappingKey, SecretKey keyToWrap, ByteBuffer aad) throws GeneralSecurityException {
        byte[] keyBytes = keyToWrap.getEncoded();
        try {
            EncryptionResult result = encrypt(keyBytes, wrappingKey, generateIV(), aad);
            return new EncryptedPayload(result.getCipherTextInBase64(), result.getIvInBase64());
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }
    }

    /**
     * Reverses {@link #wrapKey}. Throws AEADBadTagException if the wrapping key or the AAD is wrong,
     * or if the wrapped key was tampered with.
     */
    public static SecretKey unwrapKey(SecretKey wrappingKey, EncryptedPayload wrappedKey, ByteBuffer aad) throws GeneralSecurityException {
        byte[] keyBytes = decryptToBytes(base64EncodedToBytes(wrappedKey.cipherText()), wrappingKey,
                base64EncodedToBytes(wrappedKey.iv()), aad);
        try {
            if (keyBytes.length != KEY_SIZE_BYTES) {
                throw new GeneralSecurityException("Unwrapped key has the wrong length");
            }
            return new SecretKeySpec(keyBytes, "AES");
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }
    }

    /** AAD for the account key, wrapped by the key-encryption key */
    public static ByteBuffer accountKeyAAD() {
        return ByteBuffer.wrap(AAD_ACCOUNT_KEY.getBytes(StandardCharsets.UTF_8));
    }

    /** AAD for an entry key, wrapped by the account key. Binds the wrapped key to its entry. */
    public static ByteBuffer entryKeyAAD(UUID entryUUID) {
        return ByteBuffer.wrap((AAD_ENTRY_KEY_PREFIX + entryUUID).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * AAD = concatenate(Entry_UUID, Field_Name) separated by ':'
     * @param entryUUID Journal Entry ID
     * @param fieldName  Journal Entry field name
     * @return AAD
     */
    public static ByteBuffer populateAAD(UUID entryUUID, String fieldName) {
        ByteBuffer uuidBuffer = ByteBuffer.allocate(Long.BYTES * 2);
        uuidBuffer.putLong(entryUUID.getMostSignificantBits());
        uuidBuffer.putLong(entryUUID.getLeastSignificantBits());
        byte[] uuidBytes = uuidBuffer.array();
        byte[] fieldBytes = fieldName.getBytes(StandardCharsets.UTF_8);

        ByteBuffer aadBuffer = ByteBuffer.allocate(uuidBytes.length + 1 + fieldBytes.length);
        aadBuffer.put(uuidBytes);
        aadBuffer.put((byte) ':');
        aadBuffer.put(fieldBytes);

        aadBuffer.flip();
        return aadBuffer;
    }

    public static byte[] base64EncodedToBytes(String input) {
        return Base64.getDecoder().decode(input);
    }

    public static byte[] bytesToBase64Encoded(byte[] input) {
        return Base64.getEncoder().encode(input);
    }

    public static String stringToBase64Encoded(String input) {
        return Base64.getEncoder().encodeToString(input.getBytes(StandardCharsets.UTF_8));
    }

    public record EncryptionResult(byte[] cipherText, byte[] iv, ByteBuffer aad) {
        public String getCipherTextInBase64() {
            return Base64.getEncoder().encodeToString(cipherText);
        }

        public String getIvInBase64() {
            return Base64.getEncoder().encodeToString(iv);
        }

        public ByteBuffer getAAD() {
            return aad;
        }
    }
}
