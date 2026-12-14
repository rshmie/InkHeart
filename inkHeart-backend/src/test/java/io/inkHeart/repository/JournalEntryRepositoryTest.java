package io.inkHeart.repository;

import io.inkHeart.dto.EncryptedPayload;
import io.inkHeart.dto.KdfParams;
import io.inkHeart.entity.JournalEntry;
import io.inkHeart.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
class JournalEntryRepositoryTest {
    @Autowired
    private TestEntityManager entityManager;
    @Autowired
    private JournalEntryRepository repository;

    private User user;

    @BeforeEach
    void setUp() {
        user = new User();
        user.setEmail("repo-test@example.com");
        user.setSrpSalt(new byte[16]);
        user.setSrpVerifier(new byte[256]);
        user.setKdfSalt(new byte[16]);
        user.setKdfParams(new KdfParams(1, 65536, 3, 1));
        user.setWrappedAccountKey(new EncryptedPayload("wrapped-account-key", "AAAAAAAAAAAAAAAA"));
        entityManager.persist(user);
    }

    @Test
    void savesEntryWithLongEncryptedTitle() {
        // A ~300-character title is ~450 characters once encrypted, Base64-encoded and stored as JSON.
        JournalEntry entry = newEntry(LocalDateTime.now().minusMinutes(1));
        entry.setEncryptedTitle(new EncryptedPayload("A".repeat(450), "AAAAAAAAAAAAAAAA"));

        repository.saveAndFlush(entry);
        entityManager.clear();

        JournalEntry reloaded = repository.findById(entry.getId()).orElseThrow();
        assertEquals(450, reloaded.getEncryptedTitle().cipherText().length());
    }

    @Test
    void listQueriesHideEntriesThatAreStillLocked() {
        LocalDateTime now = LocalDateTime.now();
        JournalEntry visible = repository.save(newEntry(now.minusDays(1)));
        repository.save(newEntry(now.plusYears(1))); // time capsule, not open yet
        repository.flush();

        assertEquals(List.of(visible.getId()), ids(repository.findAllVisibleByUserEmail(user.getEmail(), now)));
        assertEquals(List.of(visible.getId()), ids(repository.findVisibleByUserNewestFirst(user, now, PageRequest.of(0, 10))));
        assertEquals(List.of(visible.getId()), ids(repository.findVisibleByUserAndCreatedAtBetween(
                user, now.minusDays(2), now.plusDays(1), now)));
    }

    @Test
    void recentEntriesAreNewestFirstAndLimited() {
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 12; i++) {
            JournalEntry entry = newEntry(now.minusDays(1));
            entry.setCreatedAt(now.minusHours(i));
            repository.save(entry);
        }
        repository.flush();

        List<JournalEntry> recent = repository.findVisibleByUserNewestFirst(user, now, PageRequest.of(0, 10));
        assertEquals(10, recent.size());
        assertTrue(recent.get(0).getCreatedAt().isAfter(recent.get(9).getCreatedAt()));
    }

    @Test
    void storesMissingOptionalFieldsAsNull() {
        JournalEntry entry = newEntry(LocalDateTime.now());
        entry.setEncryptedMood(null);
        entry.setEncryptedTags(null);
        repository.saveAndFlush(entry);
        entityManager.clear();

        JournalEntry reloaded = repository.findById(entry.getId()).orElseThrow();
        assertNull(reloaded.getEncryptedMood());
        assertNull(reloaded.getEncryptedTags());
    }

    private static List<Long> ids(List<JournalEntry> entries) {
        return entries.stream().map(JournalEntry::getId).toList();
    }

    private JournalEntry newEntry(LocalDateTime visibleAfter) {
        JournalEntry entry = new JournalEntry();
        entry.setUser(user);
        entry.setEntryUUID(UUID.randomUUID());
        entry.setWrappedEntryKey(new EncryptedPayload("wrapped-entry-key", "AAAAAAAAAAAAAAAA"));
        entry.setEncryptedTitle(new EncryptedPayload("title-cipher", "AAAAAAAAAAAAAAAA"));
        entry.setEncryptedContent(new EncryptedPayload("content-cipher", "AAAAAAAAAAAAAAAA"));
        entry.setCreatedAt(LocalDateTime.now());
        entry.setUpdatedAt(LocalDateTime.now());
        entry.setVisibleAfter(visibleAfter);
        return entry;
    }
}
