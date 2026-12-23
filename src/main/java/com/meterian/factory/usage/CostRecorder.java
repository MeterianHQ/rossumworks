package com.meterian.factory.usage;

import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.events.WorkerEvents;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Writes the cost of each phase to events.jsonl, and gives the phase to the guard of the provider. A resumed session
 * reports the total cost of all its phases, so the cost of one phase is the difference from the earlier total.
 */
public final class CostRecorder implements PhaseGuard {

    private final PhaseGuard guard;
    private final WorkerEvents events;
    private final boolean paid;
    private final Map<UUID, BigDecimal> totalsBySession;

    /**
     * @param paid            true when the owner pays each session, false when the cost is only an estimate
     * @param totalsBySession the newest total of each session of the earlier runs of the worker
     */
    public CostRecorder(PhaseGuard guard, WorkerEvents events, boolean paid, Map<UUID, BigDecimal> totalsBySession) {
        this.guard = guard;
        this.events = events;
        this.paid = paid;
        this.totalsBySession = new HashMap<>(totalsBySession);
    }

    @Override
    public void recordSession(PhaseRequest request, SessionReport report) {
        Optional<BigDecimal> phaseCost = report.costUsd().map(total -> writePhaseCost(request, total));
        guard.recordSession(request, report.withCost(phaseCost));
    }

    private BigDecimal writePhaseCost(PhaseRequest request, BigDecimal sessionTotal) {
        BigDecimal phaseCost = replaceSessionTotal(request.sessionId(), sessionTotal);
        events.writeCost(request.issueNumber(), request.action().yamlName(), phaseCost, request.sessionId(),
                sessionTotal, paid);
        return phaseCost;
    }

    /** A total below the earlier total means that claude started to count again from zero. */
    private synchronized BigDecimal replaceSessionTotal(UUID sessionId, BigDecimal sessionTotal) {
        BigDecimal earlierTotal = totalsBySession.getOrDefault(sessionId, BigDecimal.ZERO);
        totalsBySession.put(sessionId, sessionTotal);
        return sessionTotal.compareTo(earlierTotal) < 0 ? sessionTotal : sessionTotal.subtract(earlierTotal);
    }

    @Override
    public Optional<Instant> resumesAt() {
        return guard.resumesAt();
    }

    @Override
    public String waitReason() {
        return guard.waitReason();
    }

    @Override
    public Optional<BudgetStatus> findBudgetStatus() {
        return guard.findBudgetStatus();
    }
}
