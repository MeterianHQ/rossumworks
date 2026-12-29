package com.meterian.factory.usage;

import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.CommandContext;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.events.EventsFile;
import com.meterian.factory.events.WorkerEvents;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.testing.MutableClock;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BudgetTrackerTest {

    private static final Instant MORNING = Instant.parse("2026-11-23T09:00:00Z");
    private static final Instant MIDNIGHT = Instant.parse("2026-11-24T00:00:00Z");

    @TempDir
    Path directory;

    private final MutableClock clock = new MutableClock(MORNING);

    private CostEvents createCostEvents() {
        return new CostEvents(directory.resolve(EventsFile.FILE_NAME));
    }

    private static PhaseRequest requestOf(int issueNumber) {
        return new PhaseRequest(issueNumber, ActionType.CODING, UUID.randomUUID(), true, Path.of("."), "Fix it",
                List.of(), new CommandContext(CommandType.CODING_SESSION, "main"));
    }

    private static SessionReport reportWithCost(String cost) {
        return new SessionReport(true, "ok", Optional.of("ANTHROPIC_API_KEY"), Optional.empty(), List.of(), false,
                Optional.of(new BigDecimal(cost)), Optional.empty());
    }

    @Test
    void permitsNewPhasesBelowTheBudget() throws Exception {
        BudgetTracker tracker = new BudgetTracker(new BigDecimal("10"), createCostEvents(), clock);

        tracker.recordSession(requestOf(7), reportWithCost("9.99"));

        assertThat(tracker.resumesAt()).isEmpty();
        assertThat(tracker.findBudgetStatus()).contains(
                new BudgetStatus(new BigDecimal("9.99"), new BigDecimal("10")));
    }

    @Test
    void stopsNewPhasesUntilMidnightAtTheBudget() throws Exception {
        BudgetTracker tracker = new BudgetTracker(new BigDecimal("10"), createCostEvents(), clock);

        tracker.recordSession(requestOf(7), reportWithCost("6"));
        tracker.recordSession(requestOf(8), reportWithCost("4"));

        assertThat(tracker.resumesAt()).contains(MIDNIGHT);
        assertThat(tracker.waitReason()).isEqualTo("daily budget");
    }

    @Test
    void startsAgainAtZeroOnTheNextDay() throws Exception {
        BudgetTracker tracker = new BudgetTracker(new BigDecimal("10"), createCostEvents(), clock);
        tracker.recordSession(requestOf(7), reportWithCost("12"));

        clock.set(MIDNIGHT.plus(Duration.ofMinutes(1)));

        assertThat(tracker.resumesAt()).isEmpty();
        assertThat(tracker.findBudgetStatus().orElseThrow().costToday()).isZero();
    }

    @Test
    void readsTheCostOfTodayAfterARestart() throws Exception {
        EventsFile eventsFile = new EventsFile(directory.resolve(EventsFile.FILE_NAME));
        new WorkerEvents(eventsFile, clock).writeCost(7, "coding", new BigDecimal("10"), UUID.randomUUID(),
                Optional.of(new BigDecimal("10")), true);

        BudgetTracker restarted = new BudgetTracker(new BigDecimal("10"), createCostEvents(), clock);

        assertThat(restarted.resumesAt()).contains(MIDNIGHT);
    }

    @Test
    void aSessionWithoutCostAddsNothing() throws Exception {
        BudgetTracker tracker = new BudgetTracker(new BigDecimal("10"), createCostEvents(), clock);

        tracker.recordSession(requestOf(7), new SessionReport(false, "The stream has no result line.", Optional.empty(),
                Optional.empty(), List.of()));

        assertThat(tracker.findBudgetStatus().orElseThrow().costToday()).isZero();
    }
}
