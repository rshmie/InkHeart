package io.inkHeart.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class LoginVerifyRequest {
    @NotBlank @Size(max = 64)
    private String sessionId; // from the challenge response
    @NotBlank @Email @Size(max = 254)
    private String email;
    @NotBlank @Size(max = 1024)
    private String clientPublicKey; // 'A'
    @NotBlank @Size(max = 1024)
    private String clientProof;     // 'M1'
    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getClientPublicKey() {
        return clientPublicKey;
    }

    public void setClientPublicKey(String clientPublicKey) {
        this.clientPublicKey = clientPublicKey;
    }

    public String getClientProof() {
        return clientProof;
    }

    public void setClientProof(String clientProof) {
        this.clientProof = clientProof;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }
}
