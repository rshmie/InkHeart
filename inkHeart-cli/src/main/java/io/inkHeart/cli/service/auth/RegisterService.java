package io.inkHeart.cli.service.auth;

import com.nimbusds.srp6.SRP6CryptoParams;
import com.nimbusds.srp6.SRP6VerifierGenerator;
import io.inkHeart.cli.crypto.CryptoUtils;
import io.inkHeart.cli.crypto.KeyDerivation;
import io.inkHeart.cli.crypto.KeyDerivation.PasswordKeys;
import io.inkHeart.cli.dto.KdfParams;
import io.inkHeart.cli.dto.RegisterSrpRequest;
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
import static io.inkHeart.cli.crypto.CryptoConstants.*;

public class RegisterService {
    private final HttpClient httpClient;

    public RegisterService(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    public HttpResponse<String> handleSignUp(String email, char[] password) throws IOException, InterruptedException {
        RegisterSrpRequest registerSrpRequest = prepareRegistration(email, password);
        var registerBody = JsonUtil.getObjectMapper().writeValueAsString(registerSrpRequest);

        HttpRequest registerRequest = HttpRequest.newBuilder()
                .uri(URI.create(API_URL + "/register"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(registerBody))
                .build();

        return this.httpClient.send(registerRequest, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Builds the registration request entirely on the client:
     * <ol>
     *     <li>Derive the auth key and key-encryption key from the password (salted Argon2id, then HKDF).</li>
     *     <li>Make the SRP verifier from the auth key, not the raw password.</li>
     *     <li>Create a random account key and send it wrapped (encrypted) by the key-encryption key.</li>
     * </ol>
     */
    RegisterSrpRequest prepareRegistration(String email, char[] password) {
        byte[] srpSalt = new SRP6VerifierGenerator(SRP6CryptoParams.getInstance(SRP_BITS, SRP_HASH)).generateRandomSalt();
        return prepareRegistration(email, password, srpSalt);
    }

    /** Takes the SRP salt as a parameter so tests can check awkward salts, such as one starting with 0x00. */
    RegisterSrpRequest prepareRegistration(String email, char[] password, byte[] srpSaltBytes) {
        byte[] kdfSalt = CryptoUtils.randomBytes(KDF_SALT_SIZE);
        KdfParams kdfParams = KdfParams.defaults();
        PasswordKeys passwordKeys = KeyDerivation.derivePasswordKeys(password, kdfSalt, kdfParams);
        try {
            SRP6VerifierGenerator verifierGenerator = new SRP6VerifierGenerator(SRP6CryptoParams.getInstance(SRP_BITS, SRP_HASH));
            // Use the BigInteger form of the salt, as the server and the login code do. Computing the
            // verifier from the raw bytes broke login whenever a random salt started with a 0x00 byte.
            BigInteger srpSalt = new BigInteger(1, srpSaltBytes);
            BigInteger verifier = verifierGenerator.generateVerifier(srpSalt, email, passwordKeys.srpPassword());

            SecretKey accountKey = CryptoUtils.newRandomKey();

            RegisterSrpRequest request = new RegisterSrpRequest();
            request.setEmail(email);
            request.setSalt(Base64.getEncoder().encodeToString(srpSalt.toByteArray()));
            request.setVerifier(Base64.getEncoder().encodeToString(verifier.toByteArray()));
            request.setKdfSalt(Base64.getEncoder().encodeToString(kdfSalt));
            request.setKdfParams(kdfParams);
            request.setWrappedAccountKey(CryptoUtils.wrapKey(passwordKeys.keyEncryptionKey(), accountKey, CryptoUtils.accountKeyAAD()));
            return request;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not create the account key: " + e.getMessage(), e);
        } finally {
            passwordKeys.wipe();
        }
    }
}
