package io.inkHeart.service;

import com.nimbusds.srp6.SRP6ClientSession;
import com.nimbusds.srp6.SRP6CryptoParams;
import com.nimbusds.srp6.SRP6VerifierGenerator;
import io.inkHeart.dto.EncryptedPayload;
import io.inkHeart.dto.KdfParams;
import io.inkHeart.dto.LoginChallengeResponse;
import io.inkHeart.dto.LoginVerifyRequest;
import io.inkHeart.entity.User;
import io.inkHeart.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthServiceTest {
    private static final SRP6CryptoParams SRP_PARAMS = SRP6CryptoParams.getInstance(2048, "SHA-256");
    private static final String EMAIL = "timeout@example.com";
    private static final String AUTH_KEY = "auth-key";

    private final UserRepository userRepository = mock(UserRepository.class);

    @BeforeEach
    void setUp() {
        SRP6VerifierGenerator generator = new SRP6VerifierGenerator(SRP_PARAMS);
        BigInteger salt = new BigInteger(1, generator.generateRandomSalt());
        User user = new User();
        user.setEmail(EMAIL);
        user.setSrpSalt(salt.toByteArray());
        user.setSrpVerifier(generator.generateVerifier(salt, EMAIL, AUTH_KEY).toByteArray());
        user.setKdfSalt(new byte[16]);
        user.setKdfParams(new KdfParams(1, 65536, 3, 1));
        user.setWrappedAccountKey(new EncryptedPayload("wrapped", "AAAAAAAAAAAAAAAA"));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
    }

    @Test
    void correctProofWithinTheTimeLimitLogsIn() throws Exception {
        AuthService authService = new AuthService(userRepository, 60, "test-secret");

        assertNotNull(authService.verifyLogin(proofFor(authService.startLoginChallenge(EMAIL))));
    }

    @Test
    void correctProofAfterTheSessionExpiredIsRejected() throws Exception {
        AuthService authService = new AuthService(userRepository, 1, "test-secret");
        LoginVerifyRequest proof = proofFor(authService.startLoginChallenge(EMAIL));

        Thread.sleep(1_500); // let the 1-second session expire

        assertNull(authService.verifyLogin(proof));
    }

    @Test
    void unknownSessionIdIsRejected() throws Exception {
        AuthService authService = new AuthService(userRepository, 60, "test-secret");
        LoginVerifyRequest proof = proofFor(authService.startLoginChallenge(EMAIL));
        proof.setSessionId("made-up-session-id");

        assertNull(authService.verifyLogin(proof));
    }

    private static LoginVerifyRequest proofFor(LoginChallengeResponse challenge) throws Exception {
        SRP6ClientSession client = new SRP6ClientSession();
        client.step1(EMAIL, AUTH_KEY);
        client.step2(SRP_PARAMS, new BigInteger(1, Base64.getDecoder().decode(challenge.getSalt())),
                new BigInteger(1, Base64.getDecoder().decode(challenge.getServerPublicKeyB())));
        LoginVerifyRequest request = new LoginVerifyRequest();
        request.setSessionId(challenge.getSessionId());
        request.setEmail(EMAIL);
        request.setClientPublicKey(Base64.getEncoder().encodeToString(client.getPublicClientValue().toByteArray()));
        request.setClientProof(Base64.getEncoder().encodeToString(client.getClientEvidenceMessage().toByteArray()));
        return request;
    }
}
