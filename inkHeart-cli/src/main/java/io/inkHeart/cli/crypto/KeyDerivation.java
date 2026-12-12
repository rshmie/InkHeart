package io.inkHeart.cli.crypto;

import io.inkHeart.cli.dto.KdfParams;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.generators.HKDFBytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.bouncycastle.crypto.params.HKDFParameters;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import static io.inkHeart.cli.crypto.CryptoConstants.*;

/**
 * Turns the password into the two keys the client needs:
 * <pre>
 * password + kdfSalt --Argon2id--> masterKey --HKDF "auth"--> authKey  (SRP's input; the server keeps a verifier of it)
 *                                            --HKDF "kek" --> kek      (wraps the account key; never leaves the client)
 * </pre>
 * Argon2id is the only slow step, and every route from the server's data back to the password
 * goes through it: guessing against the SRP verifier now costs a full Argon2 run per guess.
 */
public final class KeyDerivation {

    private KeyDerivation() {
    }

    /**
     * Keys derived from the password. Call {@link #wipe()} as soon as they've been used.
     */
    public record PasswordKeys(byte[] authKey, byte[] kek) {

        /**
         * SRP's "password" input. Nimbus SRP takes a String, so this copy can't be wiped from memory.
         * It's acceptable: the auth key can log in, but it can't decrypt anything.
         */
        public String srpPassword() {
            return Base64.getEncoder().encodeToString(authKey);
        }

        public SecretKey keyEncryptionKey() {
            return new SecretKeySpec(kek, "AES");
        }

        public void wipe() {
            Arrays.fill(authKey, (byte) 0);
            Arrays.fill(kek, (byte) 0);
        }
    }

    public static PasswordKeys derivePasswordKeys(char[] password, byte[] kdfSalt, KdfParams params) {
        requireAcceptable(params);
        if (kdfSalt == null || kdfSalt.length < KDF_SALT_SIZE) {
            throw new IllegalArgumentException("Key-derivation salt is missing or too short");
        }
        byte[] masterKey = argon2id(password, kdfSalt, params);
        try {
            return new PasswordKeys(hkdf(masterKey, HKDF_INFO_AUTH), hkdf(masterKey, HKDF_INFO_KEK));
        } finally {
            Arrays.fill(masterKey, (byte) 0);
        }
    }

    /**
     * Rejects settings weaker than this client's defaults, or so large they would hang it.
     * The settings come from the server at login, so they must not be trusted blindly.
     */
    public static void requireAcceptable(KdfParams params) {
        if (params == null
                || params.version() != KDF_VERSION
                || params.iterations() < ARGON2_MIN_ITERATIONS || params.iterations() > ARGON2_MAX_ITERATIONS
                || params.memoryKiB() < ARGON2_MIN_MEMORY_KIB || params.memoryKiB() > ARGON2_MAX_MEMORY_KIB
                || params.parallelism() < 1 || params.parallelism() > ARGON2_MAX_PARALLELISM) {
            throw new IllegalArgumentException("Unacceptable key-derivation settings: " + params);
        }
    }

    static byte[] argon2id(char[] password, byte[] salt, KdfParams params) {
        Argon2Parameters argon2Parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(salt)
                .withParallelism(params.parallelism())
                .withMemoryAsKB(params.memoryKiB())
                .withIterations(params.iterations())
                .build();
        Argon2BytesGenerator generator = new Argon2BytesGenerator();
        generator.init(argon2Parameters);
        byte[] masterKey = new byte[KEY_SIZE_BYTES];
        generator.generateBytes(password, masterKey);
        return masterKey;
    }

    static byte[] hkdf(byte[] inputKey, String info) {
        HKDFBytesGenerator hkdf = new HKDFBytesGenerator(new SHA256Digest());
        hkdf.init(new HKDFParameters(inputKey, null, info.getBytes(StandardCharsets.UTF_8)));
        byte[] out = new byte[KEY_SIZE_BYTES];
        hkdf.generateBytes(out, 0, out.length);
        return out;
    }
}
