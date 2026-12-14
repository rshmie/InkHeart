package io.inkHeart.cli.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record UpdateJournalEntryRequest(
        UUID entryUUID,
        EncryptedPayload encryptedTitle,
        EncryptedPayload encryptedContent,
        EncryptedPayload encryptedMood,
        EncryptedPayload encryptedTags,
        LocalDateTime visibleAfter
) {}
