package io.inkHeart.cli.service.auth;

import com.nimbusds.srp6.SRP6ClientCredentials;
import com.nimbusds.srp6.SRP6ClientSession;
import com.nimbusds.srp6.SRP6VerifierGenerator;
import io.inkHeart.cli.crypto.CryptoUtils;
import io.inkHeart.cli.crypto.KeyDerivation;
import io.inkHeart.cli.crypto.KeyDerivation.PasswordKeys;
import io.inkHeart.cli.dto.FinalLoginResponse;
import io.inkHeart.cli.dto.KdfParams;
import io.inkHeart.cli.dto.LoginChallengeResponse;
import io.inkHeart.cli.dto.LoginVerifyRequest;
import io.inkHeart.cli.dto.RegisterSrpRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigInteger;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static io.inkHeart.cli.service.auth.FakeAuthServer.SRP_PARAMS;
import static io.inkHeart.cli.service.auth.FakeAuthServer.decode;
import static io.inkHeart.cli.service.auth.FakeAuthServer.encode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RegisterServiceTest {
    private static final String EMAIL = "test@example.com";
    private static final char[] PASSWORD = "securePass123".toCharArray();

    private HttpClient mockHttpClient;
    private HttpResponse<String> mockResponse;
    private RegisterService registerService;

    @BeforeEach
    public void setup() {
        mockHttpClient = mock(HttpClient.class);
        mockResponse = mock(HttpResponse.class);
        registerService = new RegisterService(mockHttpClient);
    }

    @Test
    public void testHandleSignUpSuccess() throws Exception {
        when(mockResponse.body()).thenReturn("Registered successfully");
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockResponse);

        HttpResponse<String> response = registerService.handleSignUp(EMAIL, PASSWORD);
        assertEquals("Registered successfully", response.body());

        var requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(mockHttpClient).send(requestCaptor.capture(), any());
        assertTrue(requestCaptor.getValue().bodyPublisher().orElseThrow().contentLength() > 0);
    }

    @Test
    public void testRegistrationSendsKdfSettingsAndAWrappedAccountKey() {
        RegisterSrpRequest request = registerService.prepareRegistration(EMAIL, PASSWORD);

        assertEquals(KdfParams.defaults(), request.getKdfParams());
        assertEquals(16, decode(request.getKdfSalt()).length);
        assertNotNull(request.getWrappedAccountKey());
    }

    @Test
    public void testVerifierIsNotMadeFromTheRawPassword() {
        RegisterSrpRequest request = registerService.prepareRegistration(EMAIL, PASSWORD);

        // The old (insecure) verifier, computed straight from the password with fast SHA-256
        BigInteger rawPasswordVerifier = new SRP6VerifierGenerator(SRP_PARAMS)
                .generateVerifier(new BigInteger(1, decode(request.getSalt())), EMAIL, new String(PASSWORD));

        assertNotEquals(rawPasswordVerifier, new BigInteger(1, decode(request.getVerifier())));
    }

    @Test
    public void testTheSamePasswordCanLogInAndUnlockTheAccountKey() throws Exception {
        RegisterSrpRequest registration = registerService.prepareRegistration(EMAIL, PASSWORD);

        assertLoginWorks(registration, PASSWORD);
    }

    @Test
    public void testSaltStartingWithZeroByteStillLogsIn() throws Exception {
        // Regression: the verifier used to be computed from the raw salt bytes, but login used the
        // salt as a BigInteger, which drops a leading 0x00. About 1 in 256 accounts couldn't log in.
        byte[] srpSalt = CryptoUtils.randomBytes(16);
        srpSalt[0] = 0;
        RegisterSrpRequest registration = registerService.prepareRegistration(EMAIL, PASSWORD, srpSalt);

        assertLoginWorks(registration, PASSWORD);
    }

    /** Runs the full protocol: server challenge, client proof, server proof, then unwrap the account key. */
    private static void assertLoginWorks(RegisterSrpRequest registration, char[] password) throws Exception {
        FakeAuthServer server = new FakeAuthServer(registration);
        LoginChallengeResponse challenge = server.challenge();

        PasswordKeys keys = KeyDerivation.derivePasswordKeys(password, decode(challenge.getKdfSalt()), challenge.getKdfParams());
        SRP6ClientSession client = new SRP6ClientSession();
        client.step1(EMAIL, keys.srpPassword());
        SRP6ClientCredentials proof = client.step2(SRP_PARAMS,
                new BigInteger(1, decode(challenge.getSalt())), new BigInteger(1, decode(challenge.getServerPublicKeyB())));

        LoginVerifyRequest verifyRequest = new LoginVerifyRequest();
        verifyRequest.setSessionId(challenge.getSessionId());
        verifyRequest.setEmail(EMAIL);
        verifyRequest.setClientPublicKey(encode(proof.A.toByteArray()));
        verifyRequest.setClientProof(encode(proof.M1.toByteArray()));
        FinalLoginResponse response = server.verify(verifyRequest);

        assertNotNull(response, "server rejected the client's proof");
        client.step3(new BigInteger(1, decode(response.serverProofM2()))); // throws if M2 is wrong
        assertNotNull(CryptoUtils.unwrapKey(keys.keyEncryptionKey(), response.wrappedAccountKey(), CryptoUtils.accountKeyAAD()));
    }
}
