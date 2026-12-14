package io.inkHeart.cli.dto;

import jakarta.validation.constraints.FutureOrPresent;

import java.time.LocalDateTime;
import java.util.UUID;

public record JournalGetResponse(
        Long id,
        UUID entryUUID,
        EncryptedPayload wrappedEntryKey, // this entry's key, encrypted with the account key
        EncryptedPayload encryptedTitle,
        EncryptedPayload encryptedContent,
        EncryptedPayload encryptedMood,
        EncryptedPayload encryptedTags,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        @FutureOrPresent LocalDateTime visibleAfter
) {

}
