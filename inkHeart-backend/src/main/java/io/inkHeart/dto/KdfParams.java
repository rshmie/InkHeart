package io.inkHeart.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Argon2id settings an account was created with. The server never runs Argon2 itself: it only stores
 * these settings and hands them back at login, so the client derives the same keys.
 * The limits stop a client from registering settings so large they'd hang its own later logins.
 */
public record KdfParams(
        @Min(1) @Max(1) int version,
        @Min(8192) @Max(1_048_576) int memoryKiB,
        @Min(1) @Max(20) int iterations,
        @Min(1) @Max(8) int parallelism) {
}
