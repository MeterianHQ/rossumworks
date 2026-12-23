package com.meterian.factory.reviews;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.prompt.Finding;
import com.meterian.factory.state.Verdict;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReviewResultsStoreTest {

    private static final Instant FIRST_ROUND = Instant.parse("2026-12-23T12:00:52Z");
    private static final Instant SECOND_ROUND = Instant.parse("2026-12-23T12:23:56Z");

    @TempDir
    Path workDirectory;

    private ReviewResultsStore store;

    @BeforeEach
    void createStore() {
        store = new ReviewResultsStore(workDirectory);
    }

    private static RecordedReview rejectedReview(Instant roundStart) {
        return new RecordedReview(roundStart.plusSeconds(60), roundStart, "security", Verdict.REJECT, "eb74eac0",
                List.of(new Finding("Missing input check", "Line one.\nLine two: \"è\".")),
                List.of(new Finding("A note", "A detail.")));
    }

    private Path fileOf(int issueNumber) {
        return workDirectory.resolve("review-results").resolve("issue-" + issueNumber + ".jsonl");
    }

    @Test
    void readsTheResultsOfAllTheRoundsInTheirOrder() throws IOException {
        store.append(12, rejectedReview(FIRST_ROUND));
        store.append(12, rejectedReview(SECOND_ROUND));

        assertThat(new ReviewResultsStore(workDirectory).read(12))
                .containsExactly(rejectedReview(FIRST_ROUND), rejectedReview(SECOND_ROUND));
        assertThat(Files.readAllLines(fileOf(12))).hasSize(2);
    }

    @Test
    void keepsTheResultsOfEachIssueApart() throws IOException {
        store.append(12, rejectedReview(FIRST_ROUND));

        assertThat(store.read(1)).isEmpty();
    }

    @Test
    void skipsTheLinesThatAreNotValid() throws IOException {
        store.append(12, rejectedReview(FIRST_ROUND));
        Files.writeString(fileOf(12), "\nnull\n[]\n{\"time\":\"yesterday\"}\n{\"time\":\"2026-12-2\n",
                StandardOpenOption.APPEND);
        store.append(12, rejectedReview(SECOND_ROUND));

        assertThat(store.read(12)).containsExactly(rejectedReview(FIRST_ROUND), rejectedReview(SECOND_ROUND));
    }

    @Test
    void keepsTheNextResultAfterACutLine() throws IOException {
        store.append(12, rejectedReview(FIRST_ROUND));
        Files.writeString(fileOf(12), "{\"time\":\"2026-12-23T12:10:00Z\",\"review\":\"secu",
                StandardOpenOption.APPEND);

        store.append(12, rejectedReview(SECOND_ROUND));

        assertThat(store.read(12)).containsExactly(rejectedReview(FIRST_ROUND), rejectedReview(SECOND_ROUND));
        assertThat(Files.readAllLines(fileOf(12))).hasSize(3);
    }

    @Test
    void readsAFileWithACutCharacter() throws IOException {
        store.append(12, rejectedReview(FIRST_ROUND));
        Files.write(fileOf(12), new byte[] {'{', '"', (byte) 0xC3}, StandardOpenOption.APPEND);

        assertThat(store.read(12)).containsExactly(rejectedReview(FIRST_ROUND));
    }

    @Test
    void aFailedWriteDoesNotStopTheCaller() throws IOException {
        Files.writeString(workDirectory.resolve("review-results"), "a file, not a folder");

        assertThatCode(() -> store.append(12, rejectedReview(FIRST_ROUND))).doesNotThrowAnyException();
    }

    @Test
    void aFailedReadGivesAnException() throws IOException {
        Files.createDirectories(fileOf(12));

        assertThatThrownBy(() -> store.read(12)).isInstanceOf(IOException.class);
    }
}
