package io.inkHeart.cli.crypto;

import java.security.SecureRandom;

public final class CryptoConstants {
    // Argon2id settings for new accounts. Each account stores the settings it was created with,
    // so these can be raised later without locking anyone out.
    public static final int KDF_VERSION = 1;
    public static final int ARGON2_ITERATIONS = 3;
    public static final int ARGON2_MEMORY_KIB = 65536; // 64 MiB
    public static final int ARGON2_PARALLELISM = 1;

    // At login the server tells the client which settings to use. Refuse anything weaker than the
    // defaults (a downgrade) or so large that deriving the key would hang the client.
    public static final int ARGON2_MIN_ITERATIONS = ARGON2_ITERATIONS;
    public static final int ARGON2_MAX_ITERATIONS = 20;
    public static final int ARGON2_MIN_MEMORY_KIB = ARGON2_MEMORY_KIB;
    public static final int ARGON2_MAX_MEMORY_KIB = 1_048_576; // 1 GiB
    public static final int ARGON2_MAX_PARALLELISM = 8;

    public static final int KDF_SALT_SIZE = 16;
    public static final int KEY_SIZE_BYTES = 32; // AES-256
    public static final int IV_SIZE = 12; // 96 bits for GCM
    public static final int GCM_TAG_LENGTH = 128;

    // HKDF "info" labels. Different labels turn one master key into unrelated keys,
    // so knowing one of them says nothing about the other.
    public static final String HKDF_INFO_AUTH = "InkHeart v1 auth";
    public static final String HKDF_INFO_KEK = "InkHeart v1 kek";

    // AAD labels that bind each wrapped key to its purpose (and, for entry keys, to its entry)
    public static final String AAD_ACCOUNT_KEY = "InkHeart v1 account-key";
    public static final String AAD_ENTRY_KEY_PREFIX = "InkHeart v1 entry-key:";

    // SRP group, shared with the server
    public static final int SRP_BITS = 2048;
    public static final String SRP_HASH = "SHA-256";

    public static final SecureRandom secureRandom = new SecureRandom();

    private CryptoConstants() {
    }
}
