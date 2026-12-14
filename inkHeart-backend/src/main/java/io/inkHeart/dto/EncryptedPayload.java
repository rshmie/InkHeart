package io.inkHeart.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Wraps the cipher text and its associated IV
 * @param cipherText - In Base64 format
 * @param iv - In Base64 format
 */
public record EncryptedPayload(
        @NotBlank @Size(max = EncryptedPayload.MAX_CIPHERTEXT_LENGTH) String cipherText,
        @NotBlank @Size(max = EncryptedPayload.MAX_IV_LENGTH) String iv) {

    /** 1 MiB of Base64 text, which is roughly 768 KB of plaintext. */
    public static final int MAX_CIPHERTEXT_LENGTH = 1_048_576;
    public static final int MAX_IV_LENGTH = 64;
}
