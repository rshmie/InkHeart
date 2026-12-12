package io.inkHeart.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.nimbusds.srp6.SRP6CryptoParams;
import com.nimbusds.srp6.SRP6Exception;
import com.nimbusds.srp6.SRP6ServerSession;
import io.inkHeart.dto.KdfParams;
import io.inkHeart.dto.LoginChallengeResponse;
import io.inkHeart.dto.LoginVerifyRequest;
import io.inkHeart.dto.RegisterSrpRequest;
import io.inkHeart.entity.User;
import io.inkHeart.exception.EmailAlreadyExistException;
import io.inkHeart.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {
    private static final SRP6CryptoParams SRP_PARAMS = SRP6CryptoParams.getInstance(2048, "SHA-256");
    private static final int MAX_PENDING_LOGINS = 10_000;
    private static final int MOCK_SALT_LENGTH = 16;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final int loginTimeoutSeconds;
    private final byte[] mockSaltKey;

    /**
     * Logins waiting for the client's proof, keyed by a random session ID (not by email, so nobody can
     * overwrite someone else's login). Entries expire, the cache has a size cap, and each ID works once.
     */
    private final Cache<String, PendingLogin> pendingLogins;

    public AuthService(UserRepository userRepository,
                       @Value("${inkheart.auth.login-timeout-seconds:60}") int loginTimeoutSeconds,
                       @Value("${inkheart.auth.mock-salt-secret:${jwt.secret}}") String mockSaltSecret) {
        this.userRepository = userRepository;
        this.loginTimeoutSeconds = loginTimeoutSeconds;
        // A separate key derived from the configured secret, used only for mock salts
        this.mockSaltKey = hmacSha256(mockSaltSecret.getBytes(StandardCharsets.UTF_8), "InkHeart mock-login-salt v1");
        this.pendingLogins = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(loginTimeoutSeconds))
                .maximumSize(MAX_PENDING_LOGINS)
                .build();
    }

    private record PendingLogin(String email, SRP6ServerSession session) {
    }

    /** A successful SRP verification: the server's proof M2 and the user who logged in. */
    public record VerifiedLogin(BigInteger serverProofM2, User user) {
    }

    public User register(RegisterSrpRequest request) {
        if (userRepository.findByEmail(request.getEmail()).isPresent()) {
            throw new EmailAlreadyExistException(request.getEmail());
        }
        User user = new User();
        user.setEmail(request.getEmail());
        user.setSrpSalt(Base64.getDecoder().decode(request.getSalt()));
        user.setSrpVerifier(Base64.getDecoder().decode(request.getVerifier()));
        user.setKdfSalt(Base64.getDecoder().decode(request.getKdfSalt()));
        user.setKdfParams(request.getKdfParams());
        user.setWrappedAccountKey(request.getWrappedAccountKey());
        return userRepository.save(user);
    }

    /**
     * Starts an SRP login. For an email with no account, the answer looks exactly like a real one:
     * same fields, a valid-looking B, and salts that stay the same on every request (derived from a
     * server secret). Otherwise anyone could check whether a given person has an InkHeart account.
     * The verify step then fails just like a wrong password.
     */
    public LoginChallengeResponse startLoginChallenge(String email) {
        Optional<User> user = userRepository.findByEmail(email);
        SRP6ServerSession serverSession = new SRP6ServerSession(SRP_PARAMS, loginTimeoutSeconds);

        BigInteger salt;
        byte[] kdfSalt;
        KdfParams kdfParams;
        BigInteger serverPublicKeyB;
        if (user.isPresent()) {
            salt = new BigInteger(1, user.get().getSrpSalt());
            kdfSalt = user.get().getKdfSalt();
            kdfParams = user.get().getKdfParams();
            serverPublicKeyB = serverSession.step1(email, salt, new BigInteger(1, user.get().getSrpVerifier()));
        } else {
            salt = new BigInteger(1, mockBytes("srp-salt", email));
            kdfSalt = mockBytes("kdf-salt", email);
            kdfParams = KdfParams.CLIENT_DEFAULT;
            // Nimbus's mock mode: B looks real, and step2 always fails with "bad credentials"
            serverPublicKeyB = serverSession.mockStep1(email, salt, randomVerifier());
        }

        String sessionId = UUID.randomUUID().toString();
        pendingLogins.put(sessionId, new PendingLogin(email, serverSession));

        LoginChallengeResponse challengeResponse = new LoginChallengeResponse();
        challengeResponse.setSessionId(sessionId);
        challengeResponse.setSalt(Base64.getEncoder().encodeToString(salt.toByteArray()));
        challengeResponse.setServerPublicKeyB(Base64.getEncoder().encodeToString(serverPublicKeyB.toByteArray()));
        challengeResponse.setKdfSalt(Base64.getEncoder().encodeToString(kdfSalt));
        challengeResponse.setKdfParams(kdfParams);
        return challengeResponse;
    }

    /** 16 bytes that look random but are the same for the same email every time. */
    private byte[] mockBytes(String label, String email) {
        return Arrays.copyOf(hmacSha256(mockSaltKey, label + ":" + email), MOCK_SALT_LENGTH);
    }

    private static BigInteger randomVerifier() {
        return new BigInteger(SRP_PARAMS.N.bitLength() - 1, SECURE_RANDOM);
    }

    private static byte[] hmacSha256(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    /**
     * @return the verified login, or null if the session is unknown, used, expired or for another email
     * @throws SRP6Exception if the client's proof is wrong
     */
    public VerifiedLogin verifyLogin(LoginVerifyRequest verifyRequest) throws SRP6Exception {
        // Remove first: a session gets exactly one attempt, whether it succeeds or fails
        PendingLogin pending = pendingLogins.asMap().remove(verifyRequest.getSessionId());
        if (pending == null || !pending.email().equals(verifyRequest.getEmail()) || pending.session().hasTimedOut()) {
            return null;
        }

        BigInteger clientPublicKeyA = new BigInteger(1, Base64.getDecoder().decode(verifyRequest.getClientPublicKey()));
        BigInteger clientProofM1 = new BigInteger(1, Base64.getDecoder().decode(verifyRequest.getClientProof()));
        BigInteger serverProofM2 = pending.session().step2(clientPublicKeyA, clientProofM1);

        return userRepository.findByEmail(pending.email())
                .map(user -> new VerifiedLogin(serverProofM2, user))
                .orElse(null);
    }
}
