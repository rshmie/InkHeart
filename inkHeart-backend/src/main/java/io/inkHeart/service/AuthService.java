package io.inkHeart.service;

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
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuthService {
    private static final SRP6CryptoParams SRP_PARAMS = SRP6CryptoParams.getInstance(2048, "SHA-256");

    private final UserRepository userRepository;
    private final Map<String, SRP6ServerSession> srpSessionsMap; // Session cache to be improved
    public AuthService(UserRepository userRepository) {
        this.userRepository = userRepository;
        this.srpSessionsMap = new ConcurrentHashMap<>();
    }

    public Map<String, SRP6ServerSession> getSrpSessionsMap() {
        return srpSessionsMap;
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

        SRP6ServerSession serverSession = new SRP6ServerSession(SRP_PARAMS);
        BigInteger serverPublicKeyB = serverSession.step1(email, salt, verifier);
        srpSessionsMap.put(email, serverSession);

        LoginChallengeResponse challengeResponse = new LoginChallengeResponse();
        challengeResponse.setSalt(Base64.getEncoder().encodeToString(salt.toByteArray()));
        challengeResponse.setServerPublicKeyB(Base64.getEncoder().encodeToString(serverPublicKeyB.toByteArray()));
        challengeResponse.setKdfSalt(Base64.getEncoder().encodeToString(user.getKdfSalt()));
        challengeResponse.setKdfParams(user.getKdfParams());
        return challengeResponse;
    }

    /**
     * @return the verified login, or null if there is no pending challenge for this email
     * @throws SRP6Exception if the client's proof is wrong
     */
    public VerifiedLogin verifyLogin(LoginVerifyRequest verifyRequest) throws SRP6Exception {
        String email = verifyRequest.getEmail();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new EmailNotFoundException(email));

        SRP6ServerSession serverSession = srpSessionsMap.get(email);
        if (serverSession == null) {
            return null;
        }
        BigInteger clientPublicKeyA = new BigInteger(1, Base64.getDecoder().decode(verifyRequest.getClientPublicKey()));
        BigInteger clientProofM1 = new BigInteger(1, Base64.getDecoder().decode(verifyRequest.getClientProof()));
        BigInteger serverProofM2 = serverSession.step2(clientPublicKeyA, clientProofM1);
        srpSessionsMap.remove(email);

        return new VerifiedLogin(serverProofM2, user);
    }
}
