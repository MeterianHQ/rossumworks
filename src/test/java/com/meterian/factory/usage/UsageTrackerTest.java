package com.meterian.factory.usage;

import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.CommandContext;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.testing.MutableClock;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UsageTrackerTest {

    private static final PhaseRequest REQUEST = new PhaseRequest(7, ActionType.CODING, UUID.randomUUID(), true,
            Path.of("."), "Fix it", List.of(), new CommandContext(CommandType.CODING_SESSION, "main"));

    private static final Instant NOW = Instant.parse("2026-11-01T10:00:00Z");

    private final MutableClock clock = new MutableClock(NOW);
    private final UsageTracker tracker = new UsageTracker(0.90, clock);

    @Test
    void recordsTheUsageWindowsOfASession() {
        UsageWindow full = new UsageWindow("five_hour", 0.95, NOW.plus(Duration.ofHours(1)), "allowed", NOW);

        tracker.recordSession(REQUEST, new SessionReport(true, "ok", Optional.of("none"), Optional.empty(), List.of(full)));

        assertEquals(Optional.of(NOW.plus(Duration.ofHours(1))), tracker.resumesAt());
        assertEquals("usage limit", tracker.waitReason());
        assertEquals(Optional.empty(), tracker.findBudgetStatus());
    }

    @Test
    void allowsAPhaseWithNoData() {
        assertTrue(tracker.mayStartPhase());
        assertEquals(Optional.empty(), tracker.resumesAt());
    }

    @Test
    void refusesAPhaseAtTheThreshold() {
        Instant reset = NOW.plus(1, ChronoUnit.HOURS);
        tracker.record(List.of(window("seven_day", 0.90, reset, "allowed")));

        assertFalse(tracker.mayStartPhase());
        assertEquals(Optional.of(reset), tracker.resumesAt());
    }

    @Test
    void allowsAPhaseAfterTheReset() {
        Instant reset = NOW.plus(1, ChronoUnit.HOURS);
        tracker.record(List.of(window("seven_day", 0.95, reset, "allowed")));

        clock.set(reset.plusSeconds(1));

        assertTrue(tracker.mayStartPhase());
        assertEquals(Optional.empty(), tracker.resumesAt());
    }

    @Test
    void refusesAPhaseWhenTheStatusIsNotAllowed() {
        Instant reset = NOW.plus(2, ChronoUnit.HOURS);
        tracker.record(List.of(window("five_hour", 0.10, reset, "rejected")));

        assertFalse(tracker.mayStartPhase());
        assertEquals(Optional.of(reset), tracker.resumesAt());
    }

    @Test
    void givesTheLatestResetOfTheBlockingWindows() {
        Instant early = NOW.plus(1, ChronoUnit.HOURS);
        Instant late = NOW.plus(5, ChronoUnit.HOURS);
        tracker.record(List.of(window("five_hour", 0.95, early, "allowed"),
                window("seven_day", 0.99, late, "allowed"),
                window("opus", 0.10, NOW.plus(9, ChronoUnit.HOURS), "allowed")));

        assertEquals(Optional.of(late), tracker.resumesAt());
    }

    @Test
    void keepsTheNewestValueOfEachWindow() {
        Instant reset = NOW.plus(1, ChronoUnit.HOURS);
        tracker.record(List.of(window("seven_day", 0.95, reset, "allowed")));
        tracker.record(List.of(window("seven_day", 0.20, reset, "allowed")));

        assertTrue(tracker.mayStartPhase());
        assertEquals(1, tracker.windows().size());
        assertEquals(0.20, tracker.windows().get(0).utilization());
    }

    @Test
    void blocksOnAWindowWithEpochZeroResetAndBlankStatus() {
        tracker.record(List.of(new UsageWindow("five_hour", 0.0, Instant.EPOCH, "", NOW)));

        assertFalse(tracker.mayStartPhase());
        assertEquals(Optional.of(NOW.plus(15, ChronoUnit.MINUTES)), tracker.resumesAt());
    }

    @Test
    void blocksOnANotANumberUtilization() {
        tracker.record(List.of(window("five_hour", Double.NaN, NOW.plus(1, ChronoUnit.HOURS), "allowed")));

        assertFalse(tracker.mayStartPhase());
    }

    @Test
    void blocksOnAUtilizationOutsideTheRange() {
        tracker.record(List.of(window("five_hour", 1.5, NOW.plus(1, ChronoUnit.HOURS), "allowed")));
        assertFalse(tracker.mayStartPhase());
        tracker.record(List.of(window("five_hour", -0.1, NOW.plus(1, ChronoUnit.HOURS), "allowed")));
        assertFalse(tracker.mayStartPhase());
    }

    @Test
    void blocksOnANullResetWithoutThrowing() {
        tracker.record(List.of(window("five_hour", 0.1, null, "allowed")));

        assertFalse(tracker.mayStartPhase());
    }

    @Test
    void endsTheBlockOfAnUnreadableWindowFifteenMinutesAfterTheReport() {
        tracker.record(List.of(new UsageWindow("five_hour", 0.1, null, "allowed", NOW)));

        clock.set(NOW.plus(15, ChronoUnit.MINUTES).plusSeconds(1));

        assertTrue(tracker.mayStartPhase());
    }

    private static UsageWindow window(String name, double utilization, Instant resetsAt, String status) {
        return new UsageWindow(name, utilization, resetsAt, status, NOW);
    }
}
