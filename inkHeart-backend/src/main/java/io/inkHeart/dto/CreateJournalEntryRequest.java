package io.inkHeart.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 *  Used for creating a new Journal Entry.
 *  Tags are encrypted together as one JSON array, so the server can't see how many there are.
 *  When visibleAfter is absent, the entry is visible immediately.
*/
public record CreateJournalEntryRequest(
        @NotNull UUID entryUUID,
        @NotNull @Valid EncryptedPayload wrappedEntryKey, // this entry's key, encrypted with the account key
        @NotNull @Valid EncryptedPayload encryptedTitle,
        @NotNull @Valid EncryptedPayload encryptedContent,
        @Valid EncryptedPayload encryptedTags,
        @Valid EncryptedPayload encryptedMood,
        @FutureOrPresent LocalDateTime visibleAfter
) {

}
