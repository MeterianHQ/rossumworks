package com.meterian.factory.workflow;

import com.meterian.factory.agent.AgentException;
import com.meterian.factory.agent.AgentRunner;
import com.meterian.factory.agent.CredentialMismatchException;
import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.agent.PhaseRefusedException;
import com.meterian.factory.board.BoardUpdates;
import com.meterian.factory.build.BuildRunner;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.definition.DefinitionLookup;
import com.meterian.factory.definition.DefinitionVersion;
import com.meterian.factory.definition.DefinitionVersionText;
import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.definition.StateDefinition;
import com.meterian.factory.definition.Target;
import com.meterian.factory.environment.IssueEnvironment;
import com.meterian.factory.events.WorkerEvents;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.GitException;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.GitHubRateLimitException;
import com.meterian.factory.github.Issue;
import com.meterian.factory.ownership.LostIssues;
import com.meterian.factory.ownership.OwnershipGuard;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.HandOver;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.usage.ContextTracker;
import com.meterian.factory.usage.PhaseGuard;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Moves one issue through the states of its workflow. Each call of advance runs one action and publishes the new
 * record. The action gives an event, and the workflow definition of the issue gives the next state.
 */
public final class IssueWorkflow {

    private static final System.Logger LOGGER = System.getLogger(IssueWorkflow.class.getName());
    /** The key of the built-in version: a record without a version uses it. A version is never this text. */
    private static final String BUILT_IN_VERSION = "built-in";
    private static final String CONTINUE_HINT =
            " Push Continue, or add the label factory:continue, to use the current definition."
                    + " To discard the work, add the label factory:start-again.";
    private static final String TOO_EARLY_NOTE =
            "The factory opens a live conversation only after the first coding action.";
    private static final String DONE_NOTE = "The issue is done; a live conversation has no effect.";
    private static final String ALREADY_OPEN_NOTE = "The live conversation is already open: ";

    private final GitHubClient gitHub;
    private final DefinitionLookup definitions;
    private final WorkspaceLayout layout;
    private final LiveSessions liveSessions;
    private final OwnerApproval ownerApproval;
    private final IssueTextCheck issueTextCheck;
    private final LiveMode liveMode;
    private final LiveFileCollector liveFileCollector;
    private final LiveDecisions liveDecisions;
    private final LiveRecordPublisher livePublisher;
    private final UnknownSessionCloser unknownSessionCloser;
    private final OnAnyStateMoves onAnyStateMoves;
    private final MoveRunner moveRunner;
    private final LimitCheck limitCheck;
    private final ActionEndReport actionEndReport;
    private final ActionServices services;
    /** The notes of the review round of the current action, by issue number. Each issue thread uses its own entry. */
    private final Map<Integer, List<ReviewNote>> reviewNotesToPublish = new ConcurrentHashMap<>();
    /** The actions of each definition version, by version. Several issue threads read and fill this map. */
    private final Map<String, ActionSet> actionSets = new ConcurrentHashMap<>();

    /** The actions use the time of the system. */
    public IssueWorkflow(FactoryConfiguration configuration, GitHubClient gitHub, Git git, AgentRunner agentRunner,
                         DefinitionLookup definitions,
                         BuildRunner buildRunner, Duration mergeRetryDelay, PhaseGuard guard,
                         WorkspaceLayout layout, String workerLogin,
                         LiveSessions liveSessions, BoardUpdates board, ContextTracker contexts,
                         PageRequests pageRequests, RetrySettings retrySettings, OwnershipGuard ownershipGuard,
                         LostIssues lostIssues, WorkerEvents events, IssueEnvironment environment) {
        this(configuration, gitHub, git, agentRunner, definitions, buildRunner, mergeRetryDelay, guard, layout,
                workerLogin, liveSessions, board, contexts, pageRequests, retrySettings, ownershipGuard, lostIssues,
                events, environment, Clock.systemUTC());
    }

    /**
     * @param definitions     the definition version of each record
     * @param mergeRetryDelay the wait between two attempts of a squash merge
     * @param guard           the guard that tells when a new phase may start
     * @param ownershipGuard  the check that this factory still owns the issue before a change on GitHub
     * @param lostIssues      the issues that another account owns now
     * @param events          the lines of the file events.jsonl, for a monitoring agent
     * @param environment     the place where the sessions, the builds, and the live conversations run
     * @param clock           the time of the actions, for example the start of a wait for check runs
     */
    public IssueWorkflow(FactoryConfiguration configuration, GitHubClient gitHub, Git git, AgentRunner agentRunner,
                         DefinitionLookup definitions,
                         BuildRunner buildRunner, Duration mergeRetryDelay, PhaseGuard guard,
                         WorkspaceLayout layout, String workerLogin,
                         LiveSessions liveSessions, BoardUpdates board, ContextTracker contexts,
                         PageRequests pageRequests, RetrySettings retrySettings, OwnershipGuard ownershipGuard,
                         LostIssues lostIssues, WorkerEvents events, IssueEnvironment environment, Clock clock) {
        this.gitHub = gitHub;
        this.moveRunner = new MoveRunner(events, environment.resultFiles());
        this.limitCheck = new LimitCheck(moveRunner);
        this.actionEndReport = new ActionEndReport(events, Clock.systemUTC());
        this.definitions = definitions;
        this.layout = layout;
        this.liveSessions = liveSessions;
        this.ownerApproval = new OwnerApproval(gitHub);
        StatusPublisher statusPublisher = new StatusPublisher(gitHub, workerLogin, definitions, board, lostIssues);
        this.issueTextCheck = new IssueTextCheck(ownerApproval);
        PhaseRunner phaseRunner = new PhaseRunner(agentRunner, guard, contexts, events);
        this.liveDecisions = new LiveDecisions(gitHub, environment.resultFiles());
        this.liveMode = new LiveMode(git, gitHub, liveSessions, pageRequests, environment);
        this.liveFileCollector = new LiveFileCollector(environment);
        this.livePublisher = new LiveRecordPublisher(statusPublisher, liveSessions, liveFileCollector, layout);
        this.unknownSessionCloser = new UnknownSessionCloser(liveSessions, liveFileCollector, layout);
        this.onAnyStateMoves = new OnAnyStateMoves(definitions, layout, events, environment.resultFiles());
        ForwardCheckFailure forwardCheckFailure =
                new ForwardCheckFailure(statusPublisher, retrySettings.forwardChecks(), ownershipGuard);
        this.services = new ActionServices(configuration, gitHub, git, buildRunner, mergeRetryDelay, ownerApproval,
                statusPublisher, forwardCheckFailure, phaseRunner, liveMode, liveSessions, reviewNotesToPublish,
                retrySettings, ownershipGuard, new OwnerComments(gitHub, workerLogin), events, clock, environment);
    }

    /** The review notes go to the pull request only after the record of their round is on GitHub. */
    public IssueRecord advance(IssueRecord record) throws CredentialMismatchException {
        reviewNotesToPublish.remove(record.issueNumber());
        Issue issue = gitHub.issue(record.issueNumber());
        IssueRecord next = runCurrentAction(issue, record);
        IssueRecord published = livePublisher.publish(issue, record, next);
        publishReviewNotes(issue, record);
        return published;
    }

    /**
     * Moves the issue to the enter target, and opens the conversation at once. A finished issue and an issue
     * without a started agent session do not move: they get a note.
     */
    public IssueRecord enter(IssueRecord record) {
        Issue issue = gitHub.issue(record.issueNumber());
        try {
            IssueRecord next = enterTheConversation(issue, record);
            return livePublisher.publish(issue, record, next);
        } catch (CredentialMismatchException exception) {
            throw new IllegalStateException("The conversation action runs no agent session.", exception);
        }
    }

    /**
     * True when the issue waits for the owner: the finish state, an approval, a state without an action, or an
     * open live conversation.
     */
    public static boolean isWaiting(IssueRecord record) {
        Optional<ActionType> action = record.action();
        if (action.isEmpty()) {
            return true;
        }
        return switch (action.get()) {
            case FINISH, APPROVAL -> true;
            case CONVERSATION -> record.live().isPresent();
            case PREPARE, CODING, BUILD, REVIEWS, RISK, RETROSPECTIVE, MERGE_GATE -> false;
        };
    }

    /**
     * True when the loop of the issue stops: the issue waits, and the start of its action is done. The finish
     * action and the start of an approval run in the same loop as the move.
     */
    public static boolean isAtRest(IssueRecord record) {
        boolean runsAtTheEntry = record.action().filter(type -> type == ActionType.FINISH
                || type == ActionType.APPROVAL).isPresent();
        return isWaiting(record) && !(runsAtTheEntry && !record.actionStarted());
    }

    /**
     * Tells if the worker starts the issue now. An issue that waits for you starts only with the answer it waits
     * for: the label factory:approve, or a continue request. The start of an approval always runs.
     */
    public boolean isStartable(Issue issue, IssueRecord record) {
        Optional<ActionType> action = record.action();
        if (action.isEmpty()) {
            return isContinueRequested(record);
        }
        return switch (action.get()) {
            case APPROVAL -> !record.actionStarted() || ownerApproval.isGiven(issue);
            case CONVERSATION -> record.live().isEmpty() || isContinueRequested(record);
            case PREPARE, CODING, BUILD, REVIEWS, RISK, RETROSPECTIVE, MERGE_GATE, FINISH -> true;
        };
    }

    private boolean isContinueRequested(IssueRecord record) {
        return liveSessions.isContinueRequested(record.issueNumber());
    }

    /** A failure loses only the notes: the review round stays, and the next round writes its notes again. */
    private void publishReviewNotes(Issue issue, IssueRecord record) {
        List<ReviewNote> notes = reviewNotesToPublish.remove(issue.number());
        if (notes == null) {
            return;
        }
        try {
            actionSetOf(record).pullRequestPublisher().publishReviewNotes(issue, notes);
        } catch (GitHubRateLimitException exception) {
            throw exception;
        } catch (GitHubException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The review notes of the issue #{0} are not in the pull "
                    + "request: {1}", issue.number(), exception.getMessage());
        }
    }

    private IssueRecord enterTheConversation(Issue issue, IssueRecord record) throws CredentialMismatchException {
        if (record.action().equals(Optional.of(ActionType.FINISH))) {
            return record.withNote(DONE_NOTE);
        }
        if (!record.agentSessionStarted() || !Files.isDirectory(layout.worktree(record.issueNumber()))) {
            return record.withNote(TOO_EARLY_NOTE);
        }
        Optional<String> openLink = liveMode.findOpenLink(record);
        if (openLink.isPresent()) {
            return record.withNote(ALREADY_OPEN_NOTE + openLink.get());
        }
        IssueRecord moved;
        try {
            moved = onAnyStateMoves.moveToEnterTarget(record);
        } catch (IllegalStateException exception) {
            return stopOnAnUnloadableDefinition(record, exception);
        }
        return runCurrentAction(issue, moved);
    }

    /**
     * Fail closed: while a session that the record does not know can run, no action starts. An issue whose
     * definition version does not load runs no action.
     */
    private IssueRecord runCurrentAction(Issue issue, IssueRecord record) throws CredentialMismatchException {
        Optional<IssueRecord> withoutUnknownSession;
        try {
            withoutUnknownSession = unknownSessionCloser.closeUnknownSession(record);
        } catch (UncheckedIOException exception) {
            return stopOnAFailedSessionCheck(record, exception);
        }
        if (withoutUnknownSession.isEmpty()) {
            return record;
        }
        IssueRecord known = withoutUnknownSession.get();
        ActionSet actionSet;
        try {
            actionSet = actionSetOf(known);
        } catch (IllegalStateException exception) {
            return continueWithTheCurrentDefinition(issue, known, exception);
        }
        if (needsTheMissingWorktree(known)) {
            return continueWithoutWorktree(issue, known, actionSet);
        }
        return runActionAndCatchFailures(issue, known, actionSet);
    }

    /** The owner must see that the environment does not answer. A merged change is final, so it only gets a note. */
    private IssueRecord stopOnAFailedSessionCheck(IssueRecord record, UncheckedIOException exception) {
        if (isInTheFinishState(record)) {
            return MergedIssue.noteFailureInTheFinishState(record, exception);
        }
        return onAnyStateMoves.moveToBlockTarget(withoutTheVerdictsOfAFailedRound(record),
                "The check of the live conversation failed: " + exception.getMessage());
    }

    /** The actions after prepare work in the worktree. The finish action ends the issue without it. */
    private boolean needsTheMissingWorktree(IssueRecord record) {
        boolean usesTheWorktree = record.action()
                .filter(type -> type != ActionType.PREPARE && type != ActionType.FINISH).isPresent();
        return usesTheWorktree && !Files.isDirectory(layout.worktree(record.issueNumber()));
    }

    /**
     * Another machine or work folder made the worktree. The start state makes it again from the branch on GitHub,
     * and the build and the reviews prove the change on this machine. An approval wait stays: after the approval,
     * the approval action moves the issue to the start state.
     */
    private IssueRecord continueWithoutWorktree(Issue issue, IssueRecord record, ActionSet actionSet)
            throws CredentialMismatchException {
        String branch = WorkspaceLayout.branch(record.issueNumber());
        if (gitHub.findBranchHead(branch).isEmpty()) {
            return onAnyStateMoves.moveToBlockTarget(record, "This machine has no worktree of the issue, and GitHub "
                    + "has no branch " + branch + ". Add the label factory:start-again.");
        }
        if (record.action().equals(Optional.of(ActionType.APPROVAL))) {
            return runActionAndCatchFailures(issue, markApprovalWaitToContinue(record, branch), actionSet);
        }
        return moveToTheStartState(record, branch, actionSet);
    }

    private static IssueRecord markApprovalWaitToContinue(IssueRecord record, String branch) {
        if (record.handOver().equals(Optional.of(HandOver.CONTINUES_PUSHED_BRANCH))) {
            return record;
        }
        return record.withHandOver(HandOver.CONTINUES_PUSHED_BRANCH)
                .withNewestNote("This machine has no worktree of the issue. After the approval, the worker makes it "
                        + "from the branch " + branch + ", and builds and reviews the change again.");
    }

    private IssueRecord moveToTheStartState(IssueRecord record, String branch, ActionSet actionSet) {
        FactoryDefinition definition = actionSet.definition();
        IssueRecord continuing = record.withHandOver(HandOver.CONTINUES_PUSHED_BRANCH)
                .withNewestNote("This machine has no worktree of the issue. The worker makes it from the branch "
                        + branch + ", and builds and reviews the change again.");
        return moveRunner.moveTo(definition, continuing, new Target.ToState(definition.workflow().start()),
                layout.worktree(record.issueNumber()));
    }

    /**
     * Your Continue on an issue whose definition does not load is your permission to use the current definition.
     * The issue keeps its work, and its state must exist in the current definition.
     */
    private IssueRecord continueWithTheCurrentDefinition(Issue issue, IssueRecord record,
                                                         IllegalStateException loadFailure)
            throws CredentialMismatchException {
        Optional<DefinitionVersion> current = definitions.current();
        if (!isContinueRequested(record) || current.isEmpty()) {
            return stopOnAnUnloadableDefinition(record, loadFailure);
        }
        String currentText = DefinitionVersionText.shorten(current.get().identifier());
        Map<String, StateDefinition> states = current.get().definition().workflow().states();
        StateDefinition state = states.get(record.state());
        if (state == null) {
            liveSessions.clearContinueRequest(record.issueNumber());
            return record.withNewestNote("Continue cannot use the current definition " + currentText
                    + ": it has no state " + record.state() + ". Add the label factory:start-again.");
        }
        IssueRecord adopted = record.withDefinitionVersion(current.get().identifier())
                .withMove(state.name(), state.actionType(), state.stage())
                .withNewestNote("The worker continues the issue with the current definition " + currentText
                        + ", because the definition " + shortenVersionOf(record) + " of the issue does not load.");
        return runActionAndCatchFailures(issue, adopted, actionSetOf(adopted));
    }

    private static String shortenVersionOf(IssueRecord record) {
        return DefinitionVersionText.shorten(record.definitionVersion().orElse(BUILT_IN_VERSION));
    }

    /** The definition is the same for all records with the same version, so each version builds its actions once. */
    private ActionSet actionSetOf(IssueRecord record) {
        String version = record.definitionVersion().orElse(BUILT_IN_VERSION);
        return actionSets.computeIfAbsent(version, key -> ActionSet.create(definitions.definitionOf(record), services));
    }

    /** A merged change is final: the record keeps its state and gets the note. Any other issue blocks. */
    private IssueRecord stopOnAnUnloadableDefinition(IssueRecord record, IllegalStateException exception) {
        String note = "The definition " + shortenVersionOf(record) + " of the issue does not load: "
                + exception.getMessage() + ".";
        if (isInTheFinishState(record)) {
            return MergedIssue.noteFailureInTheFinishState(record, exception).withNote(note);
        }
        return onAnyStateMoves.moveToBlockTarget(record, note + CONTINUE_HINT);
    }

    private IssueRecord runActionAndCatchFailures(Issue issue, IssueRecord record, ActionSet actionSet)
            throws CredentialMismatchException {
        Path worktree = layout.worktree(record.issueNumber());
        return addNotesOfTheEnvironment(recoverAndRunAction(issue, record, actionSet, worktree), worktree);
    }

    /** The newest note of the action stays the newest note, because the card shows it. */
    private IssueRecord addNotesOfTheEnvironment(IssueRecord record, Path worktree) {
        IssueRecord noted = record;
        for (String note : services.environment().takeNotes(worktree)) {
            noted = noted.withNote(note);
        }
        return record.newestNote().map(noted::withNewestNote).orElse(noted);
    }

    /** A refused agent session keeps the record from before the action: the worker shuts down. */
    private IssueRecord recoverAndRunAction(Issue issue, IssueRecord record, ActionSet actionSet, Path worktree)
            throws CredentialMismatchException {
        try {
            if (!record.action().map(ActionType::discardsTheWork).orElse(false)) {
                services.environment().recover(worktree);
            }
            return runAction(issue, record, actionSet, worktree);
        } catch (PhaseRefusedException refused) {
            return restoreKeptRecordOnGitHub(issue, record);
        } catch (GitException | UncheckedIOException exception) {
            return failAction(actionSet.definition(), record, "An action failed: " + exception.getMessage(),
                    exception);
        } catch (AgentException exception) {
            return failAction(actionSet.definition(), record, "The agent session failed: " + exception.getMessage(),
                    exception);
        }
    }

    /**
     * The refused action can publish a later record, for example the start of a review round. The workflow does not
     * know which record is on GitHub, so it always writes the kept record. The worker stops, so a GitHub failure only
     * writes a log line: a restart reads the record from GitHub again.
     */
    private IssueRecord restoreKeptRecordOnGitHub(Issue issue, IssueRecord record) {
        try {
            return services.statusPublisher().publish(issue, null, record);
        } catch (GitHubException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The kept record of the issue #{0} is not on GitHub after a "
                    + "refused phase: {1}", issue.number(), exception.getMessage());
            return record;
        }
    }

    /**
     * The finish action always runs: its cleanup can be left from an earlier run. An action that uses the issue
     * text does not start when the text changed. The earlier reviews read the old text, so the next review round
     * reads the full change without the earlier findings.
     */
    private IssueRecord runAction(Issue issue, IssueRecord record, ActionSet actionSet, Path worktree)
            throws AgentException, CredentialMismatchException {
        FactoryDefinition definition = actionSet.definition();
        Action action = actionSet.actionOf(record.action());
        if (isInTheFinishState(record)) {
            return applyResult(definition, actionEndReport.run(action, issue, record, worktree), worktree);
        }
        if (issueTextCheck.hasChanged(issue, record)) {
            return onAnyStateMoves.moveToTextChangedTarget(
                    record.withoutReviewsApprovedTree().withoutEarlierFindingsHash());
        }
        if (!record.actionStarted()) {
            return startAction(issue, record, actionSet, worktree);
        }
        return applyResult(definition, actionEndReport.run(action, issue, record, worktree), worktree);
    }

    /** An entry counts only when the action starts, so a limit that refuses the entry does not count it. */
    private IssueRecord startAction(Issue issue, IssueRecord record, ActionSet actionSet, Path worktree)
            throws AgentException, CredentialMismatchException {
        FactoryDefinition definition = actionSet.definition();
        Optional<IssueRecord> refused = limitCheck.refuseEntry(definition, record, worktree);
        if (refused.isPresent()) {
            return refused.get();
        }
        IssueRecord started = LimitCheck.countEntry(definition, record).withActionStarted();
        Action action = actionSet.actionOf(record.action());
        Optional<ActionResult> startResult = actionEndReport.start(action, issue, started);
        ActionResult result = startResult.isPresent() ? startResult.get()
                : actionEndReport.run(action, issue, started, worktree);
        return applyResult(definition, result, worktree);
    }

    private IssueRecord applyResult(FactoryDefinition definition, ActionResult result, Path worktree) {
        return switch (result) {
            case ActionResult.Event event -> moveRunner.move(definition, event, worktree);
            case ActionResult.MoveTo moveTo ->
                    moveRunner.moveTo(definition, moveTo.record(), new Target.ToState(moveTo.stateName()), worktree);
            case ActionResult.Stay stay -> stay.record();
            case ActionResult.Blocked blocked -> onAnyStateMoves.moveToBlockTarget(blocked.record(), blocked.reason());
        };
    }

    /** A merged change is final, so a failure after the merge never blocks the issue. */
    private IssueRecord failAction(FactoryDefinition definition, IssueRecord record, String reason,
            Exception exception) {
        if (isInTheFinishState(record)) {
            return MergedIssue.noteFailureAfterTheMerge(record, definition.workflow().finishState(), exception);
        }
        return onAnyStateMoves.moveToBlockTarget(closeTheLiveSession(withoutTheVerdictsOfAFailedRound(record)),
                reason);
    }

    /** The failed round published its start, so the verdicts of the earlier round must not come back. */
    private static IssueRecord withoutTheVerdictsOfAFailedRound(IssueRecord record) {
        return record.action().equals(Optional.of(ActionType.REVIEWS)) ? record.withoutReviews() : record;
    }

    /** The block target has no conversation: the record must never know less than tmux. */
    private IssueRecord closeTheLiveSession(IssueRecord record) {
        if (record.live().isEmpty()) {
            return record;
        }
        liveSessions.close(record.issueNumber());
        liveFileCollector.collectAfterTheClose(layout.worktree(record.issueNumber()));
        liveDecisions.post(record.issueNumber(), layout.worktree(record.issueNumber()));
        return record.withoutLive();
    }

    private static boolean isInTheFinishState(IssueRecord record) {
        return record.action().equals(Optional.of(ActionType.FINISH));
    }
}
