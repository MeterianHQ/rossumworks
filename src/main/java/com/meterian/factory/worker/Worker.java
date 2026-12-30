package com.meterian.factory.worker;

import com.meterian.factory.agent.CredentialMismatchException;
import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.board.BoardUpdates;
import com.meterian.factory.board.CollectionSwitch;
import com.meterian.factory.board.FactorySwitch;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.definition.StageNames;
import com.meterian.factory.definition.DefinitionSource;
import com.meterian.factory.definition.DefinitionVersion;
import com.meterian.factory.definition.StateDefinition;
import com.meterian.factory.definition.WorkflowDefinition;
import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.events.FactoryVersion;
import com.meterian.factory.events.WorkerEvents;
import com.meterian.factory.feature.FeatureScope;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.GitHubRateLimitException;
import com.meterian.factory.github.Issue;
import com.meterian.factory.github.IssueComment;
import com.meterian.factory.github.RequestLabels;
import com.meterian.factory.ownership.IssueClaim;
import com.meterian.factory.ownership.LostIssues;
import com.meterian.factory.ownership.Ownership;
import com.meterian.factory.ownership.OwnershipLostException;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.HandOver;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.LiveSession;
import com.meterian.factory.state.StatusComment;
import com.meterian.factory.workflow.ContinueCheck;
import com.meterian.factory.workflow.IssueDefinitionFacts;
import com.meterian.factory.workflow.IssueText;
import com.meterian.factory.workflow.IssueWorkflow;
import com.meterian.factory.workflow.LiveDecisions;
import com.meterian.factory.workflow.MergedIssue;
import com.meterian.factory.workflow.MoveReport;
import com.meterian.factory.workflow.OnAnyStateMoves;
import com.meterian.factory.workflow.PageRequests;
import com.meterian.factory.workflow.StatusPublisher;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Polls GitHub, takes the labeled issues into the queue, and runs each issue in a loop on the executor. */
public final class Worker {

    private static final System.Logger LOGGER = System.getLogger(Worker.class.getName());
    private static final String FACTORY_LABEL = RequestLabels.FACTORY;
    private static final String HUMAN_LABEL = "human";
    private static final String APPROVE_LABEL = RequestLabels.APPROVE;
    private static final String BLOCK_LABEL = RequestLabels.BLOCK;
    private static final String BROKEN_RECORD_NOTE =
            "The status record of the factory is broken. The factory does not work on this issue.";
    private static final String DONE_BLOCK_NOTE = "The issue is already done; the block has no effect.";
    private static final String OWNER_BLOCK_NOTE = "The owner blocked the issue.";
    private static final String TAKE_OVER_WAITS_NOTE =
            "The work of the earlier owner waits for a free slot of parallel-issues.";
    private static final String CONTINUE_WAITS_NOTE =
            "The continue waits for a free slot of parallel-issues: other issues are in work or in a live conversation.";
    private static final String CONTINUE_AFTER_START_NOTE =
            "The continue waits for the factory: the issue continues after you click Start.";
    private static final Duration EARLY_POLL_DELAY = Duration.ofSeconds(2);

    private final FactoryConfiguration configuration;
    private final GitHubClient gitHub;
    private final IssueWorkflow workflow;
    private final DefinitionSource definitions;
    private final PhaseStopper phaseStopper;
    private final PageRequests pageRequests;
    private final String workerLogin;
    private final ExecutorService executor;
    private final WorkspaceLayout layout;
    private final StatusPublisher statusPublisher;
    private final OnAnyStateMoves onAnyStateMoves;
    private final RestartPreparation restartPreparation;
    private final EnterRequests enterRequests;
    private final ContinueRequests continueRequests;
    private final StartAgainRequests startAgainRequests;
    private final OtherTargetBlock otherTargetBlock;
    private final LiveRecordCheck liveRecordCheck;
    private final LiveSessions liveSessions;
    private final LiveDecisions liveDecisions;
    private final RateLimitWait rateLimitWait;
    private final IssueClaim issueClaim;
    private final OwnershipRelease ownershipRelease;
    private final OwnershipTakeover ownershipTakeover;
    private final EarlierOwnerRecord earlierOwnerRecord;
    private final BoardUpdates board;
    private final FactorySwitch factorySwitch;
    private final CollectionSwitch collectionSwitch;
    private final LostIssues lostIssues;
    private final ReleasedIssues releasedIssues = new ReleasedIssues();
    private final CountDownLatch stopSignal = new CountDownLatch(1);
    private final PollWait pollWait;
    private final Set<Integer> issuesInWork = new HashSet<>();
    /** The issues with a block that is requested or in progress. */
    private final Set<Integer> blockedIssues = new HashSet<>();
    /** The issues in work with a request of factory:enter. The worker stops the action, and the loop then enters. */
    private final Set<Integer> enterRequestedIssues = new HashSet<>();
    /** The issues in work that another account owns now. The loop starts no next action, and then releases it. */
    private final Set<Integer> issuesOfAnotherOwner = new HashSet<>();
    /** The issues with a release in progress. The poll neither releases nor starts them again. */
    private final Set<Integer> releasesInProgress = new HashSet<>();
    private final LiveSessionSlots liveSessionSlots = new LiveSessionSlots();
    private final CardSlots cardSlots;
    private final WorkerEvents events;
    private final WorkerMove workerMove;
    /** The start and the stop lines of the worker take this lock, so that a stop line always follows its start line. */
    private final Object startAndStopLock = new Object();
    private boolean startReported;
    private boolean stopReported;
    private final PollSlotChecks pollSlotChecks = new PollSlotChecks();
    private final WaitingTakeOvers waitingTakeOvers = new WaitingTakeOvers();
    private final StartRefusals startRefusals = new StartRefusals();
    private final UnassignedIssueNotices unassignedIssueNotices = new UnassignedIssueNotices();
    private final FeatureScope featureScope;
    private final IgnoredSubIssueNotices ignoredSubIssueNotices;
    private volatile boolean credentialMismatchFound;
    private boolean labelsEnsured;

    public Worker(FactoryConfiguration configuration, GitHubClient gitHub, IssueWorkflow workflow,
                  DefinitionSource definitions, PhaseStopper phaseStopper, PageRequests pageRequests,
                  String workerLogin, ExecutorService executor, LiveSessions liveSessions, Clock clock,
                  BoardUpdates board, FactorySwitch factorySwitch, CollectionSwitch collectionSwitch,
                  LostIssues lostIssues, WorkerEvents events, ResultFiles resultFiles) {
        this.configuration = configuration;
        this.events = events;
        this.gitHub = gitHub;
        this.workflow = workflow;
        this.definitions = definitions;
        this.phaseStopper = phaseStopper;
        this.liveDecisions = new LiveDecisions(gitHub, resultFiles);
        this.pageRequests = pageRequests;
        this.workerLogin = workerLogin;
        this.executor = executor;
        this.board = board;
        this.factorySwitch = factorySwitch;
        this.collectionSwitch = collectionSwitch;
        this.lostIssues = lostIssues;
        this.layout = new WorkspaceLayout(configuration.workDirectory());
        this.statusPublisher = new StatusPublisher(gitHub, workerLogin, definitions, board, lostIssues);
        this.onAnyStateMoves = new OnAnyStateMoves(definitions, layout, events, resultFiles);
        this.workerMove = new WorkerMove(new MoveReport(events));
        this.restartPreparation = new RestartPreparation(gitHub, layout, definitions, workerMove);
        this.enterRequests = new EnterRequests(gitHub, workflow, board, pageRequests);
        this.continueRequests = new ContinueRequests(gitHub, liveSessions, board);
        this.startAgainRequests = new StartAgainRequests(gitHub, statusPublisher, definitions, workerMove,
                configuration.feature());
        this.otherTargetBlock = new OtherTargetBlock(configuration.feature(), gitHub, statusPublisher, definitions,
                onAnyStateMoves, workerMove, phaseStopper, liveSessions);
        this.liveRecordCheck = new LiveRecordCheck(liveSessions, statusPublisher);
        this.liveSessions = liveSessions;
        this.rateLimitWait = new RateLimitWait(clock, events);
        this.issueClaim = new IssueClaim(gitHub, workerLogin);
        this.ownershipRelease = new OwnershipRelease(gitHub, statusPublisher, workerLogin);
        this.ownershipTakeover = new OwnershipTakeover(gitHub, statusPublisher, workerLogin, definitions,
                onAnyStateMoves, workerMove);
        this.earlierOwnerRecord = new EarlierOwnerRecord(gitHub, workerLogin);
        this.cardSlots = new CardSlots(new IssueDefinitionFacts(definitions));
        this.featureScope = new FeatureScope(configuration.feature());
        this.ignoredSubIssueNotices = new IgnoredSubIssueNotices(featureScope);
        this.pollWait = new PollWait(configuration.limits().pollInterval(), EARLY_POLL_DELAY);
    }

    /**
     * Reads the definition of the default branch, then the labeled issues once: block requests, intake, and the
     * start of the issues up to the limit. In a wait for the reset of the GitHub rate limit, the poll sends no
     * request. A stopped factory starts no issue. A stopped factory and a paused collection leave a new issue
     * untouched. With only-assigned-issues, the worker leaves a new issue without an assignee untouched.
     */
    public void pollOnce() {
        if (isStopped() || rateLimitWait.isWaiting()) {
            return;
        }
        pollSlotChecks.startPoll();
        try {
            definitions.refresh();
            verifyEnoughRequestsRemain();
            ensureLabelsOnce();
            List<IssueRecord> startable = new ArrayList<>();
            List<Issue> labeledIssues = readLabeledIssues();
            Set<Integer> labeledNumbers = numbersOf(labeledIssues);
            cardSlots.forgetAllExcept(labeledNumbers);
            waitingTakeOvers.forgetAllExcept(labeledNumbers);
            startRefusals.forgetAllExcept(labeledNumbers);
            unassignedIssueNotices.forgetAllExcept(labeledNumbers);
            List<Issue> ownedIssues = claimOwnedIssues(labeledIssues);
            board.recordPoll(ownedIssues);
            Set<Integer> earlierLiveIssues = liveSessionSlots.startPoll();
            checkIssues(ownedIssues, startable);
            checkDeferredIssues(pollSlotChecks.finishChecks(), startable);
            Set<Integer> closedIssues = closeTheSessionsOfClosedIssues(earlierLiveIssues, labeledNumbers);
            liveSessionSlots.finishPoll(earlierLiveIssues,
                    issueNumber -> !closedIssues.contains(issueNumber) && liveRecordCheck.isSessionOpen(issueNumber));
            startIssues(orderForTheSlots(startable, earlierLiveIssues));
        } catch (GitHubException exception) {
            logGitHubFailure("The poll", exception);
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "The poll failed.", exception);
        } finally {
            logRequestCounts();
        }
    }

    private void checkIssues(List<Issue> issues, List<IssueRecord> startable) {
        for (Issue issue : issues) {
            verifyEnoughRequestsRemain();
            checkIssue(issue).ifPresent(startable::add);
        }
    }

    private void checkDeferredIssues(List<PollSlotChecks.DeferredCheck> deferredChecks,
                                     List<IssueRecord> startable) {
        for (PollSlotChecks.DeferredCheck deferredCheck : deferredChecks) {
            verifyEnoughRequestsRemain();
            checkDeferredIssue(deferredCheck).ifPresent(startable::add);
        }
    }

    /**
     * Fail closed: after a failed check, the worker does not know the slot of each card. So it starts no card that
     * takes a new slot in this poll. The other cards still start.
     */
    private void startIssues(List<IssueRecord> orderedRecords) {
        if (pollSlotChecks.hasAFailedCheck()) {
            LOGGER.log(System.Logger.Level.WARNING, "A check failed in this poll, so the worker takes no new card.");
        }
        for (IssueRecord record : orderedRecords) {
            verifyEnoughRequestsRemain();
            if (factorySwitch.isStopRequested()) {
                continue;
            }
            if (!pollSlotChecks.hasAFailedCheck() || !cardSlots.takesANewSlot(record)) {
                startIssue(record);
            }
        }
    }

    /**
     * The margin of the rate limit stops only the poll: the intake and new work. A running action keeps its
     * requests, so that it can publish its result.
     */
    private void verifyEnoughRequestsRemain() {
        gitHub.findLowRemainingReset().ifPresent(resetTime -> {
            throw new GitHubRateLimitException("Few GitHub requests remain until " + resetTime + ".", resetTime);
        });
    }

    /** The requests of the issue threads between two polls count in the line of the next poll. */
    private void logRequestCounts() {
        LOGGER.log(System.Logger.Level.INFO, PollRequestSummary.describe(gitHub.takeRequestCounts()));
    }

    /** Polls at the poll interval, and after each early poll request, until the worker stops. */
    public void runUntilStopped() throws InterruptedException {
        reportStartOnce();
        while (!isStopped()) {
            pollOnce();
            pollWait.awaitNextPoll();
        }
    }

    /** The page asks for a poll after an action, so that the worker acts on its label in seconds. */
    public void requestEarlyPoll() {
        pollWait.requestEarlyPoll();
    }

    public boolean isStopped() {
        return stopSignal.getCount() == 0;
    }

    /** Tells if the worker stopped because a claude session did not use the credential of the provider. */
    public boolean foundACredentialMismatch() {
        return credentialMismatchFound;
    }

    /** Tells why a feature factory starts no action, when its feature is not open. */
    public Optional<String> findFeatureWarning() {
        return featureScope.findWarning();
    }

    /**
     * Stops the worker, ends the phases in work, and waits for the loops. A loop that ends because of the stop
     * writes back the record from before the stopped action, except when the result of the action is final. After
     * the timeout, the loops get an interrupt: an open of a live session in progress then closes its session.
     *
     * @return true when all loops ended in the timeout
     */
    public boolean shutDown(Duration timeout) {
        stopSignal.countDown();
        pollWait.stop();
        phaseStopper.refuseNewWork();
        stopPhasesInWork();
        executor.shutdown();
        try {
            return executor.awaitTermination(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            executor.shutdownNow();
            reportStopOnce();
        }
    }

    /** A worker that stops before its first poll writes no start line. */
    private void reportStartOnce() {
        synchronized (startAndStopLock) {
            if (startReported || isStopped()) {
                return;
            }
            startReported = true;
            events.writeWorkerStart(FactoryVersion.current(), configuration.repository().fullName());
        }
    }

    /**
     * The main thread and the shutdown hook can both stop the worker. Only the first stop writes the event, and only
     * after a start line. An issue thread that does not end in the timeout can still write a line after the stop line.
     */
    private void reportStopOnce() {
        synchronized (startAndStopLock) {
            if (!startReported || stopReported) {
                return;
            }
            stopReported = true;
            events.writeWorkerStop(FactoryVersion.current(), configuration.repository().fullName());
        }
    }

    public synchronized Set<Integer> issuesInWork() {
        return Set.copyOf(issuesInWork);
    }

    /** The issues in work, the open live sessions, and the other cards with a slot share the parallel limit. */
    public synchronized int countUsedSlots() {
        return findIssuesWithASlot().size();
    }

    /** The loops and the open live sessions. A stop of the factory waits for them, but not for a card at rest. */
    public synchronized int countRunningWork() {
        return findRunningWork().size();
    }

    /** An issue can be in work and have an open live session at the same time. It counts one time only. */
    private Set<Integer> findRunningWork() {
        Set<Integer> runningWork = new HashSet<>(issuesInWork);
        runningWork.addAll(liveSessionSlots.findIssues());
        return runningWork;
    }

    private Set<Integer> findIssuesWithASlot() {
        Set<Integer> issuesWithASlot = findRunningWork();
        issuesWithASlot.addAll(cardSlots.findIssues());
        return issuesWithASlot;
    }

    /**
     * A card that takes a new slot adds a card to the board, so it counts all the other cards with a slot. Any other
     * card has its slot on the board already, so it counts only the other running work.
     */
    private Set<Integer> findOtherIssuesWithASlot(IssueRecord record) {
        Set<Integer> otherIssuesWithASlot = cardSlots.takesANewSlot(record) ? findIssuesWithASlot()
                : findRunningWork();
        otherIssuesWithASlot.remove(record.issueNumber());
        return otherIssuesWithASlot;
    }

    /**
     * The poll reads only the open issues, so a closed issue has no card on the board. Its live session closes,
     * and it holds no slot, also when tmux does not close the session. The loop of an issue in work keeps its
     * session: a later poll closes it.
     *
     * @return the earlier live issues that are closed
     */
    private Set<Integer> closeTheSessionsOfClosedIssues(Set<Integer> earlierLiveIssues, Set<Integer> labeledNumbers) {
        Set<Integer> closedIssues = new HashSet<>();
        for (int issueNumber : earlierLiveIssues) {
            if (!labeledNumbers.contains(issueNumber) && !isInWork(issueNumber)
                    && liveRecordCheck.isSessionOpen(issueNumber) && isClosedOnGitHub(issueNumber)) {
                LOGGER.log(System.Logger.Level.INFO, "The issue #{0} is closed, so its live session closes.",
                        issueNumber);
                phaseStopper.closeLiveSession(issueNumber);
                closedIssues.add(issueNumber);
            }
        }
        return closedIssues;
    }

    /** After a failed read, the session stays open and keeps its slot until a later poll. */
    private boolean isClosedOnGitHub(int issueNumber) {
        try {
            return gitHub.isClosed(issueNumber);
        } catch (GitHubException exception) {
            logGitHubFailure("The read of the state of the issue #" + issueNumber, exception);
            return false;
        }
    }

    /** A session that ended frees its slot, also when the record still has its live state or a continue request. */
    private void rememberOpenLiveSession(IssueRecord record) {
        if (liveRecordCheck.hasOpenSession(record)) {
            liveSessionSlots.remember(record.issueNumber());
        }
    }

    /** The loop opens a session with a link. A live state without a link is a session that ended. */
    private void rememberOpenedLiveSession(IssueRecord record) {
        if (record.live().flatMap(LiveSession::link).isPresent()) {
            liveSessionSlots.remember(record.issueNumber());
        }
    }

    /**
     * An issue that left the queue holds a slot, also after a restart. So an issue back from its live session goes
     * first, then the other started issues, and the queued issues last. The order by issue number stays in each group.
     */
    private static List<IssueRecord> orderForTheSlots(List<IssueRecord> startable, Set<Integer> earlierLiveIssues) {
        return startable.stream()
                .sorted(Comparator.comparing((IssueRecord record) -> !earlierLiveIssues.contains(record.issueNumber()))
                        .thenComparing(Worker::isQueued))
                .toList();
    }

    private static boolean isQueued(IssueRecord record) {
        return StageNames.QUEUED.equals(record.stage());
    }

    private void ensureLabelsOnce() {
        if (labelsEnsured) {
            return;
        }
        gitHub.ensureLabel(FACTORY_LABEL, "1d76db", "The factory works on this issue.");
        gitHub.ensureLabel(APPROVE_LABEL, "0e8a16", "The owner approves the merge of the factory.");
        gitHub.ensureLabel(BLOCK_LABEL, "b60205", "The owner stops the factory on this issue.");
        gitHub.ensureLabel(EnterRequests.ENTER_LABEL, "fbca04", "The owner enters the session of the agent.");
        gitHub.ensureLabel(ContinueRequests.CONTINUE_LABEL, "c2e0c6",
                "The owner continues the issue and keeps the work.");
        gitHub.ensureLabel(StartAgainRequests.START_AGAIN_LABEL, "5319e7",
                "The owner starts a blocked issue again and discards the earlier work.");
        gitHub.ensureLabel(HUMAN_LABEL, "d4c5f9", "A person works on this issue. The factory does not.");
        labelsEnsured = true;
    }

    /**
     * An issue with the label human is for a person only, and an issue out of the scope is for another factory. The
     * factory does not see them. The read of the features comes second, so that their list is the newer list.
     */
    private List<Issue> readLabeledIssues() {
        List<Issue> labeledIssues = gitHub.openIssuesWithLabel(FACTORY_LABEL);
        rememberOpenFeatures(gitHub.openIssuesWithLabel(RequestLabels.FEATURE));
        reportIgnoredSubIssues(labeledIssues);
        return labeledIssues.stream()
                .filter(this::isForThisFactory)
                .sorted(Comparator.comparingInt(Issue::number))
                .toList();
    }

    /** The log gets a line only when the warning changes. */
    private void rememberOpenFeatures(List<Issue> openFeatures) {
        Optional<String> earlierWarning = featureScope.findWarning();
        featureScope.rememberOpenFeatures(openFeatures);
        featureScope.findWarning().filter(warning -> !earlierWarning.equals(Optional.of(warning)))
                .ifPresent(warning -> LOGGER.log(System.Logger.Level.WARNING, warning));
    }

    private void reportIgnoredSubIssues(List<Issue> labeledIssues) {
        List<Issue> issuesForAFactory = labeledIssues.stream().filter(issue -> !isForAHuman(issue)).toList();
        ignoredSubIssueNotices.findNewLines(issuesForAFactory)
                .forEach(line -> LOGGER.log(System.Logger.Level.INFO, line));
    }

    private static Set<Integer> numbersOf(List<Issue> issues) {
        return issues.stream().map(Issue::number).collect(Collectors.toSet());
    }

    /** Only the issues that the worker owns stay. The board then shows no card for the other issues. */
    private List<Issue> claimOwnedIssues(List<Issue> labeledIssues) {
        List<Issue> ownedIssues = new ArrayList<>();
        for (Issue issue : labeledIssues) {
            verifyEnoughRequestsRemain();
            checkOneIssue(issue, () -> claimIssue(issue)).ifPresent(ownedIssues::add);
        }
        return ownedIssues;
    }

    private Optional<Issue> claimIssue(Issue issue) {
        if (leavesNewIssuesWithoutAssignee() && isNewIssueWithoutAssignee(issue)) {
            cardSlots.forget(issue.number());
            reportMissingAssignee(issue.number());
            return Optional.empty();
        }
        unassignedIssueNotices.forget(issue.number());
        Ownership ownership = issueClaim.claim(issue);
        if (ownership == Ownership.OWNED) {
            forgetEarlierLoss(issue.number());
        } else {
            cardSlots.forget(issue.number());
        }
        if (ownership == Ownership.OWNED_BY_ANOTHER) {
            leaveIssueOfAnotherOwner(issue);
        }
        return Optional.of(issue).filter(claimed -> ownership == Ownership.OWNED);
    }

    /** The issue can come back to the factory. A later loss then needs a new release. */
    private void forgetEarlierLoss(int issueNumber) {
        lostIssues.forgetLoss(issueNumber);
        releasedIssues.forgetRelease(issueNumber);
    }

    /** Another factory, or a person, can then take the issue. */
    private boolean leavesNewIssuesWithoutAssignee() {
        return configuration.onlyAssignedIssues() || !collectsNewIssues();
    }

    /** A new issue has no record of this factory. The cards on the board do not depend on the collection. */
    private boolean collectsNewIssues() {
        return !factorySwitch.isStopRequested() && !collectionSwitch.isPaused();
    }

    /** Without the collection, an assignment does not start the work, so the worker writes no line. */
    private void reportMissingAssignee(int issueNumber) {
        if (collectsNewIssues() && unassignedIssueNotices.remember(issueNumber)) {
            LOGGER.log(System.Logger.Level.INFO, "The issue #{0} has the label factory but no assignee."
                    + " Assign it to {1} to start the work.", String.valueOf(issueNumber), workerLogin);
        }
    }

    /** An issue is not new when the factory works on it, or has a status comment on it. */
    private boolean isNewIssueWithoutAssignee(Issue issue) {
        return issue.assignees().isEmpty() && !isInWork(issue.number())
                && !StatusComment.hasStatusComment(gitHub.comments(issue.number()), workerLogin);
    }

    /**
     * A running action ends normally, and the loop then releases the issue. A block in progress goes first: a later
     * poll releases the issue. An issue that this run released costs no request.
     */
    private void leaveIssueOfAnotherOwner(Issue issue) {
        lostIssues.rememberLoss(issue.number());
        synchronized (this) {
            if (issuesInWork.contains(issue.number())) {
                issuesOfAnotherOwner.add(issue.number());
                return;
            }
            if (blockedIssues.contains(issue.number()) || releasedIssues.isReleased(issue.number())
                    || !releasesInProgress.add(issue.number())) {
                return;
            }
        }
        writeRelease(issue.number());
    }

    /**
     * An issue that the worker owned before this poll can hold a slot that the worker does not know. An issue in
     * the second check can get a new slot before its check fails, so each failure there counts.
     */
    private void rememberFailedCheck(Issue issue) {
        boolean wasOwnedBeforeThePoll = issue.assignees().stream()
                .anyMatch(assignee -> assignee.equalsIgnoreCase(workerLogin));
        if (wasOwnedBeforeThePoll || pollSlotChecks.areAllCardsChecked()) {
            pollSlotChecks.rememberFailedCheck();
        }
    }

    private Optional<IssueRecord> checkIssue(Issue issue) {
        return checkOneIssue(issue, () -> findStartableRecord(issue, () -> gitHub.comments(issue.number())));
    }

    /** The first check of the issue did no change, so its comments are still the current comments. */
    private Optional<IssueRecord> checkDeferredIssue(PollSlotChecks.DeferredCheck deferredCheck) {
        Issue issue = deferredCheck.issue();
        return checkOneIssue(issue, () -> findStartableRecord(issue, deferredCheck::comments));
    }

    /** A failure keeps the issue out of work for this poll only. The next issue still gets its check. */
    private <T> Optional<T> checkOneIssue(Issue issue, Supplier<Optional<T>> check) {
        try {
            return check.get();
        } catch (GitHubRateLimitException exception) {
            throw exception;
        } catch (GitHubException exception) {
            rememberFailedCheck(issue);
            logGitHubFailure("The check of the issue #" + issue.number(), exception);
            return Optional.empty();
        } catch (RuntimeException exception) {
            rememberFailedCheck(issue);
            LOGGER.log(System.Logger.Level.ERROR, "The check of the issue #" + issue.number() + " failed.",
                    exception);
            return Optional.empty();
        }
    }

    /**
     * The factory does not check who added a request label, so each request label counts.
     *
     * @param readComments gives the comments of the issue, from GitHub or from the first check of the poll
     */
    private Optional<IssueRecord> findStartableRecord(Issue issue, Supplier<List<IssueComment>> readComments) {
        int issueNumber = issue.number();
        if (isBlockInProgress(issueNumber) || isReleaseInProgress(issueNumber)) {
            return Optional.empty();
        }
        showAcceptedRequests(issue);
        if (issue.labels().contains(BLOCK_LABEL)) {
            requestBlock(issueNumber);
            return Optional.empty();
        }
        if (isInWork(issueNumber)) {
            continueRequests.refuseIfRequested(issue);
            if (EnterRequests.isRequested(issue)) {
                stopTheActionForTheEnter(issueNumber);
            }
            return Optional.empty();
        }
        List<IssueComment> comments = readComments.get();
        if (StatusComment.hasBrokenRecord(comments, workerLogin)) {
            continueRequests.refuseIfRequested(issue);
            blockBrokenRecord(issue);
            return Optional.empty();
        }
        Optional<IssueRecord> ownRecord = StatusComment.findRecord(comments, workerLogin);
        Optional<IssueRecord> newerRecordOfAnotherOwner = earlierOwnerRecord.findNewerThanOwnRecord(issueNumber,
                comments);
        IssueRecord record;
        if (isTakeOverNeeded(ownRecord, newerRecordOfAnotherOwner)) {
            if (!pollSlotChecks.areAllCardsChecked()) {
                return deferToTheEndOfTheChecks(issue, comments);
            }
            Optional<IssueRecord> takenOver = takeOver(issue, newerRecordOfAnotherOwner.or(() -> ownRecord));
            if (takenOver.isEmpty()) {
                return Optional.empty();
            }
            record = takenOver.get();
        } else if (ownRecord.isEmpty()) {
            return collectNewIssue(issue);
        } else {
            record = ownRecord.get();
        }
        if (needsAllTheSlots(issue, record) && !pollSlotChecks.areAllCardsChecked()) {
            return deferToTheEndOfTheChecks(issue, comments);
        }
        if (losesToAnotherLabel(issue)) {
            continueRequests.refuseIfRequested(issue);
        }
        IssueRecord afterStartAgain = StartAgainRequests.isRequested(issue)
                ? startAgainRequests.startAgain(issue, record) : record;
        Optional<IssueRecord> recordOfAnotherTarget = otherTargetBlock.blockIfNeeded(issue, afterStartAgain);
        if (recordOfAnotherTarget.isPresent()) {
            cardSlots.forget(issueNumber);
            board.recordIssue(issue, recordOfAnotherTarget.get());
            if (OtherTargetBlock.hasTheNoteOfTheBlock(recordOfAnotherTarget.get())) {
                enterRequests.refuseIfRequested(issue);
                continueRequests.refuseIfRequested(issue);
            }
            return Optional.empty();
        }
        boolean entersNow = EnterRequests.isRequested(issue)
                && (!mayOpenANewSession(afterStartAgain) || mayTakeANewSlot(issueNumber));
        boolean waitsForTheEnter = EnterRequests.isRequested(issue) && !entersNow;
        IssueRecord current = entersNow ? enterRequests.enter(afterStartAgain) : afterStartAgain;
        boolean labelContinueWaits = answerTheLabelContinue(issue, current);
        current = liveRecordCheck.forgetEndedSession(issue, current);
        rememberOpenLiveSession(current);
        cardSlots.remember(current);
        Optional<IssueRecord> startable = Optional.of(current)
                .filter(found -> !waitsForTheEnter && workflow.isStartable(issue, found));
        board.recordIssue(issue, labelContinueWaits ? noteTheWaitOfTheContinue(current)
                : startable.map(this::addTheWaitOfTheContinue).orElse(current));
        return startable;
    }

    /** The label that loses goes away first: after a failure, it must not win at the next poll. */
    private static boolean losesToAnotherLabel(Issue issue) {
        return EnterRequests.isRequested(issue) || StartAgainRequests.isRequested(issue);
    }

    /**
     * Accepts or removes the label factory:continue, when no other request label wins.
     *
     * @return true when the label stays, because the factory stops or no slot is free
     */
    private boolean answerTheLabelContinue(Issue issue, IssueRecord record) {
        if (!ContinueRequests.isRequested(issue) || losesToAnotherLabel(issue)) {
            return false;
        }
        if (!ContinueCheck.waitsForContinue(record)) {
            continueRequests.refuseIfRequested(issue);
            return false;
        }
        if (factorySwitch.isStopRequested() || !mayContinueNow(record)) {
            return true;
        }
        continueRequests.accept(issue);
        pollSlotChecks.rememberContinue(issue.number());
        return false;
    }

    /** Fail closed: after a failed check, the worker does not know all the slots. */
    private boolean mayContinueNow(IssueRecord record) {
        boolean slotsAreUnknown = cardSlots.takesANewSlot(record) && pollSlotChecks.hasAFailedCheck();
        return !slotsAreUnknown && hasAFreeSlotFor(record);
    }

    private IssueRecord addTheWaitOfTheContinue(IssueRecord record) {
        return liveRecordCheck.isContinueRequested(record) ? noteTheWaitOfTheContinue(record) : record;
    }

    /** A continue waits while the factory stops or without a free slot. The card tells the owner why. */
    private IssueRecord noteTheWaitOfTheContinue(IssueRecord record) {
        if (factorySwitch.isStopRequested()) {
            return record.withNote(CONTINUE_AFTER_START_NOTE);
        }
        if (!hasAFreeSlotFor(record)) {
            return record.withNote(CONTINUE_WAITS_NOTE);
        }
        return record;
    }

    /** An enter or a continue of a card without a slot needs a free slot, so the worker must know all the slots. */
    private boolean needsAllTheSlots(Issue issue, IssueRecord record) {
        boolean entersWithANewSlot = EnterRequests.isRequested(issue) && mayOpenANewSession(record);
        boolean continuesWithANewSlot = ContinueRequests.isRequested(issue) && cardSlots.takesANewSlot(record);
        return entersWithANewSlot || continuesWithANewSlot;
    }

    /** The deferral comes before any change, so the second check of the issue does each change one time only. */
    private Optional<IssueRecord> deferToTheEndOfTheChecks(Issue issue, List<IssueComment> comments) {
        pollSlotChecks.deferToTheEndOfTheChecks(issue, comments);
        return Optional.empty();
    }

    /**
     * Tells if an enter can open a new session on a card without a slot, for example a blocked card. Such an enter
     * waits for a free slot: the label stays, the card does not start, and a later poll enters. A card without an
     * agent session opens no session.
     */
    private boolean mayOpenANewSession(IssueRecord record) {
        return record.agentSessionStarted() && cardSlots.takesANewSlot(record);
    }

    /** Fail closed: after a failed check, the worker does not know all the slots, so no card takes a new slot. */
    private boolean mayTakeANewSlot(int issueNumber) {
        return !pollSlotChecks.hasAFailedCheck() && hasAFreeSlotForANewCard(issueNumber);
    }

    private synchronized boolean hasAFreeSlotForANewCard(int issueNumber) {
        Set<Integer> otherIssuesWithASlot = findIssuesWithASlot();
        otherIssuesWithASlot.remove(issueNumber);
        return isBelowTheLimit(otherIssuesWithASlot);
    }

    private boolean isBelowTheLimit(Set<Integer> otherIssuesWithASlot) {
        return otherIssuesWithASlot.size() < configuration.limits().parallelIssues();
    }

    /**
     * A newer record of another owner makes the own record out of date. Without an own record, the issue is new, so
     * a factory that does not collect new issues leaves it untouched.
     */
    private boolean isTakeOverNeeded(Optional<IssueRecord> ownRecord,
                                     Optional<IssueRecord> newerRecordOfAnotherOwner) {
        if (newerRecordOfAnotherOwner.isEmpty()) {
            return isReleased(ownRecord);
        }
        return ownRecord.isPresent() || collectsNewIssues();
    }

    /** The own record of a factory that stopped earlier is out of date, so the factory continues as a new owner. */
    private static boolean isReleased(Optional<IssueRecord> ownRecord) {
        return ownRecord.flatMap(IssueRecord::handOver).filter(handOver -> handOver == HandOver.RELEASED).isPresent();
    }

    /**
     * Fail closed: without a definition version that loads, the worker does not take over the issue. A takeover
     * that gives the card a slot, for example a wait for the approval, waits for a free slot. The next poll tries
     * again.
     */
    private Optional<IssueRecord> takeOver(Issue issue, Optional<IssueRecord> earlierRecord) {
        Optional<IssueRecord> queued = createQueuedRecord(issue.number());
        if (queued.isEmpty()) {
            return Optional.empty();
        }
        Optional<IssueRecord> stillWaiting = findTheTakeOverThatStillWaits(queued.get(), earlierRecord);
        if (stillWaiting.isPresent()) {
            showTheTakeOverThatWaits(issue, stillWaiting.get());
            return Optional.empty();
        }
        IssueRecord prepared = ownershipTakeover.prepare(issue, queued.get(), earlierRecord);
        if (cardSlots.holdsASlot(prepared) && !mayTakeANewSlot(issue.number())) {
            waitingTakeOvers.remember(queued.get(), earlierRecord, prepared);
            showTheTakeOverThatWaits(issue, prepared);
            return Optional.empty();
        }
        waitingTakeOvers.forget(issue.number());
        return Optional.of(ownershipTakeover.publish(issue, prepared));
    }

    /**
     * Without a free slot, a takeover that waits reuses its prepared record, so it sends no GitHub request. After
     * the last reuse, the takeover prepares a new record.
     */
    private Optional<IssueRecord> findTheTakeOverThatStillWaits(IssueRecord queued,
                                                                Optional<IssueRecord> earlierRecord) {
        if (mayTakeANewSlot(queued.issueNumber())) {
            return Optional.empty();
        }
        return waitingTakeOvers.reusePreparedRecord(queued, earlierRecord);
    }

    /** The board shows the card with a note. GitHub gets no record of the worker before the takeover. */
    private void showTheTakeOverThatWaits(Issue issue, IssueRecord prepared) {
        board.recordIssue(issue, prepared.withNote(TAKE_OVER_WAITS_NOTE));
    }

    /** The card shows the waiting state of a request label also when the label comes from the GitHub app. */
    private void showAcceptedRequests(Issue issue) {
        boolean hasNewRequest = false;
        for (String label : List.of(APPROVE_LABEL, BLOCK_LABEL, EnterRequests.ENTER_LABEL,
                ContinueRequests.CONTINUE_LABEL, StartAgainRequests.START_AGAIN_LABEL)) {
            if (issue.labels().contains(label)) {
                hasNewRequest |= pageRequests.rememberAcceptedRequest(issue.number(), label);
            }
        }
        if (hasNewRequest) {
            board.recordRequestChange();
        }
    }

    /**
     * The live conversation resumes the session of the agent, so the agent ends first. Each poll with the label
     * stops again: an action that started just after the last stop still ends.
     */
    private void stopTheActionForTheEnter(int issueNumber) {
        rememberEnterRequest(issueNumber);
        phaseStopper.stopRunningWork(issueNumber);
    }

    /** A loop that ended already gets no request: the label stays, and the next poll enters at once. */
    private synchronized void rememberEnterRequest(int issueNumber) {
        if (issuesInWork.contains(issueNumber)) {
            enterRequestedIssues.add(issueNumber);
        }
    }

    /** A takeover that waited for a slot has a card already. Without the collection, this card goes away. */
    private Optional<IssueRecord> collectNewIssue(Issue issue) {
        if (collectsNewIssues()) {
            return takeIntoQueue(issue);
        }
        board.forgetIssue(issue.number());
        return Optional.empty();
    }

    /**
     * Fail closed: without a definition version that loads, the worker takes no new issue. The versions log the
     * reason once for each commit, so the intake only waits.
     */
    private Optional<IssueRecord> takeIntoQueue(Issue issue) {
        return createQueuedRecord(issue.number())
                .map(queued -> publishFirstRecord(issue, queued.withIssueTextHash(IssueText.computeHash(issue))));
    }

    /**
     * The new status comment becomes the newest record, so the broken record never counts again. Fail closed:
     * without a current version, the worker does nothing.
     */
    private void blockBrokenRecord(Issue issue) {
        createQueuedRecord(issue.number()).ifPresent(queued ->
                publishFirstRecord(issue, onAnyStateMoves.moveToBlockTarget(queued, BROKEN_RECORD_NOTE)));
    }

    /** A new record in the start state of the current version. Empty without a current version. */
    private Optional<IssueRecord> createQueuedRecord(int issueNumber) {
        Optional<DefinitionVersion> version = definitions.current();
        return version.map(current -> IssueRecord.queued(issueNumber, current.definition().workflow().start())
                .withDefinitionVersion(current.identifier())
                .withFeature(configuration.feature()));
    }

    /** There is no record before the first record, so the publisher always writes it. */
    private IssueRecord publishFirstRecord(Issue issue, IssueRecord record) {
        return statusPublisher.publish(issue, null, record);
    }

    private void startIssue(IssueRecord record) {
        int issueNumber = record.issueNumber();
        if (!reserveSlot(record)) {
            return;
        }
        IssueRecord start;
        try {
            start = restartPreparation.prepare(record);
        } catch (GitHubException exception) {
            logGitHubFailure("The restart of the issue #" + issueNumber, exception);
            releaseIssue(record, Optional.empty());
            return;
        }
        try {
            executor.submit(() -> runIssue(start));
        } catch (RejectedExecutionException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The executor refuses the issue #{0}.", issueNumber);
            releaseIssue(start, Optional.empty());
        }
    }

    private synchronized boolean reserveSlot(IssueRecord record) {
        Optional<String> refusal = findSlotRefusal(record);
        if (refusal.isEmpty()) {
            startRefusals.forget(record.issueNumber());
        }
        refusal.ifPresent(reason -> logChangedRefusal(record.issueNumber(), reason));
        return refusal.isEmpty() && issuesInWork.add(record.issueNumber());
    }

    /** A queued issue gets the same refusal at each poll. The log gets a line only when the reason changes. */
    private void logChangedRefusal(int issueNumber, String reason) {
        if (startRefusals.rememberReason(issueNumber, reason)) {
            LOGGER.log(System.Logger.Level.INFO, "The issue #{0} does not start: {1}", issueNumber, reason);
        }
    }

    private synchronized Optional<String> findSlotRefusal(IssueRecord record) {
        int issueNumber = record.issueNumber();
        if (isStopped()) {
            return Optional.of("the worker stops.");
        }
        if (blockedIssues.contains(issueNumber)) {
            return Optional.of("a block of the issue is in progress.");
        }
        if (releasesInProgress.contains(issueNumber)) {
            return Optional.of("a release of the issue is in progress.");
        }
        if (issuesInWork.contains(issueNumber)) {
            return Optional.of("the issue is in work already.");
        }
        Set<Integer> otherIssuesWithASlot = findOtherIssuesWithASlot(record);
        if (!isBelowTheLimit(otherIssuesWithASlot)) {
            return Optional.of("no free slot of parallel-issues. The issues " + new TreeSet<>(otherIssuesWithASlot)
                    + " hold the " + configuration.limits().parallelIssues() + " slots.");
        }
        return Optional.empty();
    }

    private synchronized boolean hasAFreeSlotFor(IssueRecord record) {
        Set<Integer> otherIssuesWithASlot = findOtherIssuesWithASlot(record);
        otherIssuesWithASlot.addAll(pollSlotChecks.continuedIssues());
        otherIssuesWithASlot.remove(record.issueNumber());
        return isBelowTheLimit(otherIssuesWithASlot);
    }

    private synchronized boolean isInWork(int issueNumber) {
        return issuesInWork.contains(issueNumber);
    }

    private synchronized boolean isBlockInProgress(int issueNumber) {
        return blockedIssues.contains(issueNumber);
    }

    private synchronized boolean isReleaseInProgress(int issueNumber) {
        return releasesInProgress.contains(issueNumber);
    }

    /**
     * Keeps the result of an action only when no block and no stop came during the action, or when it is final. A
     * request of factory:enter stops the current action: an action that did not end loses its result and its
     * entry, and the loop enters on the record that it kept. A stop of the factory interrupts no action: the loop
     * ends after the action and the publish of its record.
     */
    private void runIssue(IssueRecord start) {
        int issueNumber = start.issueNumber();
        IssueRecord kept = start;
        Optional<IssueRecord> interruptedResult = Optional.empty();
        try {
            while (mayContinue(issueNumber) && !isEnterRequested(issueNumber) && !factorySwitch.isStopRequested()) {
                Issue issue = gitHub.issue(issueNumber);
                if (!isForThisFactory(issue) || !isOwnedBeforeTheAction(issue)) {
                    break;
                }
                IssueRecord next = workflow.advance(kept);
                if (!mayContinue(issueNumber) && !FinalActionResult.isFinal(kept, next)) {
                    interruptedResult = Optional.of(next);
                    break;
                }
                if (isStoppedForTheEnter(issueNumber, kept, next)) {
                    interruptedResult = Optional.of(next);
                    break;
                }
                if (next.equals(kept)) {
                    break;
                }
                kept = next;
                withdrawBlockOfAMergedIssue(issueNumber, kept);
                if (IssueWorkflow.isAtRest(kept)) {
                    break;
                }
            }
            if (mayContinue(issueNumber) && isEnterRequested(issueNumber)) {
                kept = enterRequests.enter(RecordFacts.keep(kept, interruptedResult));
                interruptedResult = Optional.empty();
            }
        } catch (CredentialMismatchException exception) {
            stopOnCredentialMismatch(issueNumber, exception);
        } catch (OwnershipLostException exception) {
            rememberIssueOfAnotherOwner(issueNumber);
        } catch (GitHubException exception) {
            logGitHubFailure("The action of the issue #" + issueNumber, exception);
        } catch (RuntimeException exception) {
            blockOnFailure(kept, exception);
        } catch (Error error) {
            LOGGER.log(System.Logger.Level.ERROR, "The loop of the issue #" + issueNumber + " ends.", error);
            throw error;
        } finally {
            releaseIssue(kept, interruptedResult);
        }
    }

    private synchronized boolean mayContinue(int issueNumber) {
        return !isStopped() && !blockedIssues.contains(issueNumber) && !issuesOfAnotherOwner.contains(issueNumber);
    }

    private boolean isForThisFactory(Issue issue) {
        return !isForAHuman(issue) && featureScope.contains(issue);
    }

    private static boolean isForAHuman(Issue issue) {
        return issue.labels().contains(HUMAN_LABEL);
    }

    /** The assignee can change between two polls, so each action checks the owner first. */
    private boolean isOwnedBeforeTheAction(Issue issue) {
        Ownership ownership = issueClaim.claim(issue);
        if (ownership == Ownership.OWNED) {
            forgetEarlierLoss(issue.number());
        } else if (ownership == Ownership.OWNED_BY_ANOTHER) {
            rememberIssueOfAnotherOwner(issue.number());
        }
        return ownership == Ownership.OWNED;
    }

    /** The guard refused a change on GitHub. This is not a failure, so the issue gets no block. */
    private synchronized void rememberIssueOfAnotherOwner(int issueNumber) {
        lostIssues.rememberLoss(issueNumber);
        issuesOfAnotherOwner.add(issueNumber);
    }

    private synchronized boolean isEnterRequested(int issueNumber) {
        return enterRequestedIssues.contains(issueNumber);
    }

    /** An action that ended moves the issue: only an action that did not end stays in its state. */
    private boolean isStoppedForTheEnter(int issueNumber, IssueRecord kept, IssueRecord next) {
        return isEnterRequested(issueNumber) && next.state().equals(kept.state())
                && !FinalActionResult.isFinal(kept, next);
    }

    /**
     * A record in the finish state is final: a merged change cannot be blocked, so the block request goes away and
     * the issue continues to the end of the finish action. The caller keeps the record before this call, so a
     * GitHub failure here cannot lose it.
     */
    private void withdrawBlockOfAMergedIssue(int issueNumber, IssueRecord kept) {
        if (!isInTheFinishState(kept) || !isBlockInProgress(issueNumber)) {
            return;
        }
        gitHub.removeLabel(issueNumber, BLOCK_LABEL);
        synchronized (this) {
            blockedIssues.remove(issueNumber);
        }
        phaseStopper.releaseBlock(issueNumber);
    }

    /** Exactly one of requestBlock and releaseIssue sees the other, so the block is written once. */
    private void requestBlock(int issueNumber) {
        boolean isRunning;
        synchronized (this) {
            if (!blockedIssues.add(issueNumber)) {
                return;
            }
            cardSlots.forget(issueNumber);
            isRunning = issuesInWork.contains(issueNumber);
        }
        if (isRunning) {
            phaseStopper.stopIssueInWork(issueNumber);
        } else {
            phaseStopper.stopIssue(issueNumber);
            finishBlock(issueNumber, Optional.empty(), Optional.empty());
        }
    }

    /** A stopping factory shows "Stopped" at once when its last issue ends. */
    private void releaseIssue(IssueRecord kept, Optional<IssueRecord> interruptedResult) {
        boolean isBlocked;
        boolean isOwnedByAnother;
        synchronized (this) {
            issuesInWork.remove(kept.issueNumber());
            enterRequestedIssues.remove(kept.issueNumber());
            isBlocked = blockedIssues.contains(kept.issueNumber());
            isOwnedByAnother = issuesOfAnotherOwner.remove(kept.issueNumber()) && !isBlocked;
            if (!isBlocked) {
                // A session that the loop opened holds the slot of the loop at once, before the next poll.
                rememberOpenedLiveSession(kept);
            }
            if (!isBlocked && !isOwnedByAnother) {
                // A card that waits for you holds the slot of the loop at once, before the next poll.
                cardSlots.remember(kept);
            }
            if (isOwnedByAnother) {
                // The poll sees no gap between the end of the work and the start of the release.
                releasesInProgress.add(kept.issueNumber());
            }
        }
        if (factorySwitch.isStopRequested()) {
            board.recordRequestChange();
        }
        if (isBlocked) {
            // A block during the enter of the loop came before the session was open.
            phaseStopper.closeLiveSession(kept.issueNumber());
            finishBlock(kept.issueNumber(), Optional.of(kept), interruptedResult);
        } else if (isOwnedByAnother) {
            writeRelease(kept.issueNumber());
        } else if (interruptedResult.isPresent()) {
            restoreKeptRecord(kept, interruptedResult.get());
        }
    }

    /**
     * Moves the record to the block target. The record of a loop is the last record that the loop kept; without a
     * loop, the record on GitHub is the last result. The block closed the live session, so the record drops it.
     * An older continue request goes away, so only a new request of the owner continues the issue.
     * Without a record and without a current version, the label stays for the next poll.
     */
    private void finishBlock(int issueNumber, Optional<IssueRecord> keptByLoop,
                             Optional<IssueRecord> interruptedResult) {
        try {
            Optional<IssueRecord> onGitHub = readRecord(issueNumber);
            if (onGitHub.filter(Worker::isInTheFinishState).isPresent()) {
                noteBlockWithoutEffect(onGitHub.get(), onGitHub);
                return;
            }
            Optional<IssueRecord> laterRecord = interruptedResult.or(() -> onGitHub);
            Optional<IssueRecord> base = keptByLoop.map(kept -> RecordFacts.keep(kept, laterRecord))
                    .or(() -> onGitHub).or(() -> createQueuedRecord(issueNumber));
            if (base.isEmpty()) {
                return;
            }
            if (isMergedOnGitHub(base.get())) {
                noteBlockWithoutEffect(moveToFinishState(base.get()), onGitHub);
                return;
            }
            postLiveDecisions(base.get());
            IssueRecord blocked = onAnyStateMoves.moveToBlockTarget(base.get(), OWNER_BLOCK_NOTE).withoutLive();
            Issue issue = gitHub.issue(issueNumber);
            statusPublisher.publish(issue, onGitHub.orElse(null), blocked);
            liveSessions.clearContinueRequest(issueNumber);
            continueRequests.refuseIfRequested(issue);
            gitHub.removeLabel(issueNumber, BLOCK_LABEL);
        } catch (GitHubException exception) {
            logGitHubFailure("The block of the issue #" + issueNumber, exception);
        } finally {
            synchronized (this) {
                blockedIssues.remove(issueNumber);
            }
            phaseStopper.releaseBlock(issueNumber);
        }
    }

    /**
     * A record in the finish state is final. The block only gets a note, and its label goes away. A record in the
     * finish state that still has the label factory runs its finish action at the next poll.
     */
    private void noteBlockWithoutEffect(IssueRecord done, Optional<IssueRecord> onGitHub) {
        int issueNumber = done.issueNumber();
        statusPublisher.publish(gitHub.issue(issueNumber), onGitHub.orElse(null), done.withNote(DONE_BLOCK_NOTE));
        gitHub.removeLabel(issueNumber, BLOCK_LABEL);
    }

    private IssueRecord moveToFinishState(IssueRecord record) {
        WorkflowDefinition workflow = definitions.definitionOf(record).workflow();
        return workerMove.moveTo(workflow, record, workflow.finishState());
    }

    private StateDefinition finishStateOf(IssueRecord record) {
        return definitions.definitionOf(record).workflow().finishState();
    }

    /** The record can miss the finish state when the publish after the merge failed. GitHub knows the truth. */
    private boolean isMergedOnGitHub(IssueRecord record) {
        return isInTheFinishState(record) || record.pullRequestNumber().map(gitHub::isMerged).orElse(false);
    }

    private static boolean isInTheFinishState(IssueRecord record) {
        return record.action().equals(Optional.of(ActionType.FINISH));
    }

    /**
     * The caller marks the release in progress first, so the loop and the poll write one release for one change
     * of owner. The release writes over the record on GitHub, so an interrupted result needs no restore.
     */
    private void writeRelease(int issueNumber) {
        try {
            ownershipRelease.release(issueNumber);
            releasedIssues.rememberRelease(issueNumber);
        } catch (GitHubException exception) {
            logGitHubFailure("The release of the issue #" + issueNumber, exception);
        } finally {
            synchronized (this) {
                releasesInProgress.remove(issueNumber);
            }
        }
    }

    /** The stop came during an action, so the record from before the action goes back to GitHub. */
    private void restoreKeptRecord(IssueRecord kept, IssueRecord interruptedResult) {
        int issueNumber = kept.issueNumber();
        try {
            IssueRecord restored = RecordFacts.keep(kept, Optional.of(interruptedResult));
            statusPublisher.publish(gitHub.issue(issueNumber), interruptedResult, restored);
        } catch (GitHubException exception) {
            logGitHubFailure("The restore of the issue #" + issueNumber, exception);
        }
    }

    /**
     * Fail closed: the issue moves to the block target with the cause, and the worker keeps running. An older
     * continue request goes away, so only a new request of the owner continues the issue. A merged issue goes to
     * the finish state with a note; the label factory stays on it, so the next poll runs the finish action again.
     */
    private void blockOnFailure(IssueRecord kept, RuntimeException exception) {
        int issueNumber = kept.issueNumber();
        LOGGER.log(System.Logger.Level.ERROR, "The issue #" + issueNumber + " failed.", exception);
        String note = "An unexpected failure stopped the issue: " + exception.getClass().getName()
                + ": " + exception.getMessage();
        try {
            Optional<IssueRecord> onGitHub = readRecord(issueNumber);
            IssueRecord base = onGitHub.orElse(kept);
            if (isMergedOnGitHub(base)) {
                IssueRecord noted = MergedIssue.noteFailureAfterTheMerge(base, finishStateOf(base), exception);
                statusPublisher.publish(gitHub.issue(issueNumber), onGitHub.orElse(null), noted);
                return;
            }
            IssueRecord blocked = onAnyStateMoves.moveToBlockTarget(closeTheLiveSession(base), note);
            statusPublisher.publish(gitHub.issue(issueNumber), onGitHub.orElse(null), blocked);
            liveSessions.clearContinueRequest(issueNumber);
        } catch (GitHubException publishException) {
            logGitHubFailure("The block of the issue #" + issueNumber, publishException);
        }
    }

    /** The block target has no conversation: the record must never know less than tmux. */
    private IssueRecord closeTheLiveSession(IssueRecord record) {
        if (record.live().isEmpty()) {
            return record;
        }
        phaseStopper.closeLiveSession(record.issueNumber());
        postLiveDecisions(record);
        return record.withoutLive();
    }

    /** A block also ends a conversation, so the decisions of the owner go to the issue. */
    private void postLiveDecisions(IssueRecord record) {
        if (record.live().isPresent()) {
            liveDecisions.post(record.issueNumber(), layout.worktree(record.issueNumber()));
        }
    }

    /** Fail closed: the worker stops and ends the phases that run. */
    private void stopOnCredentialMismatch(int issueNumber, CredentialMismatchException exception) {
        LOGGER.log(System.Logger.Level.ERROR, "The issue #{0} found a credential mismatch: {1}", issueNumber,
                exception.getMessage());
        credentialMismatchFound = true;
        stopSignal.countDown();
        pollWait.stop();
        phaseStopper.refuseNewWork();
        stopPhasesInWork();
    }

    /** A stop of the worker never closes a live session. */
    private void stopPhasesInWork() {
        issuesInWork().forEach(phaseStopper::stopRunningWork);
    }

    private Optional<IssueRecord> readRecord(int issueNumber) {
        return StatusComment.findRecord(gitHub.comments(issueNumber), workerLogin);
    }

    /**
     * The message of a GitHubException never holds the token. The rate limit is not a failure of the action:
     * the action runs again after the reset.
     */
    private void logGitHubFailure(String work, GitHubException exception) {
        if (exception instanceof GitHubRateLimitException rateLimit) {
            rateLimitWait.waitUntil(rateLimit.resetTime());
            return;
        }
        LOGGER.log(System.Logger.Level.WARNING, "{0} failed: {1}", work, exception.getMessage());
    }
}
