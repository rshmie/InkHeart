package io.inkHeart.dto;

import jakarta.validation.Valid;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Partial update: fields left null keep their current value.
 */
public record UpdateJournalEntryRequest(
        UUID entryUUID,
        @Valid EncryptedPayload encryptedTitle,
        @Valid EncryptedPayload encryptedContent,
        @Valid EncryptedPayload encryptedMood,
        @Valid EncryptedPayload encryptedTags,
        LocalDateTime visibleAfter
) {}
