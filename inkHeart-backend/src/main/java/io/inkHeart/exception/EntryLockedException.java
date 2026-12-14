package io.inkHeart.exception;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Thrown when a time-capsule entry is read or edited before its visibleAfter date.
 */
public class EntryLockedException extends RuntimeException {
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public EntryLockedException(LocalDateTime visibleAfter) {
        super("This entry is locked until " + visibleAfter.format(FORMATTER));
    }
}
