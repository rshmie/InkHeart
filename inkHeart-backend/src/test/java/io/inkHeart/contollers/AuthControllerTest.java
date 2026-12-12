package io.inkHeart.contollers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.srp6.SRP6ClientSession;
import com.nimbusds.srp6.SRP6CryptoParams;
import com.nimbusds.srp6.SRP6VerifierGenerator;
import io.inkHeart.dto.*;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Plays the client's side of the protocol with Nimbus SRP directly. The server never sees the
 * password or the keys, so the "SRP password" here stands in for the client's Argon2-derived auth key.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AuthControllerTest {
    private static final SRP6CryptoParams SRP_PARAMS = SRP6CryptoParams.getInstance(2048, "SHA-256");
    private static final String TEST_EMAIL = "testuser@example.com";
    private static final String TEST_AUTH_KEY = "base64-of-the-clients-auth-key";
    private static final byte[] KDF_SALT = randomBytes(16);
    private static final KdfParams KDF_PARAMS = new KdfParams(1, 65536, 3, 1);
    private static final EncryptedPayload WRAPPED_ACCOUNT_KEY = new EncryptedPayload("wrapped-account-key", "AAAAAAAAAAAAAAAA");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @Order(1)
    void testRegisterUser() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registration(TEST_EMAIL, TEST_AUTH_KEY))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(TEST_EMAIL));
    }

    @Test
    @Order(2)
    void testFullLoginFlowReturnsKdfSettingsAndWrappedAccountKey() throws Exception {
        LoginChallengeResponse challenge = challenge(TEST_EMAIL);
        // The client needs these to derive its keys again
        assertEquals(Base64.getEncoder().encodeToString(KDF_SALT), challenge.getKdfSalt());
        assertEquals(KDF_PARAMS, challenge.getKdfParams());

        mockMvc.perform(post("/api/auth/login/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clientProof(TEST_EMAIL, TEST_AUTH_KEY, challenge))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Client is authenticated successfully"))
                .andExpect(jsonPath("$.jwtToken").isNotEmpty())
                .andExpect(jsonPath("$.serverProofM2").isNotEmpty())
                .andExpect(jsonPath("$.wrappedAccountKey.cipherText").value(WRAPPED_ACCOUNT_KEY.cipherText()));
    }

    @Test
    @Order(3)
    void testWrongPasswordIsRejectedWithoutReleasingTheAccountKey() throws Exception {
        LoginChallengeResponse challenge = challenge(TEST_EMAIL);

        mockMvc.perform(post("/api/auth/login/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clientProof(TEST_EMAIL, "wrong-auth-key", challenge))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.jwtToken").doesNotExist())
                .andExpect(jsonPath("$.wrappedAccountKey").doesNotExist());
    }

    @Test
    @Order(4)
    void testUnknownEmailGetsAChallengeThatLooksLikeARealOne() throws Exception {
        // Before: unknown emails got a 404, so anyone could check who has an InkHeart account
        String real = challengeJson(TEST_EMAIL);
        String unknown = challengeJson("nobody@example.com");

        assertEquals(objectMapper.readTree(real).properties().stream().map(java.util.Map.Entry::getKey).toList(),
                objectMapper.readTree(unknown).properties().stream().map(java.util.Map.Entry::getKey).toList(),
                "same fields in the same order");
        LoginChallengeResponse realChallenge = objectMapper.readValue(real, LoginChallengeResponse.class);
        LoginChallengeResponse unknownChallenge = objectMapper.readValue(unknown, LoginChallengeResponse.class);
        assertEquals(realChallenge.getKdfParams(), unknownChallenge.getKdfParams());
        assertEquals(Base64.getDecoder().decode(realChallenge.getKdfSalt()).length,
                Base64.getDecoder().decode(unknownChallenge.getKdfSalt()).length);
    }

    @Test
    @Order(4)
    void testUnknownEmailGetsTheSameSaltsEveryTime() throws Exception {
        // A salt that changed on every request would give the fake away
        LoginChallengeResponse first = challenge("nobody@example.com");
        LoginChallengeResponse second = challenge("nobody@example.com");
        LoginChallengeResponse otherUnknown = challenge("someone-else@example.com");

        assertEquals(first.getSalt(), second.getSalt());
        assertEquals(first.getKdfSalt(), second.getKdfSalt());
        assertNotEquals(first.getServerPublicKeyB(), second.getServerPublicKeyB()); // fresh B each time, like a real account
        assertNotEquals(first.getSalt(), otherUnknown.getSalt());
    }

    @Test
    @Order(4)
    void testUnknownEmailFailsExactlyLikeAWrongPassword() throws Exception {
        String unknownEmail = mockMvc.perform(post("/api/auth/login/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clientProof("nobody@example.com", TEST_AUTH_KEY, challenge("nobody@example.com")))))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String wrongPassword = mockMvc.perform(post("/api/auth/login/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clientProof(TEST_EMAIL, "wrong-auth-key", challenge(TEST_EMAIL)))))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertEquals(wrongPassword, unknownEmail);
    }

    @Test
    @Order(5)
    void testRegisterWithInvalidEmailReturnsBadRequest() throws Exception {
        RegisterSrpRequest request = registration("not-an-email", TEST_AUTH_KEY);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.email").exists());
    }

    @Test
    @Order(6)
    void testRegisterWithoutWrappedAccountKeyReturnsBadRequest() throws Exception {
        RegisterSrpRequest request = registration("no-key@example.com", TEST_AUTH_KEY);
        request.setWrappedAccountKey(null);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.wrappedAccountKey").exists());
    }

    @Test
    @Order(7)
    void testTwoChallengesForTheSameEmailDontInterfere() throws Exception {
        // Before: sessions were keyed by email, so a second challenge (from anyone) replaced the first
        LoginChallengeResponse mine = challenge(TEST_EMAIL);
        LoginChallengeResponse someoneElses = challenge(TEST_EMAIL);

        verify(clientProof(TEST_EMAIL, TEST_AUTH_KEY, mine)).andExpect(status().isOk());
        verify(clientProof(TEST_EMAIL, TEST_AUTH_KEY, someoneElses)).andExpect(status().isOk());
    }

    @Test
    @Order(8)
    void testASessionCanOnlyBeUsedOnce() throws Exception {
        LoginVerifyRequest proof = clientProof(TEST_EMAIL, TEST_AUTH_KEY, challenge(TEST_EMAIL));

        verify(proof).andExpect(status().isOk());
        verify(proof).andExpect(status().isUnauthorized()); // replaying the same request fails
    }

    @Test
    @Order(9)
    void testAFailedAttemptUsesUpTheSession() throws Exception {
        LoginChallengeResponse challenge = challenge(TEST_EMAIL);

        verify(clientProof(TEST_EMAIL, "wrong-auth-key", challenge)).andExpect(status().isUnauthorized());
        // The right password can't reuse the session after a failed try: one guess per challenge
        verify(clientProof(TEST_EMAIL, TEST_AUTH_KEY, challenge)).andExpect(status().isUnauthorized());
    }

    @Test
    @Order(10)
    void testASessionCannotBeUsedForAnotherEmail() throws Exception {
        String otherEmail = "other@example.com";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registration(otherEmail, TEST_AUTH_KEY))))
                .andExpect(status().isCreated());

        LoginVerifyRequest proof = clientProof(otherEmail, TEST_AUTH_KEY, challenge(otherEmail));
        proof.setSessionId(challenge(TEST_EMAIL).getSessionId()); // a session started for a different account

        verify(proof).andExpect(status().isUnauthorized());
    }

    @Test
    @Order(11)
    void testVerifyWithoutSessionIdIsABadRequest() throws Exception {
        LoginVerifyRequest proof = clientProof(TEST_EMAIL, TEST_AUTH_KEY, challenge(TEST_EMAIL));
        proof.setSessionId(null);

        verify(proof).andExpect(status().isBadRequest());
    }

    private org.springframework.test.web.servlet.ResultActions verify(LoginVerifyRequest proof) throws Exception {
        return mockMvc.perform(post("/api/auth/login/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(proof)));
    }

    private static RegisterSrpRequest registration(String email, String srpPassword) {
        SRP6VerifierGenerator verifierGenerator = new SRP6VerifierGenerator(SRP_PARAMS);
        // BigInteger salt, as the real client does: raw salt bytes starting with 0x00 used to break login
        BigInteger salt = new BigInteger(1, verifierGenerator.generateRandomSalt());
        BigInteger verifier = verifierGenerator.generateVerifier(salt, email, srpPassword);

        RegisterSrpRequest request = new RegisterSrpRequest();
        request.setEmail(email);
        request.setSalt(Base64.getEncoder().encodeToString(salt.toByteArray()));
        request.setVerifier(Base64.getEncoder().encodeToString(verifier.toByteArray()));
        request.setKdfSalt(Base64.getEncoder().encodeToString(KDF_SALT));
        request.setKdfParams(KDF_PARAMS);
        request.setWrappedAccountKey(WRAPPED_ACCOUNT_KEY);
        return request;
    }

    private LoginChallengeResponse challenge(String email) throws Exception {
        return objectMapper.readValue(challengeJson(email), LoginChallengeResponse.class);
    }

    private String challengeJson(String email) throws Exception {
        LoginChallengeRequest challengeRequest = new LoginChallengeRequest();
        challengeRequest.setEmail(email);
        MvcResult result = mockMvc.perform(post("/api/auth/login/challenge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(challengeRequest)))
                .andExpect(status().isOk())
                .andReturn();
        return result.getResponse().getContentAsString();
    }

    private static LoginVerifyRequest clientProof(String email, String srpPassword, LoginChallengeResponse challenge) throws Exception {
        SRP6ClientSession clientSession = new SRP6ClientSession();
        clientSession.step1(email, srpPassword);
        clientSession.step2(SRP_PARAMS,
                new BigInteger(1, Base64.getDecoder().decode(challenge.getSalt())),
                new BigInteger(1, Base64.getDecoder().decode(challenge.getServerPublicKeyB())));

        LoginVerifyRequest verifyRequest = new LoginVerifyRequest();
        verifyRequest.setSessionId(challenge.getSessionId());
        verifyRequest.setEmail(email);
        verifyRequest.setClientPublicKey(Base64.getEncoder().encodeToString(clientSession.getPublicClientValue().toByteArray()));
        verifyRequest.setClientProof(Base64.getEncoder().encodeToString(clientSession.getClientEvidenceMessage().toByteArray()));
        return verifyRequest;
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }
}
