package io.inkHeart.cli.dto;

import static io.inkHeart.cli.crypto.CryptoConstants.*;

/**
 * Argon2id settings an account was created with. Stored by the server next to the salt,
 * so they can be raised for new accounts without breaking existing ones.
 */
public record KdfParams(int version, int memoryKiB, int iterations, int parallelism) {

    public static KdfParams defaults() {
        return new KdfParams(KDF_VERSION, ARGON2_MEMORY_KIB, ARGON2_ITERATIONS, ARGON2_PARALLELISM);
    }
}
