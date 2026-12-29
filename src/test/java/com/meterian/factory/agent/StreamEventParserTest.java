package com.meterian.factory.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import com.meterian.factory.usage.UsageTracker;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class StreamEventParserTest {

    private static final Instant NOW = Instant.parse("2026-11-01T13:30:00Z");

    @Test
    void readsTheResultOfASuccessfulRun() throws IOException {
        SessionReport report = parse("success.jsonl").report();

        assertTrue(report.success());
        assertEquals("ok", report.resultText());
    }

    @Test
    void readsTheApiKeySource() throws IOException {
        assertEquals(Optional.of("none"), parse("success.jsonl").apiKeySource());
        assertEquals(Optional.of("ANTHROPIC_API_KEY"), parse("api-key.jsonl").report().apiKeySource());
    }

    @Test
    void readsTheCostOfTheSession() {
        StreamEventParser parser = new StreamEventParser(Clock.systemUTC());

        parser.accept("{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":false,\"result\":\"ok\","
                + "\"total_cost_usd\":0.1222932}");

        assertThat(parser.report().costUsd()).hasValueSatisfying(
                cost -> assertThat(cost).isEqualByComparingTo("0.1222932"));
    }

    @Test
    void readsTheVersionOfClaude() {
        assertThat(reportOfSessionWithInitFields(",\"claude_code_version\":\"2.1.277\"").claudeVersion())
                .contains(new ClaudeVersion(2, 1, 277));
    }

    @Test
    void aSessionWithoutAReadableVersionHasNoVersion() {
        assertThat(reportOfSessionWithInitFields("").claudeVersion()).isEmpty();
        assertThat(reportOfSessionWithInitFields(",\"claude_code_version\":\"new\"").claudeVersion()).isEmpty();
    }

    private static SessionReport reportOfSessionWithInitFields(String initFields) {
        StreamEventParser parser = new StreamEventParser(Clock.systemUTC());
        parser.accept("{\"type\":\"system\",\"subtype\":\"init\",\"apiKeySource\":\"none\"" + initFields + "}");
        parser.accept("{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":false,\"result\":\"ok\"}");
        return parser.report();
    }

    @Test
    void aSessionWithoutResultHasNoCost() {
        StreamEventParser parser = new StreamEventParser(Clock.systemUTC());

        parser.accept("{\"type\":\"system\",\"subtype\":\"init\",\"apiKeySource\":\"none\"}");

        assertThat(parser.report().costUsd()).isEmpty();
    }

    @Test
    void computesTheContextInUse() throws IOException {
        ContextUsage usage = parse("success.jsonl").report().contextUsage().orElseThrow();

        assertEquals(26262, usage.tokensInUse());
        assertEquals(1000000, usage.contextWindow());
    }

    @Test
    void readsTheUsageWindows() throws IOException {
        List<UsageWindow> windows = parse("success.jsonl").report().usageWindows();
        UsageWindow window = windows.get(0);

        assertEquals(1, windows.size());
        assertEquals("seven_day", window.name());
        assertEquals(0.37, window.utilization());
        assertEquals(Instant.ofEpochSecond(1793815200), window.resetsAt());
        assertEquals("allowed", window.status());
        assertEquals(NOW, window.reportedAt());
    }

    @Test
    void readsAMissingUtilizationAsNotANumberSoTheTrackerBlocks() {
        StreamEventParser parser = new StreamEventParser(Clock.fixed(NOW, ZoneOffset.UTC));
        parser.accept("{\"type\":\"rate_limit_event\",\"rate_limit_info\":{\"unifiedWindows\":"
                + "{\"five_hour\":{\"resetsAt\":1793815200,\"status\":\"allowed\"}}}}");
        UsageTracker tracker = new UsageTracker(0.90, Clock.fixed(NOW, ZoneOffset.UTC));

        tracker.record(parser.report().usageWindows());

        assertTrue(Double.isNaN(parser.report().usageWindows().getFirst().utilization()));
        assertEquals(Optional.of(NOW.plus(Duration.ofMinutes(15))), tracker.resumesAt());
    }

    @Test
    void reportsAnErrorResultAsFailure() throws IOException {
        assertFalse(parse("error.jsonl").report().success());
    }

    @Test
    void reportsAMissingResultAsFailure() throws IOException {
        SessionReport report = parse("garbage.jsonl").report();

        assertFalse(report.success());
        assertTrue(report.resultText().contains("no result"));
    }

    private StreamEventParser parse(String resourceName) throws IOException {
        StreamEventParser parser = new StreamEventParser(Clock.fixed(NOW, ZoneOffset.UTC));
        try (InputStream stream = getClass().getResourceAsStream("/stream/" + resourceName)) {
            new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().forEach(parser::accept);
        }
        return parser;
    }
}
