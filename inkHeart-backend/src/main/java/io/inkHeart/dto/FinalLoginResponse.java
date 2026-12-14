package io.inkHeart.dto;

/**
 * @param wrappedAccountKey the account key, still encrypted with the client's key-encryption key.
 *                          Only returned after the SRP proof succeeds.
 */
public record FinalLoginResponse (String serverProofM2, String jwtToken,
                                  String message, EncryptedPayload wrappedAccountKey) {
}
