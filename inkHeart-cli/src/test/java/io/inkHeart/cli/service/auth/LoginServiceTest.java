package io.inkHeart.cli.service.auth;

import io.inkHeart.cli.crypto.CryptoUtils;
import io.inkHeart.cli.crypto.KeyDerivation;
import io.inkHeart.cli.dto.KdfParams;
import io.inkHeart.cli.dto.LoginVerifyRequest;
import io.inkHeart.cli.dto.RegisterSrpRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import javax.crypto.SecretKey;
import java.net.http.HttpClient;

import static io.inkHeart.cli.service.auth.FakeAuthServer.decode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Logs in against {@link FakeAuthServer}, which plays the backend's side of SRP with a real registration.
 * Only the HTTP calls are replaced.
 */
class LoginServiceTest {
    private static final String EMAIL = "test@example.com";
    private static final char[] PASSWORD = "testPassword".toCharArray();

    private RegisterSrpRequest registration;
    private FakeAuthServer server;
    private LoginService loginService;

    @BeforeEach
    public void setup() throws Exception {
        registration = new RegisterService(mock(HttpClient.class)).prepareRegistration(EMAIL, PASSWORD);
        server = new FakeAuthServer(registration);

        loginService = Mockito.spy(new LoginService(mock(HttpClient.class)));
        doAnswer(invocation -> server.challenge()).when(loginService).getLoginChallengeResponse(EMAIL);
        doAnswer(invocation -> server.verify(invocation.getArgument(0))).when(loginService).sendLoginVerify(any(LoginVerifyRequest.class));
    }

    @Test
    public void testCorrectPasswordLogsInAndUnlocksTheAccountKey() throws Exception {
        LoginResult result = loginService.handleLogin(EMAIL, PASSWORD);

        assertTrue(result.succeeded(), result.message());
        assertEquals("fake-jwt", result.jwtToken());
        // The unlocked key is the one created at registration
        SecretKey expected = CryptoUtils.unwrapKey(
                KeyDerivation.derivePasswordKeys(PASSWORD, decode(registration.getKdfSalt()), registration.getKdfParams()).keyEncryptionKey(),
                registration.getWrappedAccountKey(), CryptoUtils.accountKeyAAD());
        assertArrayEquals(expected.getEncoded(), result.accountKey().getEncoded());
    }

    @Test
    public void testWrongPasswordFails() throws Exception {
        LoginResult result = loginService.handleLogin(EMAIL, "wrongPassword".toCharArray());

        assertFalse(result.succeeded());
        assertNull(result.accountKey());
        assertEquals("Login failed. Please check your password.", result.message());
    }

    @Test
    public void testServerThatCannotProveItHoldsTheVerifierIsRejected() throws Exception {
        // An impostor says "login OK" and hands back a token, but its M2 proof is wrong
        server.actAsImpostor();

        LoginResult result = loginService.handleLogin(EMAIL, PASSWORD);

        assertFalse(result.succeeded());
        assertNull(result.jwtToken(), "the impostor's token must not be used");
        assertNull(result.accountKey());
        assertEquals("Login failed: the server could not prove it is the real InkHeart server.", result.message());
    }

    @Test
    public void testHandleLoginWithInvalidEmail() throws Exception {
        doReturn(null).when(loginService).getLoginChallengeResponse(any());

        LoginResult result = loginService.handleLogin("bad@example.com", "irrelevant".toCharArray());

        assertFalse(result.succeeded());
        assertEquals("Login failed: Invalid email or server error.", result.message());
    }

    @Test
    public void testRefusesWeakKeyDerivationSettingsFromTheServer() throws Exception {
        // A malicious server tries to make the client derive its keys cheaply
        server.sendKdfParams(new KdfParams(1, 1024, 1, 1));

        LoginResult result = loginService.handleLogin(EMAIL, PASSWORD);

        assertFalse(result.succeeded());
        assertEquals("Login failed: the server sent unsafe key-derivation settings.", result.message());
        verify(loginService, never()).sendLoginVerify(any());
    }

    @Test
    public void testPasswordIsNotModifiedByLogin() throws Exception {
        // LoginCommand wipes the password after login; the service itself must not depend on that order
        char[] password = PASSWORD.clone();
        loginService.handleLogin(EMAIL, password);
        assertArrayEquals(PASSWORD, password);
    }
}
