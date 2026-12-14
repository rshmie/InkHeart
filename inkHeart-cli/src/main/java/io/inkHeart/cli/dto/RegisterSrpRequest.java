package io.inkHeart.cli.dto;

/**
 * Everything the server stores for a new account. None of it lets the server read entries:
 * the verifier is derived through Argon2id, and the account key arrives wrapped (encrypted).
 */
public class RegisterSrpRequest {
    private String email;
    private String salt; // SRP salt, Base64
    private String verifier; // SRP verifier of the auth key, Base64
    private String kdfSalt; // Argon2id salt, Base64
    private KdfParams kdfParams;
    private EncryptedPayload wrappedAccountKey; // account key, encrypted with the key-encryption key

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getSalt() {
        return salt;
    }

    public void setSalt(String salt) {
        this.salt = salt;
    }

    public String getVerifier() {
        return verifier;
    }

    public void setVerifier(String verifier) {
        this.verifier = verifier;
    }

    public String getKdfSalt() {
        return kdfSalt;
    }

    public void setKdfSalt(String kdfSalt) {
        this.kdfSalt = kdfSalt;
    }

    public KdfParams getKdfParams() {
        return kdfParams;
    }

    public void setKdfParams(KdfParams kdfParams) {
        this.kdfParams = kdfParams;
    }

    public EncryptedPayload getWrappedAccountKey() {
        return wrappedAccountKey;
    }

    public void setWrappedAccountKey(EncryptedPayload wrappedAccountKey) {
        this.wrappedAccountKey = wrappedAccountKey;
    }
}
