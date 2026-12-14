package io.inkHeart.cli.service.auth;

import com.nimbusds.srp6.SRP6CryptoParams;
import com.nimbusds.srp6.SRP6Exception;
import com.nimbusds.srp6.SRP6ServerSession;
import io.inkHeart.cli.dto.FinalLoginResponse;
import io.inkHeart.cli.dto.KdfParams;
import io.inkHeart.cli.dto.LoginChallengeResponse;
import io.inkHeart.cli.dto.LoginVerifyRequest;
import io.inkHeart.cli.dto.RegisterSrpRequest;

import java.math.BigInteger;
import java.util.Base64;

/**
 * Does what the backend's AuthService does with a stored registration, using the same Nimbus SRP
 * library, so the client's login can be tested end to end without HTTP.
 */
class FakeAuthServer {
    static final SRP6CryptoParams SRP_PARAMS = SRP6CryptoParams.getInstance(2048, "SHA-256");
    private static final String SESSION_ID = "fake-session-id";
    private final RegisterSrpRequest storedUser;
    private SRP6ServerSession session;
    private KdfParams kdfParamsToSend;
    private boolean impostor;

    FakeAuthServer(RegisterSrpRequest storedUser) {
        this.storedUser = storedUser;
        this.kdfParamsToSend = storedUser.getKdfParams();
    }

    /** Make the server lie about the Argon2 settings, e.g. to attempt a downgrade. */
    void sendKdfParams(KdfParams kdfParams) {
        this.kdfParamsToSend = kdfParams;
    }

    /**
     * Pretend to be a server that accepts any proof and says "login OK", without really holding the
     * verifier (e.g. a wrong URL or a man in the middle). It can't compute a valid M2.
     * It still returns the real wrapped account key, so the test shows the M2 check alone stops it.
     */
    void actAsImpostor() {
        this.impostor = true;
    }

    LoginChallengeResponse challenge() {
        session = new SRP6ServerSession(SRP_PARAMS);
        BigInteger salt = new BigInteger(1, decode(storedUser.getSalt()));
        BigInteger serverPublicKeyB = session.step1(storedUser.getEmail(), salt, new BigInteger(1, decode(storedUser.getVerifier())));

        LoginChallengeResponse response = new LoginChallengeResponse();
        response.setSessionId(SESSION_ID);
        response.setSalt(encode(salt.toByteArray()));
        response.setServerPublicKeyB(encode(serverPublicKeyB.toByteArray()));
        response.setKdfSalt(storedUser.getKdfSalt());
        response.setKdfParams(kdfParamsToSend);
        return response;
    }

    /** Returns null (like a 401) when the client's proof is wrong. */
    FinalLoginResponse verify(LoginVerifyRequest request) {
        if (!SESSION_ID.equals(request.getSessionId())) {
            return null; // the real server only accepts the session ID it handed out
        }
        if (impostor) {
            BigInteger madeUpProof = new BigInteger(1, io.inkHeart.cli.crypto.CryptoUtils.randomBytes(32));
            return new FinalLoginResponse(encode(madeUpProof.toByteArray()), "impostor-jwt",
                    "Client is authenticated successfully", storedUser.getWrappedAccountKey());
        }
        try {
            BigInteger serverProofM2 = session.step2(
                    new BigInteger(1, decode(request.getClientPublicKey())),
                    new BigInteger(1, decode(request.getClientProof())));
            return new FinalLoginResponse(encode(serverProofM2.toByteArray()), "fake-jwt",
                    "Client is authenticated successfully", storedUser.getWrappedAccountKey());
        } catch (SRP6Exception e) {
            return null;
        }
    }

    static byte[] decode(String base64) {
        return Base64.getDecoder().decode(base64);
    }

    static String encode(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }
}
