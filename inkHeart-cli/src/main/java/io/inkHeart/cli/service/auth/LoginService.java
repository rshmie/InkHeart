package io.inkHeart.cli.service.auth;

import com.nimbusds.srp6.SRP6ClientCredentials;
import com.nimbusds.srp6.SRP6ClientSession;
import com.nimbusds.srp6.SRP6CryptoParams;
import com.nimbusds.srp6.SRP6Exception;
import io.inkHeart.cli.crypto.CryptoUtils;
import io.inkHeart.cli.crypto.KeyDerivation;
import io.inkHeart.cli.crypto.KeyDerivation.PasswordKeys;
import io.inkHeart.cli.dto.FinalLoginResponse;
import io.inkHeart.cli.dto.LoginChallengeRequest;
import io.inkHeart.cli.dto.LoginChallengeResponse;
import io.inkHeart.cli.dto.LoginVerifyRequest;
import io.inkHeart.cli.util.JsonUtil;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.util.Base64;

import static io.inkHeart.cli.CliApplication.API_URL;
import static io.inkHeart.cli.crypto.CryptoConstants.SRP_BITS;
import static io.inkHeart.cli.crypto.CryptoConstants.SRP_HASH;

public class LoginService {

    private final HttpClient httpClient;

    public LoginService(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * SRP login, then unlock the account key:
     * <ol>
     *     <li>Ask the server for the SRP salt, its public value B, and this account's Argon2id salt and settings.</li>
     *     <li>Derive the auth key and key-encryption key from the password.</li>
     *     <li>Prove knowledge of the auth key (SRP, A and M1) without sending it.</li>
     *     <li>Check the server's proof M2, so the server is authenticated too.</li>
     *     <li>Unwrap the account key the server returns after a successful proof.</li>
     * </ol>
     */
    public LoginResult handleLogin(String email, char[] password) throws IOException, InterruptedException {
        LoginChallengeResponse challenge = getLoginChallengeResponse(email);
        if (challenge == null) {
            return LoginResult.failure("Login failed: Invalid email or server error.");
        }

        PasswordKeys passwordKeys;
        try {
            passwordKeys = KeyDerivation.derivePasswordKeys(password, decode(challenge.getKdfSalt()), challenge.getKdfParams());
        } catch (IllegalArgumentException e) {
            return LoginResult.failure("Login failed: the server sent unsafe key-derivation settings.");
        }

        try {
            SRP6ClientSession clientSession = new SRP6ClientSession();
            clientSession.step1(email, passwordKeys.srpPassword());

            // Compute the shared secret 'S' and the client's proof 'M1'
            SRP6ClientCredentials clientProof;
            try {
                clientProof = clientSession.step2(SRP6CryptoParams.getInstance(SRP_BITS, SRP_HASH),
                        new BigInteger(1, decode(challenge.getSalt())),
                        new BigInteger(1, decode(challenge.getServerPublicKeyB())));
            } catch (SRP6Exception e) {
                return LoginResult.failure("Login failed: the server's response was invalid.");
            }

            LoginVerifyRequest verifyRequest = new LoginVerifyRequest();
            verifyRequest.setSessionId(challenge.getSessionId());
            verifyRequest.setEmail(email);
            verifyRequest.setClientPublicKey(Base64.getEncoder().encodeToString(clientProof.A.toByteArray()));
            verifyRequest.setClientProof(Base64.getEncoder().encodeToString(clientProof.M1.toByteArray()));

            FinalLoginResponse verifyResponse = sendLoginVerify(verifyRequest);
            if (verifyResponse == null || verifyResponse.wrappedAccountKey() == null) {
                return LoginResult.failure("Login failed. Please check your password.");
            }

            // Mutual authentication: M2 proves the server holds this account's verifier. Check it before
            // trusting anything else in the response (the token or the wrapped account key).
            try {
                clientSession.step3(new BigInteger(1, decode(verifyResponse.serverProofM2())));
            } catch (SRP6Exception | IllegalArgumentException e) {
                return LoginResult.failure("Login failed: the server could not prove it is the real InkHeart server.");
            }

            SecretKey accountKey;
            try {
                accountKey = CryptoUtils.unwrapKey(passwordKeys.keyEncryptionKey(), verifyResponse.wrappedAccountKey(), CryptoUtils.accountKeyAAD());
            } catch (GeneralSecurityException e) {
                return LoginResult.failure("Login failed: could not unlock your journal key.");
            }
            return LoginResult.success(verifyResponse.jwtToken(), accountKey);
        } finally {
            passwordKeys.wipe();
        }
    }

    /**
     * Sends the request to /login/challenge and gets response back from the server
     *
     * @param email - User ID used to log in
     * @return LoginChallengeResponse, or null if the server refused
     */
    LoginChallengeResponse getLoginChallengeResponse(String email) throws IOException, InterruptedException {
        String challengeRequestJson = JsonUtil.getObjectMapper().writeValueAsString(new LoginChallengeRequest(email));

        HttpRequest challengeHttpRequest = HttpRequest.newBuilder()
                .uri(URI.create(API_URL + "/login/challenge"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(challengeRequestJson))
                .build();

        var challengeResponse = this.httpClient.send(challengeHttpRequest, HttpResponse.BodyHandlers.ofString());
        if (challengeResponse.statusCode() != 200) {
            return null;
        }
        return JsonUtil.getObjectMapper().readValue(challengeResponse.body(), LoginChallengeResponse.class);
    }

    /**
     * Sends A and M1 to /login/verify.
     *
     * @return the server's proof M2, the JWT and the wrapped account key, or null if the server refused
     */
    FinalLoginResponse sendLoginVerify(LoginVerifyRequest verifyRequest) throws IOException, InterruptedException {
        var verifyRequestJson = JsonUtil.getObjectMapper().writeValueAsString(verifyRequest);
        HttpRequest verifyHttpRequest = HttpRequest.newBuilder()
                .uri(URI.create(API_URL + "/login/verify"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(verifyRequestJson))
                .build();

        var loginVerifyResponse = this.httpClient.send(verifyHttpRequest, HttpResponse.BodyHandlers.ofString());
        if (loginVerifyResponse.statusCode() != 200) {
            return null;
        }
        return JsonUtil.getObjectMapper().readValue(loginVerifyResponse.body(), FinalLoginResponse.class);
    }

    private static byte[] decode(String base64) {
        if (base64 == null) {
            throw new IllegalArgumentException("Missing value in the server's response");
        }
        return Base64.getDecoder().decode(base64);
    }
}
