package io.inkHeart.dto;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 *  Returns complete information about the respective journal entry
 */
public record JournalGetResponse (
        Long id,
        UUID entryUUID,
        EncryptedPayload wrappedEntryKey, // this entry's key, encrypted with the account key
        EncryptedPayload encryptedTitle,
        EncryptedPayload encryptedContent,
        EncryptedPayload encryptedMood,
        EncryptedPayload encryptedTags,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime visibleAfter
) {

}
