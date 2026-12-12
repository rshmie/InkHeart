package io.inkHeart.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class RegisterSrpRequest {
    @NotBlank @Email @Size(max = 254)
    private String email;
    @NotBlank @Size(max = 1024)
    private String salt; // Base64-encoded SRP salt
    @NotBlank @Size(max = 1024)
    private String verifier; // Base64-encoded SRP verifier (of the client's auth key, not the password)
    @NotBlank @Size(min = 16, max = 64)
    private String kdfSalt; // Base64-encoded Argon2id salt
    @NotNull @Valid
    private KdfParams kdfParams;
    @NotNull @Valid
    private EncryptedPayload wrappedAccountKey; // the account key, encrypted on the client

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

}
