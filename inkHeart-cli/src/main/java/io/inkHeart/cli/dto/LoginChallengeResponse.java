package io.inkHeart.cli.dto;

public class LoginChallengeResponse {
    private String salt; // SRP salt, Base64
    private String serverPublicKeyB; // 'B', Base64
    private String kdfSalt; // Argon2id salt, Base64
    private KdfParams kdfParams;

    public String getSalt() {
        return salt;
    }

    public void setSalt(String salt) {
        this.salt = salt;
    }

    public String getServerPublicKeyB() {
        return serverPublicKeyB;
    }

    public void setServerPublicKeyB(String serverPublicKeyB) {
        this.serverPublicKeyB = serverPublicKeyB;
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
}
