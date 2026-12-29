package com.meterian.factory.workflow;

import com.meterian.factory.agent.AgentException;
import com.meterian.factory.agent.AgentRunner;
import com.meterian.factory.agent.CredentialMismatchException;
import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.agent.UncollectedSessionException;
import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.events.WorkerEvents;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.usage.ContextTracker;
import com.meterian.factory.usage.PhaseGuard;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Runs one agent phase, records the session in the phase guard, and records the context of the agent in charge. */
final class PhaseRunner {

    private final AgentRunner agentRunner;
    private final PhaseGuard guard;
    private final ContextTracker contexts;
    private final WorkerEvents events;

    PhaseRunner(AgentRunner agentRunner, PhaseGuard guard, ContextTracker contexts, WorkerEvents events) {
        this.agentRunner = agentRunner;
        this.guard = guard;
        this.contexts = contexts;
        this.events = events;
    }

    /** Runs a phase of the agent in charge of the issue. */
    SessionReport runPhase(PhaseRequest request) throws AgentException, CredentialMismatchException {
        SessionReport report = runAndRecordInGuard(request);
        report.contextUsage().ifPresent(context -> contexts.record(request.issueNumber(), context));
        return report;
    }

    /** Runs a phase in a new session that no other phase uses. The context bar does not show this session. */
    SessionReport runInNewSession(int issueNumber, ActionType action, Path worktree, String prompt,
            List<String> allowedTools, CommandContext context) throws AgentException, CredentialMismatchException {
        return runAndRecordInGuard(
                new PhaseRequest(issueNumber, action, UUID.randomUUID(), true, worktree, prompt, allowedTools,
                        context));
    }

    boolean hasSavedSession(UUID sessionId, Path worktree) {
        return agentRunner.hasSavedSession(sessionId, worktree);
    }

    /** A phase that may not start reports the wait of the guard. */
    boolean mayStartPhase() {
        Optional<Instant> resumeTime = guard.resumesAt();
        resumeTime.ifPresent(until -> events.writeWait(guard.waitReason(), until));
        return resumeTime.isEmpty();
    }

    /** A session whose files did not come to the worktree still used the subscription or the budget. */
    private SessionReport runAndRecordInGuard(PhaseRequest request) throws AgentException, CredentialMismatchException {
        SessionReport report;
        try {
            report = agentRunner.runPhase(request);
        } catch (UncollectedSessionException exception) {
            guard.recordSession(request, exception.report());
            throw exception;
        }
        guard.recordSession(request, report);
        return report;
    }
}
