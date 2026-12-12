package io.inkHeart.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class RegisterSrpRequest {
    @NotBlank @Email @Size(max = 254)
    private String email;
    @NotBlank @Size(max = 1024)
    private String salt; // Base64-encoded SRP salt
    @NotBlank @Size(max = 1024)
    private String verifier; // Base64-encoded SRP verifier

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
