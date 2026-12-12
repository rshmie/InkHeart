package io.inkHeart.service;

import io.inkHeart.dto.*;
import io.inkHeart.entity.JournalEntry;
import io.inkHeart.entity.User;
import io.inkHeart.exception.EntryLockedException;
import io.inkHeart.exception.NoJournalEntryFoundException;
import io.inkHeart.repository.JournalEntryRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class JournalService {
    private static final int RECENT_ENTRIES_LIMIT = 10;
    private final JournalEntryRepository journalEntryRepository;
    public JournalService(JournalEntryRepository journalEntryRepository) {
        this.journalEntryRepository = journalEntryRepository;
    }

    public JournalEntry createEntry(User user, CreateJournalEntryRequest request) {
        LocalDateTime now = LocalDateTime.now();
        JournalEntry journalEntry = new JournalEntry();
        journalEntry.setUser(user);
        journalEntry.setEntryUUID(request.entryUUID());
        journalEntry.setWrappedEntryKey(request.wrappedEntryKey());
        journalEntry.setEncryptedTitle(request.encryptedTitle());
        journalEntry.setEncryptedContent(request.encryptedContent());
        journalEntry.setEncryptedMood(request.encryptedMood());
        journalEntry.setEncryptedTags(request.encryptedTags());
        journalEntry.setCreatedAt(now);
        journalEntry.setUpdatedAt(now);
        // Using the server's clock avoids rejecting entries when the client's clock is slightly off
        journalEntry.setVisibleAfter(request.visibleAfter() != null ? request.visibleAfter() : now);

        journalEntryRepository.save(journalEntry);
        return journalEntry;
    }

    public List<JournalGetResponse> getAllJournalEntries(String userName) {
        return journalEntryRepository.findAllVisibleByUserEmail(userName, LocalDateTime.now())
                .stream().map(this::mapToResponse)
                .toList();
    }

    public List<JournalEntryResponse> get10RecentEntriesForUser(User user) {
        return journalEntryRepository.findVisibleByUserNewestFirst(user, LocalDateTime.now(), PageRequest.of(0, RECENT_ENTRIES_LIMIT))
                .stream()
                .map(this::mapToSummary)
                .toList();
    }

    public JournalGetResponse getCompleteJournalEntryById(User user, Long journalEntryId) {
        JournalEntry journalEntry = findOwnedEntry(user, journalEntryId);
        requireUnlocked(journalEntry);
        return mapToResponse(journalEntry);
    }

    /** Deleting is allowed even while an entry is locked: it is still the owner's entry. */
    public JournalEntryResponse deleteJournalEntryById(User user, Long journalEntryId) {
        JournalEntry journalEntry = findOwnedEntry(user, journalEntryId);
        journalEntryRepository.delete(journalEntry);
        return mapToSummary(journalEntry);
    }

    public JournalEntryResponse updateJournalEntryById(User user, Long journalEntryId, UpdateJournalEntryRequest request) {
        JournalEntry journalEntry = findOwnedEntry(user, journalEntryId);
        // Otherwise a locked entry could be opened early by moving its visibleAfter date
        requireUnlocked(journalEntry);

        if (request.encryptedTitle() != null) {
            journalEntry.setEncryptedTitle(request.encryptedTitle());
        }

        if (request.encryptedContent() != null) {
            journalEntry.setEncryptedContent(request.encryptedContent());
        }

        if (request.encryptedMood() != null) {
            journalEntry.setEncryptedMood(request.encryptedMood());
        }

        if (request.encryptedTags() != null) {
            journalEntry.setEncryptedTags(request.encryptedTags());
        }

        if (request.visibleAfter() != null) {
            journalEntry.setVisibleAfter(request.visibleAfter());
        }
        journalEntry.setUpdatedAt(LocalDateTime.now());
        journalEntryRepository.save(journalEntry);

        return mapToSummary(journalEntry);
    }

    public List<JournalEntryResponse> getJournalEntriesBetweenRange(User user, LocalDateTime from, LocalDateTime to) {
        return journalEntryRepository.findVisibleByUserAndCreatedAtBetween(user, from, to, LocalDateTime.now())
                .stream()
                .map(this::mapToSummary)
                .toList();
    }

    private JournalEntry findOwnedEntry(User user, Long journalEntryId) {
        return journalEntryRepository.findByIdAndUser(journalEntryId, user)
                .orElseThrow(() -> new NoJournalEntryFoundException(journalEntryId));
    }

    private static void requireUnlocked(JournalEntry entry) {
        if (entry.getVisibleAfter() != null && entry.getVisibleAfter().isAfter(LocalDateTime.now())) {
            throw new EntryLockedException(entry.getVisibleAfter());
        }
    }

    private JournalEntryResponse mapToSummary(JournalEntry entry) {
        return new JournalEntryResponse(entry.getId(), entry.getEntryUUID(), entry.getWrappedEntryKey(), entry.getEncryptedTitle(),
                entry.getCreatedAt(), entry.getUpdatedAt());
    }

    private JournalGetResponse mapToResponse(JournalEntry entry) {
        return new JournalGetResponse(entry.getId(), entry.getEntryUUID(), entry.getWrappedEntryKey(),
                entry.getEncryptedTitle(),
                entry.getEncryptedContent(),
                entry.getEncryptedMood(),
                entry.getEncryptedTags(), entry.getCreatedAt(), entry.getUpdatedAt(),
                entry.getVisibleAfter());
    }

}
