package com.meterian.factory.workflow;

import com.meterian.factory.agent.AgentException;
import com.meterian.factory.agent.CredentialMismatchException;
import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.GitHubRateLimitException;
import com.meterian.factory.github.Issue;
import com.meterian.factory.state.ActionType;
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
    static final String FAILED_WRITE_NOTE =
            "The worker could not write the retrospective in the pull request, because GitHub gave an error.";

    private static final System.Logger LOGGER = System.getLogger(RetrospectiveAction.class.getName());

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
        String headCommit = services.git().headCommit(worktree);
        SessionReport report = askTheAgent(record, worktree);
        if (hasChangedFiles(worktree, headCommit)) {
            return ActionResult.block(record, CHANGED_FILES_NOTE);
        }
        if (report.stopped()) {
            return ActionResult.stay(record);
        }
        Optional<String> answers = findAnswers(report);
        boolean isPublished = publishAnswers(issue, answers);
        if (answers.isEmpty()) {
            return endWithoutAnswers(record, report.success() ? NO_ANSWERS_NOTE : FAILED_SESSION_NOTE);
        }
        ActionResult.Event result = isPublished ? ActionResult.endWith(record, "done")
                : ActionResult.endWithReason(record, "done", FAILED_WRITE_NOTE);
        return result.withActionFields(describeAnswers(true));
    }

    /** False after a GitHub error. The error loses only the answers, so the worker does not ask the agent again. */
    private boolean publishAnswers(Issue issue, Optional<String> answers) {
        try {
            version.pullRequestPublisher().publishRetrospective(issue, answers);
            return true;
        } catch (GitHubRateLimitException exception) {
            throw exception;
        } catch (GitHubException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The retrospective of the issue #{0} is not in the pull "
                    + "request: {1}", issue.number(), exception.getMessage());
            return false;
        }
    }

    /** The last message of the session, or empty when the session failed or the message has no text. */
    private static Optional<String> findAnswers(SessionReport report) {
        return Optional.of(report.resultText().strip())
                .filter(answers -> report.success() && !answers.isEmpty());
    }

    private SessionReport askTheAgent(IssueRecord record, Path worktree)
            throws AgentException, CredentialMismatchException {
        return services.phaseRunner().runPhase(new PhaseRequest(record.issueNumber(),
                ActionType.RETROSPECTIVE, record.sessionId(), false, worktree, version.prompts().retrospective(),
                version.allowedTools(), new CommandContext(CommandType.CHECK_SESSION, version.mergeTargetBranch()))
                .asReadOnly());
    }

    /** The session has no tool that writes, but a hook of the repository can still change the reviewed files. */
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
