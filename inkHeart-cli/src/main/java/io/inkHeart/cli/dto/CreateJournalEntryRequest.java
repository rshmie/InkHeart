package io.inkHeart.cli.dto;

import jakarta.validation.constraints.FutureOrPresent;

import java.time.LocalDateTime;
import java.util.UUID;

public record CreateJournalEntryRequest(
        UUID entryUUID,
        EncryptedPayload wrappedEntryKey, // this entry's key, encrypted with the account key
        EncryptedPayload encryptedTitle,
        EncryptedPayload encryptedContent,
        EncryptedPayload encryptedTags,
        EncryptedPayload encryptedMood,
        @FutureOrPresent LocalDateTime visibleAfter
) {

}
