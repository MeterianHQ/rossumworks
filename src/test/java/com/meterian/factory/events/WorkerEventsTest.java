package com.meterian.factory.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.testing.CollectedEvents;
import com.meterian.factory.testing.MutableClock;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WorkerEventsTest {

    private static final Instant NOW = Instant.parse("2026-11-22T17:20:05.123Z");

    private final MutableClock clock = new MutableClock(NOW);
    private final CollectedEvents collected = new CollectedEvents(clock);
    private final WorkerEvents events = collected.workerEvents();

    @Test
    void writesTheStartAndTheStopOfTheWorker() {
        events.writeWorkerStart("0.4.0", "octocat/hello-world");
        events.writeWorkerStop("0.4.0", "octocat/hello-world");

        assertThat(collected.lines()).containsExactly(
                "{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"worker\",\"event\":\"start\",\"version\":\"0.4.0\","
                        + "\"repository\":\"octocat/hello-world\"}",
                "{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"worker\",\"event\":\"stop\",\"version\":\"0.4.0\","
                        + "\"repository\":\"octocat/hello-world\"}");
    }

    @Test
    void writesAMoveWithItsEventAndItsEntries() {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("implement", "1/3");
        entries.put("review", "1/10");

        events.writeMove(39, "build", Optional.of("passed"), "review", "in-review", entries);

        assertThat(collected.lines()).containsExactly("{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"move\","
                + "\"issue\":39,\"from\":\"build\",\"event\":\"passed\",\"to\":\"review\",\"column\":\"in-review\","
                + "\"entries\":{\"implement\":\"1/3\",\"review\":\"1/10\"}}");
    }

    @Test
    void writesAMoveWithoutAnEventWithoutTheFieldEvent() {
        events.writeMove(39, "implement", Optional.empty(), "blocked", "blocked", Map.of());

        assertThat(collected.ofType("move").getFirst().has("event")).isFalse();
    }

    @Test
    void writesTheEndOfAnActionWithItsDurationAndItsFields() {
        events.writeActionEnd(39, "build", "build", "passed", Duration.ofMillis(12_900), Map.of("exit_code", 0));

        assertThat(collected.lines()).containsExactly("{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"action-end\","
                + "\"issue\":39,\"state\":\"build\",\"action\":\"build\",\"result\":\"passed\",\"duration_s\":12,"
                + "\"exit_code\":0}");
    }

    @Test
    void writesTheOpenAndTheMergeOfAPullRequest() {
        events.writePullRequestOpen(39, "https://github.com/octocat/hello-world/pull/43");
        events.writePullRequestMerge(39, "https://github.com/octocat/hello-world/pull/43", Optional.of("abc123"));

        assertThat(collected.lines()).containsExactly(
                "{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"pr\",\"issue\":39,\"event\":\"opened\","
                        + "\"url\":\"https://github.com/octocat/hello-world/pull/43\"}",
                "{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"pr\",\"issue\":39,\"event\":\"merged\","
                        + "\"url\":\"https://github.com/octocat/hello-world/pull/43\",\"commit\":\"abc123\"}");
    }

    @Test
    void writesAMergeWithoutAKnownCommitWithoutTheFieldCommit() {
        events.writePullRequestMerge(39, "https://github.com/octocat/hello-world/pull/43", Optional.empty());

        assertThat(collected.ofType("pr").getFirst().has("commit")).isFalse();
    }

    @Test
    void writesOnlyTheFirstLineOfTheBlockReason() {
        events.writeBlock(39, "The agent session failed: the tests do not pass.\nThe details follow.");

        assertThat(collected.lines()).containsExactly("{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"blocked\","
                + "\"issue\":39,\"reason\":\"The agent session failed: the tests do not pass.\"}");
    }

    @Test
    void writesOnlyTheFirstLineOfTheQuestion() {
        events.writeQuestion(39, "Which greeting do you want?\n\nThe issue names two greetings.");

        assertThat(collected.lines()).containsExactly("{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"question\","
                + "\"issue\":39,\"first_line\":\"Which greeting do you want?\"}");
    }

    @Test
    void writesAWaitWithItsReasonAndItsEnd() {
        events.writeWait("usage limit", Instant.parse("2026-11-22T19:00:00.500Z"));

        assertThat(collected.lines()).containsExactly("{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"wait\","
                + "\"reason\":\"usage limit\",\"until\":\"2026-11-22T19:00:00Z\"}");
    }

    @Test
    void writesTheSameWaitOnlyOnce() {
        Instant reset = Instant.parse("2026-11-22T19:00:00Z");

        events.writeWait("usage limit", reset);
        events.writeWait("usage limit", reset);
        events.writeWait("github rate limit", reset);
        events.writeWait("usage limit", reset.plusSeconds(60));

        assertThat(collected.ofType("wait")).extracting(line -> line.path("reason").asText())
                .containsExactly("usage limit", "github rate limit", "usage limit");
    }

    @Test
    void writesTheCostOfASession() {
        events.writeCost(7, "coding", new BigDecimal("0.25"), new UUID(0, 1),
                Optional.of(new BigDecimal("1.50")), true);

        assertThat(collected.lines()).containsExactly(
                "{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"cost\",\"issue\":7,\"action\":\"coding\","
                        + "\"cost_usd\":0.25,\"session\":\"00000000-0000-0000-0000-000000000001\","
                        + "\"session_total_usd\":1.50,\"paid\":true}");
    }

    @Test
    void aCostWithoutASessionTotalHasNoFieldForIt() {
        events.writeCost(7, "coding", new BigDecimal("0.25"), new UUID(0, 1), Optional.empty(), true);

        assertThat(collected.ofType("cost")).singleElement()
                .satisfies(line -> assertThat(line.has("session_total_usd")).isFalse());
    }
}
