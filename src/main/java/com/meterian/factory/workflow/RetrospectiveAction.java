package com.meterian.factory.workflow;

import com.meterian.factory.agent.AgentException;
import com.meterian.factory.agent.CredentialMismatchException;
import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.github.Issue;
import com.meterian.factory.state.IssueRecord;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/**
 * Asks the agent about its own work, in the session that did the work, and writes the answers in the pull request.
 * The answers are information for the owner, so missing answers do not stop the issue.
 */
final class RetrospectiveAction implements Action {

    static final String NO_SESSION_NOTE =
            "The retrospective did not run, because this factory has no agent session of the issue.";
    static final String FAILED_SESSION_NOTE =
            "The retrospective session failed, so the pull request has no retrospective.";
    static final String NO_ANSWERS_NOTE = "The agent wrote no answers for the retrospective.";
    static final String CHANGED_FILES_NOTE = "The retrospective session changed the files.";

    private final ActionServices services;
    private final VersionServices version;

    RetrospectiveAction(ActionServices services, VersionServices version) {
        this.services = services;
        this.version = version;
    }

    @Override
    public ActionResult run(Issue issue, IssueRecord record, Path worktree)
            throws AgentException, CredentialMismatchException {
        if (!record.agentSessionStarted()) {
            return endWithoutAnswers(record, NO_SESSION_NOTE);
        }
        if (!services.phaseRunner().mayStartPhase()) {
            return ActionResult.stay(record);
        }
        FactoryFolder factoryFolder = new FactoryFolder(worktree);
        factoryFolder.deleteRetrospective();
        String headCommit = services.git().headCommit(worktree);
        SessionReport report = askTheAgent(record, worktree);
        if (hasChangedFiles(worktree, headCommit)) {
            return ActionResult.block(record, CHANGED_FILES_NOTE);
        }
        if (report.stopped()) {
            return ActionResult.stay(record);
        }
        Optional<String> answers = report.success() ? factoryFolder.readRetrospective() : Optional.empty();
        version.pullRequestPublisher().publishRetrospective(issue, answers);
        if (answers.isEmpty()) {
            return endWithoutAnswers(record, report.success() ? NO_ANSWERS_NOTE : FAILED_SESSION_NOTE);
        }
        return ActionResult.endWith(record, "done").withActionFields(describeAnswers(true));
    }

    private SessionReport askTheAgent(IssueRecord record, Path worktree)
            throws AgentException, CredentialMismatchException {
        return services.phaseRunner().runPhase(new PhaseRequest(record.issueNumber(), record.sessionId(), false,
                worktree, version.prompts().retrospective(), version.allowedTools()));
    }

    /** The reviews approved the files before this action, so the answers must not change them. */
    private boolean hasChangedFiles(Path worktree, String headCommit) {
        return services.git().hasUncommittedChanges(worktree)
                || !services.git().headCommit(worktree).equals(headCommit);
    }

    private static ActionResult endWithoutAnswers(IssueRecord record, String note) {
        return ActionResult.endWithReason(record, "done", note).withActionFields(describeAnswers(false));
    }

    private static Map<String, Object> describeAnswers(boolean hasAnswers) {
        return Map.of("answers", hasAnswers);
    }
}
