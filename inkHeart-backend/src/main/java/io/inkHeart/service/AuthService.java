package io.inkHeart.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.nimbusds.srp6.SRP6CryptoParams;
import com.nimbusds.srp6.SRP6Exception;
import com.nimbusds.srp6.SRP6ServerSession;
import io.inkHeart.dto.LoginChallengeResponse;
import io.inkHeart.dto.LoginVerifyRequest;
import io.inkHeart.dto.RegisterSrpRequest;
import io.inkHeart.entity.User;
import io.inkHeart.exception.EmailAlreadyExistException;
import io.inkHeart.exception.EmailNotFoundException;
import io.inkHeart.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

@Service
public class AuthService {
    private static final SRP6CryptoParams SRP_PARAMS = SRP6CryptoParams.getInstance(2048, "SHA-256");
    private static final int MAX_PENDING_LOGINS = 10_000;

    private final UserRepository userRepository;
    private final int loginTimeoutSeconds;

    /**
     * Logins waiting for the client's proof, keyed by a random session ID (not by email, so nobody can
     * overwrite someone else's login). Entries expire, the cache has a size cap, and each ID works once.
     */
    private final Cache<String, PendingLogin> pendingLogins;

    public AuthService(UserRepository userRepository,
                       @Value("${inkheart.auth.login-timeout-seconds:60}") int loginTimeoutSeconds) {
        this.userRepository = userRepository;
        this.loginTimeoutSeconds = loginTimeoutSeconds;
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

    public LoginChallengeResponse startLoginChallenge(String email) {
        var user = userRepository.findByEmail(email)
                .orElseThrow(() -> new EmailNotFoundException(email));

        BigInteger salt = new BigInteger(1, user.getSrpSalt());
        BigInteger verifier = new BigInteger(1, user.getSrpVerifier());

        SRP6ServerSession serverSession = new SRP6ServerSession(SRP_PARAMS, loginTimeoutSeconds);
        BigInteger serverPublicKeyB = serverSession.step1(email, salt, verifier);
        String sessionId = UUID.randomUUID().toString();
        pendingLogins.put(sessionId, new PendingLogin(email, serverSession));

        LoginChallengeResponse challengeResponse = new LoginChallengeResponse();
        challengeResponse.setSessionId(sessionId);
        challengeResponse.setSalt(Base64.getEncoder().encodeToString(salt.toByteArray()));
        challengeResponse.setServerPublicKeyB(Base64.getEncoder().encodeToString(serverPublicKeyB.toByteArray()));
        challengeResponse.setKdfSalt(Base64.getEncoder().encodeToString(user.getKdfSalt()));
        challengeResponse.setKdfParams(user.getKdfParams());
        return challengeResponse;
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
