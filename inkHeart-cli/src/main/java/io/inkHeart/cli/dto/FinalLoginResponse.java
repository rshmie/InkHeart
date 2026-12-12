package io.inkHeart.cli.dto;

/**
 * @param wrappedAccountKey the account key, encrypted with the key-encryption key.
 *                          Only sent after the SRP proof succeeds.
 */
public record FinalLoginResponse (String serverProofM2, String jwtToken, String message, EncryptedPayload wrappedAccountKey){
}
