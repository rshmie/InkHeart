package io.inkHeart.cli.service;

import io.inkHeart.cli.crypto.CryptoUtils;
import io.inkHeart.cli.dto.*;
import io.inkHeart.cli.util.JsonUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;

import javax.crypto.SecretKey;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Scanner;
import java.util.UUID;

import static io.inkHeart.cli.service.JournalService.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Entries are encrypted for real, the way the client stores them (each with its own key, wrapped by
 * the account key). Only the HTTP layer is mocked.
 */
class JournalServiceTest {
    private final HttpClient httpClient = mock(java.net.http.HttpClient.class);
    private final HttpResponse<String> httpResponse = mock(HttpResponse.class);
    private final SecretKey accountKey = CryptoUtils.newRandomKey();

    @Mock
    private Scanner scanner;

    private JournalService journalService;

    @BeforeEach
    void setup() {
        journalService = new JournalService(accountKey, "fake-jwt", httpClient, scanner);
    }

    @Test
    void testListRecentUserEntriesReturnsDecryptedEntries() throws Exception {
        JournalGetResponse stored = encryptLikeTheClient(1L, "A walk in the rain", "content", null, List.of());
        serverReturns(List.of(new JournalEntryResponse(stored.id(), stored.entryUUID(), stored.wrappedEntryKey(),
                stored.encryptedTitle(), LocalDateTime.now(), LocalDateTime.now())));

        List<DecryptedJournalEntryResponse> result = journalService.listRecentUserEntries();

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("A walk in the rain", result.get(0).title());
    }

    @Test
    void testViewEntryDecryptsEveryField() throws Exception {
        serverReturns(encryptLikeTheClient(1L, "Title", "Dear diary...", "calm", List.of("travel", "family")));

        DecryptedJournalGetResponse result = journalService.viewEntry(1L);

        assertEquals("Title", result.decryptedTitle());
        assertEquals("Dear diary...", result.decryptedContent());
        assertEquals("calm", result.decryptedMood());
        assertEquals(List.of("travel", "family"), result.decryptedTags());
    }

    @Test
    void testEntryKeyMovedFromAnotherEntryIsRejected() throws Exception {
        JournalGetResponse entryA = encryptLikeTheClient(1L, "A", "content A", null, List.of());
        JournalGetResponse entryB = encryptLikeTheClient(2L, "B", "content B", null, List.of());
        // A malicious server swaps in entry A's wrapped key for entry B
        serverReturns(new JournalGetResponse(entryB.id(), entryB.entryUUID(), entryA.wrappedEntryKey(),
                entryB.encryptedTitle(), entryB.encryptedContent(), null, null, entryB.createdAt(), null, null));

        assertThrows(RuntimeException.class, () -> journalService.viewEntry(2L));
    }

    @Test
    void testAnotherAccountCannotDecryptTheEntry() throws Exception {
        serverReturns(encryptLikeTheClient(1L, "Private", "Only mine", null, List.of()));
        JournalService otherAccount = new JournalService(CryptoUtils.newRandomKey(), "other-jwt", httpClient, scanner);

        assertThrows(RuntimeException.class, () -> otherAccount.viewEntry(1L));
    }

    @Test
    void testEachEntryHasItsOwnKey() throws Exception {
        JournalGetResponse entryA = encryptLikeTheClient(1L, "A", "same content", null, List.of());
        JournalGetResponse entryB = encryptLikeTheClient(2L, "B", "same content", null, List.of());

        SecretKey keyA = journalService.unwrapEntryKey(entryA.wrappedEntryKey(), entryA.entryUUID());
        SecretKey keyB = journalService.unwrapEntryKey(entryB.wrappedEntryKey(), entryB.entryUUID());

        assertFalse(java.util.Arrays.equals(keyA.getEncoded(), keyB.getEncoded()));
        // Entry A's key opens entry A only: this is what makes sharing a single page possible later
        assertEquals("same content", journalService.decryptContent(entryA.encryptedContent(), keyA, entryA.entryUUID(), CONTENT));
        assertThrows(RuntimeException.class,
                () -> journalService.decryptContent(entryB.encryptedContent(), keyA, entryB.entryUUID(), CONTENT));
    }

    @Test
    void testTagsAreEncryptedTogetherAndRoundTrip() {
        UUID entryUUID = UUID.randomUUID();
        SecretKey entryKey = CryptoUtils.newRandomKey();
        List<String> tags = List.of("travel", "family", "a tag with \"quotes\"");

        EncryptedPayload encryptedTags = journalService.encryptTags(tags, entryKey, entryUUID);

        assertNotNull(encryptedTags.cipherText());
        assertEquals(tags, journalService.decryptTags(encryptedTags, entryKey, entryUUID));
    }

    @Test
    void testTagsCannotBeMovedToAnotherEntry() {
        SecretKey entryKey = CryptoUtils.newRandomKey();
        EncryptedPayload encryptedTags = journalService.encryptTags(List.of("private"), entryKey, UUID.randomUUID());

        // The AAD binds the ciphertext to its entry, so decrypting it as another entry's tags fails
        assertThrows(RuntimeException.class, () -> journalService.decryptTags(encryptedTags, entryKey, UUID.randomUUID()));
    }

    @Test
    void testNoTagsDecryptsToEmptyList() {
        assertEquals(List.of(), journalService.decryptTags(null, CryptoUtils.newRandomKey(), UUID.randomUUID()));
    }

    @Test
    void testSearchEntries() throws Exception {
        List<DecryptedJournalGetResponse> decryptedList = List.of(
                new DecryptedJournalGetResponse(
                        1L,
                        UUID.randomUUID(),
                        "Title 1",
                        "Some content here",
                        "Happy",
                        List.of("test-tag1"),
                        LocalDateTime.now(),
                        LocalDateTime.now(), null
                ),
                new DecryptedJournalGetResponse(
                        2L,
                        UUID.randomUUID(),
                        "Title 2",
                        "Other content here",
                        "Sad",
                        List.of("test-tag2"),
                        LocalDateTime.now(),
                        LocalDateTime.now(), null
                )
        );

        JournalService spyService = Mockito.spy(journalService);
        doReturn(decryptedList).when(spyService).getAllTheJournalEntries();

        List<DecryptedJournalEntryResponse> result = spyService.searchEntries("test-tag2", null, null);
        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(2, result.get(0).id());
        assertEquals("Title 2", result.get(0).title());

        result = spyService.searchEntries(null, "happy", null);
        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(1, result.get(0).id());
        assertEquals("Title 1", result.get(0).title());
    }

    /** Builds what the server would store for an entry written by this client. */
    private JournalGetResponse encryptLikeTheClient(long id, String title, String content, String mood, List<String> tags) throws Exception {
        UUID entryUUID = UUID.randomUUID();
        SecretKey entryKey = CryptoUtils.newRandomKey();
        return new JournalGetResponse(id, entryUUID,
                CryptoUtils.wrapKey(accountKey, entryKey, CryptoUtils.entryKeyAAD(entryUUID)),
                journalService.encryptField(title, entryKey, entryUUID, TITLE),
                journalService.encryptField(content, entryKey, entryUUID, CONTENT),
                mood == null ? null : journalService.encryptField(mood, entryKey, entryUUID, MOOD),
                tags.isEmpty() ? null : journalService.encryptTags(tags, entryKey, entryUUID),
                LocalDateTime.now(), LocalDateTime.now(), null);
    }

    private void serverReturns(Object body) throws Exception {
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);
        when(httpResponse.statusCode()).thenReturn(200);
        when(httpResponse.body()).thenReturn(JsonUtil.getObjectMapper().writeValueAsString(body));
    }
}
