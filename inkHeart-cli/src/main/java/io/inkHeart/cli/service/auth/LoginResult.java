package io.inkHeart.cli.service.auth;

import javax.crypto.SecretKey;

/**
 * Outcome of a login attempt. On success it carries the session token and the unwrapped account key.
 */
public record LoginResult(String jwtToken, SecretKey accountKey, String message) {

    public static LoginResult success(String jwtToken, SecretKey accountKey) {
        return new LoginResult(jwtToken, accountKey, "Client is authenticated successfully");
    }

    public static LoginResult failure(String message) {
        return new LoginResult(null, null, message);
    }

    public boolean succeeded() {
        return jwtToken != null && accountKey != null;
    }
}
