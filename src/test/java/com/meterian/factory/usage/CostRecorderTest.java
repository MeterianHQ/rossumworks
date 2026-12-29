package com.meterian.factory.usage;

import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.CommandContext;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.agent.ClaudeVersion;
import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.events.EventsFile;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.testing.CollectedEvents;
import com.meterian.factory.testing.MutableClock;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CostRecorderTest {

    private static final UUID SESSION = new UUID(0, 1);
    private static final ClaudeVersion NEW_VERSION = new ClaudeVersion(2, 1, 277);
    private static final ClaudeVersion OLD_VERSION = new ClaudeVersion(2, 1, 276);

    @TempDir
    Path directory;

    private final CollectedEvents events = new CollectedEvents();
    private BudgetTracker budget;

    @BeforeEach
    void createBudget() throws Exception {
        budget = new BudgetTracker(new BigDecimal("10"), new CostEvents(directory.resolve(EventsFile.FILE_NAME)),
                new MutableClock(Instant.parse("2026-11-23T09:00:00Z")));
    }

    private CostRecorder createRecorder(Map<UUID, BigDecimal> earlierTotals) {
        return new CostRecorder(budget, events.workerEvents(), true, earlierTotals);
    }

    private static void record(CostRecorder recorder, UUID sessionId, Optional<BigDecimal> reportedCost,
                               Optional<ClaudeVersion> version) {
        PhaseRequest request = new PhaseRequest(7, ActionType.CODING, sessionId, false, Path.of("."), "Fix it",
                List.of(), new CommandContext(CommandType.CODING_SESSION, "main"));
        recorder.recordSession(request, new SessionReport(true, "ok", Optional.empty(), Optional.empty(), List.of(),
                false, reportedCost, version));
    }

    private static void record(CostRecorder recorder, UUID sessionId, String sessionTotal) {
        record(recorder, sessionId, Optional.of(new BigDecimal(sessionTotal)), Optional.of(NEW_VERSION));
    }

    private static void recordWithVersion(CostRecorder recorder, Optional<ClaudeVersion> version, String cost) {
        record(recorder, SESSION, Optional.of(new BigDecimal(cost)), version);
    }

    private List<String> writtenCosts() {
        return events.ofType("cost").stream().map(line -> line.path("cost_usd").asText()).toList();
    }

    @Test
    void aResumedSessionCostsOnlyTheDifferenceFromItsEarlierTotal() {
        CostRecorder recorder = createRecorder(Map.of());

        record(recorder, SESSION, "1.00");
        record(recorder, SESSION, "1.50");
        record(recorder, new UUID(0, 2), "0.25");

        assertThat(writtenCosts()).containsExactly("1.0", "0.5", "0.25");
        assertThat(recorder.findBudgetStatus().orElseThrow().costToday()).isEqualByComparingTo("1.75");
    }

    @Test
    void aRestartKeepsTheEarlierTotalOfTheSession() {
        record(createRecorder(Map.of(SESSION, new BigDecimal("1.00"))), SESSION, "1.50");

        assertThat(writtenCosts()).containsExactly("0.5");
    }

    @Test
    void aTotalBelowTheEarlierTotalIsTheCostOfThePhase() {
        record(createRecorder(Map.of(SESSION, new BigDecimal("1.00"))), SESSION, "0.25");

        assertThat(writtenCosts()).containsExactly("0.25");
    }

    @Test
    void eachCostOfAnOldVersionCountsInFull() {
        CostRecorder recorder = createRecorder(Map.of());

        recordWithVersion(recorder, Optional.of(OLD_VERSION), "1.00");
        recordWithVersion(recorder, Optional.of(OLD_VERSION), "1.50");

        assertThat(writtenCosts()).containsExactly("1.0", "1.5");
        assertThat(recorder.findBudgetStatus().orElseThrow().costToday()).isEqualByComparingTo("2.50");
        assertThat(events.ofType("cost")).noneMatch(line -> line.has("session_total_usd"));
    }

    @Test
    void eachCostOfAnUnknownVersionCountsInFull() {
        CostRecorder recorder = createRecorder(Map.of());

        recordWithVersion(recorder, Optional.empty(), "1.00");
        recordWithVersion(recorder, Optional.empty(), "1.50");

        assertThat(writtenCosts()).containsExactly("1.0", "1.5");
    }

    /** After the upgrade, claude starts the total of the session from zero. */
    @Test
    void theFirstTotalAfterAnUpgradeOfClaudeCountsInFull() {
        CostRecorder recorder = createRecorder(Map.of());

        recordWithVersion(recorder, Optional.of(OLD_VERSION), "1.00");
        recordWithVersion(recorder, Optional.of(NEW_VERSION), "1.25");
        recordWithVersion(recorder, Optional.of(NEW_VERSION), "1.50");

        assertThat(writtenCosts()).containsExactly("1.0", "1.25", "0.25");
    }

    @Test
    void aSessionWithoutACostWritesNoCostEvent() {
        record(createRecorder(Map.of()), SESSION, Optional.empty(), Optional.of(NEW_VERSION));

        assertThat(writtenCosts()).isEmpty();
    }

    @Test
    void theCostEventNamesTheActionAndTheSession() {
        record(createRecorder(Map.of()), SESSION, "1.00");

        assertThat(events.ofType("cost")).singleElement().satisfies(line -> {
            assertThat(line.path("issue").asInt()).isEqualTo(7);
            assertThat(line.path("action").asText()).isEqualTo("coding");
            assertThat(line.path("session").asText()).isEqualTo(SESSION.toString());
            assertThat(line.path("paid").asBoolean()).isTrue();
        });
    }
}
