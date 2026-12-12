package io.inkHeart.cli.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import io.inkHeart.cli.crypto.CryptoUtils;
import io.inkHeart.cli.dto.*;
import io.inkHeart.cli.util.CLIMenu;
import io.inkHeart.cli.util.JsonUtil;
import io.inkHeart.cli.util.MessagePrinter;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static io.inkHeart.cli.CliApplication.JOURNAL_BASE_URl;

public class JournalService {
    public static final String TITLE = "title";
    public static final String CONTENT = "content";
    public static final String TAGS = "tags";
    public static final String MOOD = "mood";
    public static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("MMMM dd, yyyy 'at' hh:mm a");
    public static final DateTimeFormatter INPUT_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    public static final DateTimeFormatter FALL_BACK_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    /**
     * Unwraps each entry's own key. Entry fields are encrypted with their entry key, never with this key
     * directly, so a single page can later be shared by handing over just its entry key.
     */
    private final SecretKey accountKey;
    private final String jwtToken;
    private final HttpClient httpClient;
    private final Scanner scanner;
    public JournalService(SecretKey accountKey, String jwtToken, HttpClient httpClient, Scanner scanner) {
        this.accountKey = accountKey;
        this.jwtToken = jwtToken;
        this.httpClient = httpClient;
        this.scanner = scanner;
    }

    /**
     * Create a new journal entry
     */
    public void createEntry() {
        CreateEntryPromptResult result = CLIMenu.getCreateEntryPromptResult(this.scanner);
        try {
            var entryUUID = UUID.randomUUID();
            // Every entry gets its own random key, stored wrapped (encrypted) by the account key
            SecretKey entryKey = CryptoUtils.newRandomKey();
            EncryptedPayload wrappedEntryKey = CryptoUtils.wrapKey(accountKey, entryKey, CryptoUtils.entryKeyAAD(entryUUID));
            // Title and content are required by the prompt, so they're always present here
            EncryptedPayload encryptedTitle = encryptField(result.title(), entryKey, entryUUID, TITLE);
            EncryptedPayload encryptedContent = encryptField(result.content(), entryKey, entryUUID, CONTENT);
            EncryptedPayload encryptedMood = result.mood().isBlank() ? null : encryptField(result.mood(), entryKey, entryUUID, MOOD);
            EncryptedPayload encryptedTags = result.tags().isEmpty() ? null : encryptTags(result.tags(), entryKey, entryUUID);
            // Blank means "visible now"; the server fills in its own current time
            LocalDateTime visibleAfter = result.visibleAfterStr().isBlank()
                    ? null
                    : LocalDateTime.parse(result.visibleAfterStr(), INPUT_DATE_TIME_FORMATTER);

            CreateJournalEntryRequest request = new CreateJournalEntryRequest(entryUUID, wrappedEntryKey, encryptedTitle, encryptedContent, encryptedTags,
                    encryptedMood, visibleAfter);
            try {
                String requestJson = JsonUtil.getObjectMapper().writeValueAsString(request);
                HttpRequest httpJournalEntryRequest = HttpRequest.newBuilder()
                        .uri(URI.create(JOURNAL_BASE_URl + "/create"))
                        .header("Authorization", "Bearer " + this.jwtToken)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(requestJson))
                        .build();

                var response = this.httpClient.send(httpJournalEntryRequest, HttpResponse.BodyHandlers.ofString());
                // Check the status first: an error body isn't a JournalEntryResponse
                if (response.statusCode() != 201 && response.statusCode() != 200) {
                    MessagePrinter.error(" Failed to save entry: " + response.body());
                    return;
                }
                JournalEntryResponse journalEntryResponse = JsonUtil.getObjectMapper().readValue(response.body(), JournalEntryResponse.class);
                System.out.println();
                MessagePrinter.success("Entry saved!");
                String title = decryptContent(journalEntryResponse.encryptedTitle(), entryKey, entryUUID, TITLE);
                MessagePrinter.info("Your journal entry titled \"" + title + "\" was created on " + journalEntryResponse.createdAt().format(DATE_TIME_FORMATTER));
            } catch (Exception e) {
                MessagePrinter.error("Failed sending request: " + e.getMessage());
            }
        } catch (Exception e) {
            MessagePrinter.error("Error while encrypting or sending entry: " + e.getMessage());
        }
    }

    /**
     * Lists all the journal entries within the specified time range
     * @param fromDate - Start date
     * @param toDate - End date
     */
    public List<DecryptedJournalEntryResponse> listEntriesWithinRange(LocalDateTime fromDate, LocalDateTime toDate) {
        try {
            String url = JOURNAL_BASE_URl + "?from=" + fromDate + "&to=" + toDate;
            var request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Authorization", "Bearer " + this.jwtToken)
                    .GET()
                    .build();
            var response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new RuntimeException("Unable to get the journal entries within the specified range: " + response.statusCode());
            }
            List<JournalEntryResponse> entriesWithinRange = JsonUtil.getObjectMapper().readValue(response.body(), new TypeReference<List<JournalEntryResponse>>(){});
            List<DecryptedJournalEntryResponse> decryptedJournalEntryResponse = new ArrayList<>();
            for (JournalEntryResponse journalEntry: entriesWithinRange) {
                decryptedJournalEntryResponse.add(decryptSummary(journalEntry));
            }
            return decryptedJournalEntryResponse;
        } catch (Exception ex) {
            MessagePrinter.error("Unable to get entries within the specified range: " + ex.getMessage());
        }
        return null;
    }

    /**
     * Lists the recent 10 entries, ordered by createdAt time (DESC)
     */
    public List<DecryptedJournalEntryResponse> listRecentUserEntries() {
        try {
            List<JournalEntryResponse> recentEntries = fetchRecentEntries();
            List<DecryptedJournalEntryResponse> decryptedJournalEntryResponse = new ArrayList<>();
            for (JournalEntryResponse journalEntry: recentEntries) {
                decryptedJournalEntryResponse.add(decryptSummary(journalEntry));
            }
            return decryptedJournalEntryResponse;
        } catch (Exception ex) {
            MessagePrinter.error("Unable to get recent entries: " + ex.getMessage());
        }
        return null;
    }

    private List<JournalEntryResponse> fetchRecentEntries() throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder()
                .uri(URI.create(JOURNAL_BASE_URl + "/recent")) // perhaps a config file
                .header("Authorization", "Bearer " + this.jwtToken)
                .GET()
                .build();
        var response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new RuntimeException("Unable to fetch the journal entries: " + response.statusCode());
        }
        return JsonUtil.getObjectMapper().readValue(response.body(), new TypeReference<List<JournalEntryResponse>>(){});
    }

    /**
     * View the complete details of journal entry specified by ID - GET request
     * @param id - Journal entry ID
     */
    public DecryptedJournalGetResponse viewEntry(Long id) throws IOException, InterruptedException {
        JournalGetResponse journalGetResponse = fetchEntry(id);
        return journalGetResponse == null ? null : decryptEntry(journalGetResponse, unwrapEntryKey(journalGetResponse));
    }

    /**
     * Fetches one entry, still encrypted. Prints the server's reason and returns null on failure.
     */
    private JournalGetResponse fetchEntry(Long id) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder()
                .uri(URI.create(JOURNAL_BASE_URl + "/" + id))
                .header("Authorization", "Bearer " + this.jwtToken)
                .GET()
                .build();

        HttpResponse<String> response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            // Try to parse and print error message from server
            try {
                Map<String, String> errorMap = JsonUtil.getObjectMapper().readValue(response.body(), new TypeReference<>() {});
                String errorMessage = errorMap.getOrDefault("error", "Unknown error");
                MessagePrinter.error("Unable to get the entry: " + errorMessage);
            } catch (Exception e) {
                MessagePrinter.error("Unable to get the entry. Server Status: " + response.statusCode());
            }
            return null;
        }
        JournalGetResponse journalGetResponse = JsonUtil.getObjectMapper().readValue(response.body(), JournalGetResponse.class);
        if (journalGetResponse == null) {
           MessagePrinter.error("Unable to view journal entry!");
        }
        return journalGetResponse;
    }

    /**
     * Deletes the journal entry with the specified ID
     * @param id Journal Entry ID
     * @return Decrypted Journal Entry
     */
    public DecryptedJournalEntryResponse deleteEntry(Long id) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder()
                .uri(URI.create(JOURNAL_BASE_URl + "/" + id))
                .header("Authorization", "Bearer " + this.jwtToken)
                .DELETE()
                .build();

        HttpResponse<String> response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            // Try to parse and print error message from server
            try {
                Map<String, String> errorMap = JsonUtil.getObjectMapper().readValue(response.body(), new TypeReference<>() {});
                String errorMessage = errorMap.getOrDefault("error", "Unknown error");
                MessagePrinter.error("Unable to delete entry: " + errorMessage);
            } catch (Exception e) {
                MessagePrinter.error("Unable to delete entry. Server Status: " + response.statusCode());
            }
            return null;
        }
        JournalEntryResponse journalDeleteResponse = JsonUtil.getObjectMapper().readValue(response.body(), JournalEntryResponse.class);
        return decryptSummary(journalDeleteResponse);
    }

    /**
     * Edits the journal entry with the specified ID with edited contents and sends the PATCH to the backend
     * @param id - Journal entry ID
     * @return Decrypted Journal Entry
     */
    public DecryptedJournalEntryResponse editEntry(Long id) throws IOException, InterruptedException {
        // Get a journal entry
        JournalGetResponse encryptedEntry = fetchEntry(id);
        if (encryptedEntry == null) {
            return null; // fetchEntry already printed why (not found, or still locked)
        }
        // Edits reuse the entry's key (with fresh IVs), so the fields that don't change stay readable
        SecretKey entryKey = unwrapEntryKey(encryptedEntry);
        DecryptedJournalGetResponse originalEntry = decryptEntry(encryptedEntry, entryKey);
        CLIMenu.printJournalViewEntries(originalEntry);

        CreateEntryPromptResult editedEntry = CLIMenu.promptForEditingJournalEntry(id, this.scanner);
        var entryUUD = originalEntry.entryUUID();
        EncryptedPayload encryptedTitle = editedEntry.title().isBlank() ? null :
                (!editedEntry.title().equals(originalEntry.decryptedTitle()) ? encryptField(editedEntry.title(), entryKey, entryUUD, TITLE) : null);

        EncryptedPayload encryptedContent = editedEntry.content().isBlank() ? null :
                (!editedEntry.content().equals(originalEntry.decryptedContent()) ? encryptField(editedEntry.content(), entryKey, entryUUD, CONTENT) : null);

        EncryptedPayload encryptedMood = editedEntry.mood().isBlank() ? null :
                (!editedEntry.mood().equals(originalEntry.decryptedMood()) ? encryptField(editedEntry.mood(), entryKey, entryUUD, MOOD) : null);

        EncryptedPayload encryptedTags = editedEntry.tags().isEmpty() ? null :
                (!editedEntry.tags().equals(originalEntry.decryptedTags()) ? encryptTags(editedEntry.tags(), entryKey, entryUUD) : null);

        LocalDateTime visibleAfter = editedEntry.visibleAfterStr().isBlank() ? null :
                LocalDateTime.parse(editedEntry.visibleAfterStr(), INPUT_DATE_TIME_FORMATTER);
        UpdateJournalEntryRequest request = new UpdateJournalEntryRequest(entryUUD, encryptedTitle, encryptedContent,
                encryptedMood, encryptedTags, visibleAfter);
        var editRequestJson = JsonUtil.getObjectMapper().writeValueAsString(request);

        // Send the PATCH request to server
        HttpRequest httpJournalEditRequest = HttpRequest.newBuilder()
                .uri(URI.create(JOURNAL_BASE_URl + "/" + id))
                .header("Authorization", "Bearer " + this.jwtToken)
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(editRequestJson))
                .build();

        var response = this.httpClient.send(httpJournalEditRequest, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            try {
                Map<String, String> errorMap = JsonUtil.getObjectMapper().readValue(response.body(), new TypeReference<>() {});
                String errorMessage = errorMap.getOrDefault("error", "Unknown error");
                MessagePrinter.error("Failed to update entry: " + errorMessage);
            } catch (Exception e) {
                MessagePrinter.error("Failed to update entry. Server Status: " + response.statusCode());
            }
            return null;
        }
        JournalEntryResponse journalEditResponse = JsonUtil.getObjectMapper().readValue(response.body(), JournalEntryResponse.class);
        return decryptSummary(journalEditResponse);
    }

    /**
     * Search across the user's journal entry by tag, mood or by keyword/phrase
     */
    public List<DecryptedJournalEntryResponse> searchEntries(String tag, String mood, String content) throws IOException, InterruptedException {
        List<DecryptedJournalGetResponse> decryptedEntryList = getAllTheJournalEntries();
        if (decryptedEntryList == null || decryptedEntryList.isEmpty()) {
            return null;
        }

        Set<Long> seenIds = new HashSet<>();
        List<DecryptedJournalEntryResponse> searchResult = new ArrayList<>();
        for (DecryptedJournalGetResponse entry : decryptedEntryList) {
            boolean match = false;

            if (tag != null && !tag.isBlank() && entry.decryptedTags() != null) {
                match |= entry.decryptedTags().stream().anyMatch(t -> t != null && t.equalsIgnoreCase(tag));
            }

            if (mood != null && !mood.isBlank() && entry.decryptedMood() != null) {
                match |= entry.decryptedMood().equalsIgnoreCase(mood);
            }

            if (content != null && !content.isBlank() && entry.decryptedContent() != null) {
                match |= entry.decryptedContent().toLowerCase().contains(content.toLowerCase());
            }

            if (match && !seenIds.contains(entry.id())) {
                searchResult.add(new DecryptedJournalEntryResponse(entry.id(), entry.decryptedTitle(), entry.createdAt(), entry.updatedAt()));
                seenIds.add(entry.id());
            }
        }
        return searchResult;
    }

    /**
     * Get all the journal entries of the user
     */
    List<DecryptedJournalGetResponse> getAllTheJournalEntries() throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder()
                .uri(URI.create(JOURNAL_BASE_URl + "/entries"))
                .header("Authorization", "Bearer " + this.jwtToken)
                .GET()
                .build();

        var response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            try {
                Map<String, String> errorMap = JsonUtil.getObjectMapper().readValue(response.body(), new TypeReference<>() {});
                String errorMessage = errorMap.getOrDefault("error", "Unknown error");
                MessagePrinter.error("Failed to get all the journal entry: " + errorMessage);
            } catch (Exception e) {
                MessagePrinter.error("Failed to get all the journal entry. Server Status: " + response.statusCode());
            }
            return null;
        }
        List<JournalGetResponse> responseList = JsonUtil.getObjectMapper().readValue(response.body(), new TypeReference<List<JournalGetResponse>>(){});
        List<DecryptedJournalGetResponse> decryptedJournalGetResponseList = new ArrayList<>();
        for (JournalGetResponse journalGetResponse: responseList) {
            decryptedJournalGetResponseList.add(decryptEntry(journalGetResponse, unwrapEntryKey(journalGetResponse)));
        }

        return decryptedJournalGetResponseList;
    }

    /**
     * Unwraps an entry's key with the account key. Fails if the wrapped key was moved from another
     * entry, because its AAD names the entry it belongs to.
     */
    SecretKey unwrapEntryKey(EncryptedPayload wrappedEntryKey, UUID entryUUID) {
        if (wrappedEntryKey == null) {
            throw new IllegalStateException("Entry " + entryUUID + " has no key");
        }
        try {
            return CryptoUtils.unwrapKey(accountKey, wrappedEntryKey, CryptoUtils.entryKeyAAD(entryUUID));
        } catch (GeneralSecurityException e) {
            throw new RuntimeException("Could not unlock this entry's key: " + e.getMessage());
        }
    }

    private SecretKey unwrapEntryKey(JournalGetResponse entry) {
        return unwrapEntryKey(entry.wrappedEntryKey(), entry.entryUUID());
    }

    private DecryptedJournalEntryResponse decryptSummary(JournalEntryResponse entry) {
        SecretKey entryKey = unwrapEntryKey(entry.wrappedEntryKey(), entry.entryUUID());
        return new DecryptedJournalEntryResponse(entry.id(), decryptContent(entry.encryptedTitle(), entryKey, entry.entryUUID(), TITLE),
                entry.createdAt(), entry.updatedAt());
    }

    private DecryptedJournalGetResponse decryptEntry(JournalGetResponse entry, SecretKey entryKey) {
        UUID uuid = entry.entryUUID();
        return new DecryptedJournalGetResponse(entry.id(), uuid,
                decryptContent(entry.encryptedTitle(), entryKey, uuid, TITLE),
                decryptContent(entry.encryptedContent(), entryKey, uuid, CONTENT),
                decryptContent(entry.encryptedMood(), entryKey, uuid, MOOD),
                decryptTags(entry.encryptedTags(), entryKey, uuid),
                entry.createdAt(), entry.updatedAt(), entry.visibleAfter());
    }

    EncryptedPayload encryptField(String input, SecretKey entryKey, UUID entryUuid, String fieldName) {
        try {
            byte[] iv = CryptoUtils.generateIV();
            var result = CryptoUtils.encrypt(input, entryKey, iv, CryptoUtils.populateAAD(entryUuid, fieldName));
            return new EncryptedPayload(
                    result.getCipherTextInBase64(),
                    result.getIvInBase64()
            );
        }
        catch (Exception e) {
            throw new RuntimeException("Encryption failed : " + e.getMessage());
        }
    }

    String decryptContent(EncryptedPayload encryptedPayload, SecretKey entryKey, UUID entryUUID, String fieldName) {
        if (checkNull(encryptedPayload) == null) {
            return null;
        }
        try {
            return CryptoUtils.decrypt(CryptoUtils.base64EncodedToBytes(encryptedPayload.cipherText()),
                    entryKey,
                    CryptoUtils.base64EncodedToBytes(encryptedPayload.iv()), CryptoUtils.populateAAD(entryUUID, fieldName));
        } catch (Exception e) {
            throw new RuntimeException("Content decryption failed: " + e.getMessage());
        }
    }

    /**
     * All tags are encrypted together as one JSON array. The server can't see how many tags an
     * entry has, and can't reorder or drop single tags without decryption failing.
     */
    EncryptedPayload encryptTags(List<String> tags, SecretKey entryKey, UUID entryUUID) {
        try {
            return encryptField(JsonUtil.getObjectMapper().writeValueAsString(tags), entryKey, entryUUID, TAGS);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Could not serialise tags: " + e.getMessage());
        }
    }

    List<String> decryptTags(EncryptedPayload encryptedTags, SecretKey entryKey, UUID entryUUID) {
        if (encryptedTags == null) {
            return Collections.emptyList();
        }
        String tagsJson = decryptContent(encryptedTags, entryKey, entryUUID, TAGS);
        try {
            return JsonUtil.getObjectMapper().readValue(tagsJson, new TypeReference<List<String>>() {});
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Decrypted tags are not valid JSON: " + e.getMessage());
        }
    }

    private EncryptedPayload checkNull(EncryptedPayload encryptedPayload) {
        return encryptedPayload == null ? null : new EncryptedPayload(encryptedPayload.cipherText(), encryptedPayload.iv());
    }

}
