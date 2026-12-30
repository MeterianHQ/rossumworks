package com.meterian.factory.worker;

import static com.meterian.factory.testing.TemporaryRepository.commitFile;
import static com.meterian.factory.testing.DefinitionCommits.builtInWithBuild;
import static com.meterian.factory.testing.DefinitionCommits.commitDefinition;
import static com.meterian.factory.testing.DefinitionCommits.mainFileFor;
import static com.meterian.factory.testing.DefinitionFolders.writeDefinitionFolder;
import static com.meterian.factory.testing.TemporaryRepository.createBare;
import static com.meterian.factory.testing.TemporaryRepository.createClone;
import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.meterian.factory.agent.LiveFiles;
import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.agent.UnavailableLiveSessions;
import com.meterian.factory.board.BoardState;
import com.meterian.factory.board.BoardUpdates;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.board.CollectionSwitch;
import com.meterian.factory.board.FactorySwitch;
import com.meterian.factory.build.BuildRunner;
import com.meterian.factory.configuration.ClaudeSettings;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.configuration.WorkerLimits;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.SameUserLiveFolder;
import com.meterian.factory.git.Gatekeeper;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.ProcessGit;
import com.meterian.factory.definition.DefinitionCopies;
import com.meterian.factory.definition.DefinitionSource;
import com.meterian.factory.definition.DefinitionVersion;
import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.definition.FolderDefinitionVersions;
import com.meterian.factory.definition.FolderHash;
import com.meterian.factory.definition.GitDefinitionVersions;
import com.meterian.factory.definition.LocalVersion;
import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.Issue;
import com.meterian.factory.github.IssueComment;
import com.meterian.factory.github.PullRequest;
import com.meterian.factory.ownership.GitHubOwnershipGuard;
import com.meterian.factory.ownership.LostIssues;
import com.meterian.factory.ownership.OwnershipGuard;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.state.HandOver;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.LivePlace;
import com.meterian.factory.state.LiveSession;
import com.meterian.factory.state.StatusComment;
import com.meterian.factory.state.Verdict;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.testing.CollectedEvents;
import com.meterian.factory.testing.FakeAgentRunner;
import com.meterian.factory.testing.FakeGitHubClient;
import com.meterian.factory.testing.FakeLiveSessions;
import com.meterian.factory.testing.MutableClock;
import com.meterian.factory.testing.RecordStates;
import com.meterian.factory.testing.RecordingEnvironment;
import com.meterian.factory.usage.ContextTracker;
import com.meterian.factory.usage.UsageTracker;
import com.meterian.factory.workflow.IssueText;
import com.meterian.factory.workflow.IssueWorkflow;
import com.meterian.factory.workflow.LiveFileCollector;
import com.meterian.factory.workflow.PageRequests;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkerTest {

    private static final int ISSUE = 7;
    private static final int OTHER_ISSUE = 8;
    private static final String WORKER_LOGIN = "factory-bot";
    private static final String ALICE = "alice";
    private static final String STOP_COMMENT_START = "The factory of `factory-bot` stops work on this issue";
    private static final String FACTORY_LABEL = "factory";
    private static final String BLOCK_LABEL = "factory:block";
    private static final String APPROVE_LABEL = "factory:approve";
    private static final String ENTER_LABEL = "factory:enter";
    private static final String START_AGAIN_LABEL = "factory:start-again";
    private static final String CONTINUE_LABEL = "factory:continue";
    private static final String ENDED_NOTE = "The live conversation ended without /factory:continue."
            + " Add the label factory:enter to open a new one.";
    private static final String DONE_BLOCK_NOTE = "The issue is already done; the block has no effect.";
    private static final String MERGED_NOTE = "The pull request is merged.";
    private static final String FINISH_FAILURE_NOTE =
            "An action after the merge failed: java.lang.IllegalStateException. The change is merged.";
    private static final String BROKEN_RECORD_NOTE =
            "The status record of the factory is broken. The factory does not work on this issue.";
    private static final String BROKEN_STATUS_COMMENT =
            "**Factory status:** Queued\n\n<!-- factory-record\n{broken\n-->";
    private static final String NO_CURRENT_VERSION_NOTE =
            "Start again has no effect: no version of .factory on the default branch loads.";
    private static final Duration TIME_BOUND = Duration.ofSeconds(30);
    private static final Map<String, Integer> LIMITS = Map.of("implement", 3, "review", 10);
    /** A static reference: the logging framework keeps only a weak reference to a logger. */
    private static final Logger WORKER_LOGGER = Logger.getLogger(Worker.class.getName());

    @TempDir
    Path temporaryDirectory;

    private FactorySwitch factorySwitch;
    private CollectionSwitch collectionSwitch;

    private final PageRequests pageRequests = new PageRequests(Clock.systemUTC());
    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-01T09:00:00Z"));
    private final BoardState board = new BoardState(clock);

    private final Git git = new ProcessGit();
    private final CollectedEvents events = new CollectedEvents();
    /** The environment of the newest worker. */
    private RecordingEnvironment environment;
    private final FakeGitHubClient gitHub = new FakeGitHubClient();
    private final FakeLiveSessions liveSessions = new FakeLiveSessions();
    /** The live sessions of the next worker. A test of the API key mode replaces them. */
    private LiveSessions workerLiveSessions = liveSessions;
    private final List<ExecutorService> executors = new ArrayList<>();
    private String buildCommand = "true";
    private Path clone;

    /** The tests cause the failures on purpose, so the log of the worker is only noise. */
    @BeforeAll
    static void silenceTheWorkerLog() {
        WORKER_LOGGER.setLevel(Level.OFF);
    }

    @BeforeEach
    void createRepositoriesAndIssue() {
        Path origin = createBare(temporaryDirectory.resolve("origin.git"));
        clone = createClone(origin, temporaryDirectory.resolve("work").resolve("repository"));
        Path githubRepository = createBare(temporaryDirectory.resolve("github.git"));
        Path gatekeeper = temporaryDirectory.resolve("gatekeeper.git");
        String targetUrl = createRepositoryName().sshUrl();
        Gatekeeper.ensure(gatekeeper, targetUrl);
        // The gatekeeper forwards to the local "github" repository, not to the network.
        run(gatekeeper, "config", "url." + githubRepository + ".insteadOf", targetUrl);
        gitHub.setAuthenticatedLogin(WORKER_LOGIN);
        gitHub.readPullRequestHeadsFrom(githubRepository);
        addLabeledIssue(ISSUE);
    }

    @AfterEach
    void stopTheExecutors() throws InterruptedException {
        for (ExecutorService executor : executors) {
            executor.shutdownNow();
            executor.awaitTermination(TIME_BOUND.toSeconds(), TimeUnit.SECONDS);
        }
    }

    private FactorySwitch factorySwitch() {
        if (factorySwitch == null) {
            factorySwitch = new FactorySwitch(temporaryDirectory.resolve("work"));
        }
        return factorySwitch;
    }

    private CollectionSwitch collectionSwitch() {
        if (collectionSwitch == null) {
            collectionSwitch = new CollectionSwitch(temporaryDirectory.resolve("work"));
        }
        return collectionSwitch;
    }

    private void addLabeledIssue(int number) {
        gitHub.addIssue(number, "Change the greeting " + number, "The greeting must change.");
        gitHub.addLabel(number, FACTORY_LABEL);
    }

    private RepositoryName createRepositoryName() {
        return new RepositoryName("MeterianHQ", "sample");
    }

    private FactoryConfiguration createConfiguration(int parallelIssues, Duration pollInterval) {
        return createConfiguration(parallelIssues, pollInterval, false);
    }

    private FactoryConfiguration createConfiguration(int parallelIssues, Duration pollInterval,
                                                     boolean onlyAssignedIssues) {
        return new FactoryConfiguration(createRepositoryName(),
                temporaryDirectory.resolve("work"), temporaryDirectory.resolve("gatekeeper.git"),
                temporaryDirectory.resolve("live"), new WorkerLimits(parallelIssues, pollInterval, 0.90), Map.of(),
                IsolationMode.SAME_USER, ClaudeSettings.createDefaults(), Optional.empty(),
                FactoryConfiguration.DEFAULT_TERMINAL_COMMAND, onlyAssignedIssues);
    }

    private Worker createWorkerForAssignedIssues() {
        return createWorker(new FakeAgentRunner(), createConfiguration(0, Duration.ofSeconds(60), true));
    }

    private Worker createWorker(FakeAgentRunner agent, int parallelIssues) {
        return createWorker(agent, createConfiguration(parallelIssues, Duration.ofSeconds(60)));
    }

    private Worker createWorker(FakeAgentRunner agent, FactoryConfiguration configuration) {
        return createWorker(agent, configuration, board);
    }

    /** The default branch gets a .factory with the build command of the configuration. */
    private Worker createWorker(FakeAgentRunner agent, FactoryConfiguration configuration, BoardUpdates board) {
        commitDefinition(clone, mainFileFor(buildCommand));
        return createWorker(agent, configuration, board, createVersions(configuration));
    }

    private GitDefinitionVersions createVersions(FactoryConfiguration configuration) {
        return new GitDefinitionVersions(git, clone, "main", builtInWithBuild(buildCommand));
    }

    private Worker createWorker(FakeAgentRunner agent, FactoryConfiguration configuration, BoardUpdates board,
                                DefinitionSource versions) {
        environment = new RecordingEnvironment(
                RecordingEnvironment.createSameUser(temporaryDirectory, System.getenv()));
        BuildRunner buildRunner = new BuildRunner(environment);
        OwnershipGuard ownershipGuard = new GitHubOwnershipGuard(gitHub, WORKER_LOGIN);
        LostIssues lostIssues = new LostIssues();
        IssueWorkflow workflow = new IssueWorkflow(configuration, gitHub, git, agent, versions,
                buildRunner, Duration.ZERO,
                new UsageTracker(0.90, Clock.systemUTC()),
                new WorkspaceLayout(configuration.workDirectory()), WORKER_LOGIN, workerLiveSessions,
                board, new ContextTracker(), pageRequests,
                com.meterian.factory.workflow.RetrySettings.defaults(), ownershipGuard, lostIssues,
                events.workerEvents(), environment);
        ExecutorService executor = Executors.newFixedThreadPool(Math.max(1, configuration.limits().parallelIssues()));
        executors.add(executor);
        PhaseStopper phaseStopper = new PhaseStopper(agent, buildRunner,
                new WorkspaceLayout(configuration.workDirectory()), workerLiveSessions,
                new LiveFileCollector(environment));
        return new Worker(configuration, gitHub, workflow, versions, phaseStopper, pageRequests, WORKER_LOGIN,
                executor, workerLiveSessions, Clock.systemUTC(), board, factorySwitch(), collectionSwitch(), lostIssues,
                events.workerEvents(), environment.resultFiles());
    }

    /** Waits until the loops of the worker end. The worker gets no new loop after this call. */
    private void waitForTheLoops() throws InterruptedException {
        ExecutorService executor = executors.getLast();
        executor.shutdown();
        assertThat(executor.awaitTermination(TIME_BOUND.toSeconds(), TimeUnit.SECONDS)).isTrue();
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        Instant deadline = Instant.now().plus(TIME_BOUND);
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).isBefore(deadline);
            Thread.sleep(20);
        }
    }

    private Optional<IssueRecord> readRecord(int issueNumber) {
        return StatusComment.findRecord(gitHub.commentsOf(issueNumber), WORKER_LOGIN);
    }

    private static Optional<IssueCard> findCard(BoardState board, int issueNumber) {
        return board.snapshot().cards().stream().filter(card -> card.issueNumber() == issueNumber).findFirst();
    }

    private List<IssueComment> statusComments(int issueNumber) {
        return gitHub.commentsOf(issueNumber).stream()
                .filter(comment -> comment.body().contains("<!-- factory-record"))
                .toList();
    }

    private Path worktree() {
        return temporaryDirectory.resolve("work").resolve("issue-" + ISSUE);
    }

    /** Worker 1 runs the implement and the build, then GitHub fails in the first review and the worker ends. */
    private FakeAgentRunner stopAWorkerDuringTheReview() throws InterruptedException {
        FakeAgentRunner firstAgent = new FakeAgentRunner().thenChangeFile().then(request -> {
            throw new GitHubException("GitHub answered 502 for GET /issues/7");
        });
        createWorker(firstAgent, 2).pollOnce();
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("review");
        return firstAgent;
    }

    @Test
    void thePollPutsTheIssuesOnTheBoard() {
        addLabeledIssue(1);
        Worker worker = createWorker(new FakeAgentRunner(), 0);

        worker.pollOnce();

        IssueCard card = findCard(board, 1).orElseThrow();
        assertThat(card.title()).isEqualTo("Change the greeting 1");
        assertThat(card.record().stage()).isEqualTo("queued");
        assertThat(board.snapshot().lastCheckAt()).contains(clock.instant());
    }

    @Test
    void takesNoNewIssueWithoutAGoodDefinition() {
        FactoryConfiguration configuration = createConfiguration(2, Duration.ofSeconds(60));
        Worker worker = createWorker(new FakeAgentRunner(), configuration, board, createVersions(configuration));

        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(gitHub.commentsOf(ISSUE)).isEmpty();
        assertThat(worker.issuesInWork()).isEmpty();
    }

    @Test
    void givesTheIntakeTheCurrentCommit() {
        String commit = commitDefinition(clone, mainFileFor("true"));
        FactoryConfiguration configuration = createConfiguration(0, Duration.ofSeconds(60));
        Worker worker = createWorker(new FakeAgentRunner(), configuration, board, createVersions(configuration));

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().definitionVersion()).contains(commit);
    }

    private void makeTheIssueASubIssueOf(FeatureTarget feature) {
        gitHub.addIssue(feature.issueNumber(), "Isolate the workers", "The parent of the sub-issues.");
        gitHub.addLabel(feature.issueNumber(), "factory:feature");
        gitHub.setParent(ISSUE, feature.issueNumber());
    }

    @Test
    void aNewRecordHasTheFeatureOfTheWorker() {
        FeatureTarget feature = new FeatureTarget(3, "feature/isolation");
        makeTheIssueASubIssueOf(feature);
        FactoryConfiguration configuration = createConfiguration(0, Duration.ofSeconds(60)).forFeature(feature);
        Worker worker = createWorker(new FakeAgentRunner(), configuration);

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().feature()).contains(feature);
    }

    @Test
    void aRecordThatStartsAgainHasTheFeatureOfTheWorker() {
        String commit = commitDefinition(clone, mainFileFor("true"));
        IssueRecord blocked = RecordStates.move(RecordStates.queued(ISSUE), "blocked").withDefinitionVersion(commit);
        gitHub.addCommentBy(ISSUE, WORKER_LOGIN, StatusComment.render(blocked, LIMITS, RecordStates.REVIEW_NAMES));
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);
        FeatureTarget feature = new FeatureTarget(3, "feature/isolation");
        makeTheIssueASubIssueOf(feature);
        FactoryConfiguration configuration = createConfiguration(0, Duration.ofSeconds(60)).forFeature(feature);
        Worker worker = createWorker(new FakeAgentRunner(), configuration, board, createVersions(configuration));

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("prepare");
        assertThat(record.feature()).contains(feature);
    }

    @Test
    void givesTheIntakeTheVersionOfTheDefinitionFolder() throws IOException {
        Path folder = writeDefinitionFolder(temporaryDirectory.resolve("definition"), mainFileFor("true"));
        FactoryConfiguration configuration = createConfiguration(0, Duration.ofSeconds(60));
        FolderDefinitionVersions versions = new FolderDefinitionVersions(folder,
                DefinitionCopies.inWorkFolder(configuration.workDirectory()), builtInWithBuild(buildCommand));
        Worker worker = createWorker(new FakeAgentRunner(), configuration, board, versions);

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().definitionVersion())
                .contains(LocalVersion.of(FolderHash.calculate(folder)));
    }

    @Test
    void blocksARecordWhoseDefinitionDoesNotLoadAndStartsTheNextIssue() throws InterruptedException {
        String broken = commitDefinition(clone, "version: 1\nworkflow: [\n");
        IssueRecord unloadable = RecordStates.move(RecordStates.queued(ISSUE).withAgentSessionStarted(), "implement")
                .withDefinitionVersion(broken);
        gitHub.addCommentBy(ISSUE, WORKER_LOGIN, StatusComment.render(unloadable, LIMITS, RecordStates.REVIEW_NAMES));
        addLabeledIssue(OTHER_ISSUE);
        Worker worker = createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews()
                .thenAssessRisk("low", true), 2);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord blocked = readRecord(ISSUE).orElseThrow();
        assertThat(blocked.state()).isEqualTo("implement");
        assertThat(blocked.action()).isEmpty();
        assertThat(blocked.stage()).isEqualTo("blocked");
        assertThat(blocked.notes()).anySatisfy(note -> assertThat(note)
                .startsWith("The definition " + broken.substring(0, 7) + " of the issue does not load: "));
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().stage()).isNotEqualTo("queued");
        assertThat(worker.issuesInWork()).isEmpty();
    }

    @Test
    void thePollAfterARestartPutsTheKnownIssuesOnTheBoard() {
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        BoardState boardAfterRestart = new BoardState(clock);
        Worker restartedWorker = createWorker(new FakeAgentRunner(),
                createConfiguration(0, Duration.ofSeconds(60)), boardAfterRestart);

        restartedWorker.pollOnce();

        assertThat(findCard(boardAfterRestart, ISSUE).orElseThrow().record())
                .isEqualTo(readRecord(ISSUE).orElseThrow());
    }

    @Test
    void anActionUpdatesTheCardBetweenPolls() throws InterruptedException {
        Worker worker = createWorker(new FakeAgentRunner().thenAskQuestion("Which greeting do you want?"), 2);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord onGitHub = readRecord(ISSUE).orElseThrow();
        assertThat(onGitHub.stage()).isEqualTo("waits-for-you");
        assertThat(findCard(board, ISSUE).orElseThrow().record()).isEqualTo(onGitHub);
    }

    @Test
    void aFailedPollKeepsTheLastCheckTime() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        worker.pollOnce();
        Instant firstCheck = clock.instant();
        clock.advance(Duration.ofMinutes(1));
        gitHub.failTheNextIssueList();

        worker.pollOnce();

        assertThat(board.snapshot().lastCheckAt()).contains(firstCheck);
    }

    @Test
    void takesALabeledIssueIntoTheQueue() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);

        worker.pollOnce();
        worker.pollOnce();

        assertThat(gitHub.stageOf(ISSUE)).contains("queued");
        assertThat(statusComments(ISSUE)).hasSize(1);
        assertThat(readRecord(ISSUE).orElseThrow().stage()).isEqualTo("queued");
        assertThat(readRecord(ISSUE).orElseThrow().issueTextHash())
                .contains(IssueText.computeHash(gitHub.issue(ISSUE)));
    }

    @Test
    void takesAnIssueWithTheFactoryLabelFromAnyAccountIntoTheQueue() {
        addLabeledIssue(8);
        Worker worker = createWorker(new FakeAgentRunner(), 0);

        worker.pollOnce();
        worker.pollOnce();

        assertThat(readRecord(8).orElseThrow().stage()).isEqualTo("queued");
        assertThat(gitHub.stageOf(8)).contains("queued");
        assertThat(gitHub.commentsOf(8)).hasSize(1);
    }

    @Test
    void startsNoMoreThanTheParallelLimit() throws InterruptedException {
        addLabeledIssue(8);
        addLabeledIssue(9);
        FakeAgentRunner agent = new FakeAgentRunner()
                .thenWaitForStop().thatFails().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, 2);

        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        worker.pollOnce();

        assertThat(worker.issuesInWork()).isEqualTo(Set.of(7, 8));
        assertThat(readRecord(9).orElseThrow().stage()).isEqualTo("queued");
        agent.stopPhase(7);
        waitForTheLoops();
    }

    @Test
    void startsTheLowestIssueNumberFirst() throws InterruptedException {
        addLabeledIssue(3);
        addLabeledIssue(5);
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, 1);

        worker.pollOnce();

        assertThat(worker.issuesInWork()).isEqualTo(Set.of(3));
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        agent.stopPhase(3);
        waitForTheLoops();
        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).containsExactly(3);
    }

    @Test
    void blockStopsTheRunningPhase() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(agent.stoppedIssues()).contains(ISSUE);
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.newestNote()).contains("The owner blocked the issue.");
        assertThat(record.previousState()).contains("implement");
        assertThat(record.entriesOf("implement")).isZero();
        assertThat(record.notes()).noneMatch(note -> note.startsWith("The agent session failed"));
        assertThat(gitHub.stageOf(ISSUE)).contains("blocked");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(BLOCK_LABEL);
        assertThat(statusComments(ISSUE)).hasSize(1);
        assertThat(worker.issuesInWork()).isEmpty();
    }

    @Test
    void aBlockDuringTheSecondReviewRoundKeepsOnlyTheVerdictsOfThatRound() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeFile()
                .thenApproveAllReviews(3).thenRejectReview("Bad style")
                .thenChangeFile().thenApproveReview().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.reviews()).isEqualTo(Map.of("correctness", Verdict.APPROVE));
    }

    /** No session runs between two reviews, so only the refusal of the next phase stops the round. */
    @Test
    void aBlockBetweenTwoReviewsStopsTheNextReview() throws InterruptedException {
        AtomicReference<Worker> workerReference = new AtomicReference<>();
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeFile().thenApproveReviewAnd(request -> {
            gitHub.addLabel(ISSUE, BLOCK_LABEL);
            workerReference.get().pollOnce();
        });
        Worker worker = createWorker(agent, 2);
        workerReference.set(worker);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.notes()).noneMatch(note -> note.startsWith("An action failed"));
        assertThat(agent.refusedRequests()).singleElement()
                .satisfies(refused -> assertThat(refused.action()).isEqualTo(ActionType.REVIEWS));
        assertThat(agent.refusesPhasesOf(ISSUE)).isFalse();
    }

    @Test
    void blocksAnIssueThatIsNotInWork() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        worker.pollOnce();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.newestNote()).contains("The owner blocked the issue.");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(BLOCK_LABEL);
    }

    private IssueRecord writeBlockedRecordWithEarlierWork() {
        IssueRecord inBuild = RecordStates.move(readRecord(ISSUE).orElseThrow()
                .withAgentSessionStarted()
                .withEntryCounted("implement")
                .withEntryCounted("implement")
                .withBuiltTree("tree"), "build");
        IssueRecord blocked = RecordStates.move(inBuild, "blocked").withNewestNote("The owner blocked the issue.");
        gitHub.editComment(blocked.statusCommentId().orElseThrow(), StatusComment.render(blocked, LIMITS, RecordStates.REVIEW_NAMES));
        return blocked;
    }

    @Test
    void aStoppedFactoryLeavesANewIssueUntouched() {
        FakeAgentRunner agent = new FakeAgentRunner();
        Worker worker = createWorker(agent, 2);
        factorySwitch().requestStop();

        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(gitHub.commentsOf(ISSUE)).isEmpty();
        assertThat(gitHub.stageOf(ISSUE)).isEmpty();
        assertThat(findCard(board, ISSUE)).isEmpty();
        assertThat(worker.issuesInWork()).isEmpty();
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void leavesAnIssueWithTheLabelHumanUntouched() {
        FakeAgentRunner agent = new FakeAgentRunner();
        Worker worker = createWorker(agent, 2);
        gitHub.addLabel(ISSUE, "human");

        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(gitHub.commentsOf(ISSUE)).isEmpty();
        assertThat(gitHub.stageOf(ISSUE)).isEmpty();
        assertThat(gitHub.issue(ISSUE).assignees()).isEmpty();
        assertThat(findCard(board, ISSUE)).isEmpty();
        assertThat(worker.issuesInWork()).isEmpty();
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void thePollCreatesTheLabelHuman() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);

        worker.pollOnce();

        assertThat(gitHub.createdLabels()).contains("human");
    }

    @Test
    void theLabelHumanEndsTheLoopAfterTheCurrentActionAndItsMove() throws InterruptedException {
        CountDownLatch phaseStarted = new CountDownLatch(1);
        CountDownLatch phaseMayEnd = new CountDownLatch(1);
        FakeAgentRunner agent = new FakeAgentRunner().then(request -> {
            phaseStarted.countDown();
            awaitQuietly(phaseMayEnd);
            Files.writeString(request.workingDirectory().resolve("work.txt"), "change in the phase\n");
        });
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        awaitQuietly(phaseStarted);

        gitHub.addLabel(ISSUE, "human");
        phaseMayEnd.countDown();
        waitUntil(() -> worker.issuesInWork().isEmpty());
        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(agent.stoppedIssues()).isEmpty();
        assertThat(agent.requests()).hasSize(1);
        assertThat(record.state()).isEqualTo("build");
        assertThat(findCard(board, ISSUE)).isEmpty();
    }

    @Test
    void anIssueStartsAtTheFirstPollAfterTheStart() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        factorySwitch().requestStop();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        factorySwitch().start();
        worker.pollOnce();
        waitUntil(() -> !agent.requests().isEmpty());
        waitForTheLoops();
    }

    @Test
    void aPausedCollectionLeavesANewIssueUntouched() {
        FakeAgentRunner agent = new FakeAgentRunner();
        Worker worker = createWorker(agent, 2);
        collectionSwitch().pause();

        worker.pollOnce();

        assertThatTheIssueIsUntouched();
        assertThat(gitHub.assigneesOf(ISSUE)).isEmpty();
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void aPausedCollectionLeavesANewIssueThatAPersonAssignsToTheWorker() {
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        FakeAgentRunner agent = new FakeAgentRunner();
        Worker worker = createWorker(agent, 2);
        collectionSwitch().pause();

        worker.pollOnce();

        assertThatTheIssueIsUntouched();
        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void aPausedCollectionDoesNotTakeOverAnIssueOfAnEarlierOwner() {
        recordAnEarlierAssignmentOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review"));
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        collectionSwitch().pause();

        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(statusComments(ISSUE)).hasSize(1);
    }

    @Test
    void aQueuedCardStartsWhileTheCollectionIsPaused() throws InterruptedException {
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        assertThat(readRecord(ISSUE).orElseThrow().stage()).isEqualTo("queued");
        addLabeledIssue(OTHER_ISSUE);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 2);
        collectionSwitch().pause();

        worker.pollOnce();
        waitUntil(() -> !agent.requests().isEmpty());
        waitForTheLoops();

        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).containsOnly(ISSUE);
        assertThat(readRecord(OTHER_ISSUE)).isEmpty();
    }

    @Test
    void aStartedCardContinuesWhileTheCollectionIsPaused() throws InterruptedException {
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        IssueRecord started = RecordStates.move(readRecord(ISSUE).orElseThrow().withAgentSessionStarted(),
                "implement");
        gitHub.editComment(started.statusCommentId().orElseThrow(),
                StatusComment.render(started, LIMITS, RecordStates.REVIEW_NAMES));
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 2);
        collectionSwitch().pause();

        worker.pollOnce();
        waitUntil(() -> !agent.requests().isEmpty());
        waitForTheLoops();

        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).containsOnly(ISSUE);
    }

    @Test
    void theWorkerCollectsTheIssueAtTheFirstPollAfterTheResume() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        collectionSwitch().pause();
        worker.pollOnce();

        collectionSwitch().resume();
        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isPresent();
        assertThat(findCard(board, ISSUE)).isPresent();
    }

    @Test
    void aStartOfTheFactoryDoesNotResumeTheCollection() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        collectionSwitch().pause();
        factorySwitch().requestStop();
        worker.pollOnce();

        factorySwitch().start();
        worker.pollOnce();

        assertThatTheIssueIsUntouched();
    }

    @Test
    void aResumeOfTheCollectionDoesNotStartTheFactory() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        collectionSwitch().pause();
        factorySwitch().requestStop();
        worker.pollOnce();

        collectionSwitch().resume();
        worker.pollOnce();

        assertThatTheIssueIsUntouched();
    }

    private void assertThatTheIssueIsUntouched() {
        assertThat(gitHub.commentsOf(ISSUE)).isEmpty();
        assertThat(gitHub.stageOf(ISSUE)).isEmpty();
        assertThat(findCard(board, ISSUE)).isEmpty();
    }

    @Test
    void aStartedIssueGetsTheSlotBeforeAQueuedIssueWithALowerNumber() throws InterruptedException {
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        IssueRecord started = RecordStates.move(readRecord(ISSUE).orElseThrow().withAgentSessionStarted(),
                "implement");
        gitHub.editComment(started.statusCommentId().orElseThrow(), StatusComment.render(started, LIMITS, RecordStates.REVIEW_NAMES));
        addLabeledIssue(3);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).containsOnly(ISSUE);
        assertThat(readRecord(3).orElseThrow().stage()).isEqualTo("queued");
    }

    @Test
    void aStoppedFactoryDoesNotStartAnIssueThatIsAlreadyStarted() {
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        IssueRecord started = RecordStates.move(readRecord(ISSUE).orElseThrow().withAgentSessionStarted(),
                "implement");
        gitHub.editComment(started.statusCommentId().orElseThrow(), StatusComment.render(started, LIMITS, RecordStates.REVIEW_NAMES));
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 2);
        factorySwitch().requestStop();

        worker.pollOnce();

        assertThat(worker.issuesInWork()).isEmpty();
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void aStopEndsTheLoopAfterTheCurrentActionAndItsMove() throws InterruptedException {
        CountDownLatch phaseStarted = new CountDownLatch(1);
        CountDownLatch phaseMayEnd = new CountDownLatch(1);
        FakeAgentRunner agent = new FakeAgentRunner().then(request -> {
            phaseStarted.countDown();
            awaitQuietly(phaseMayEnd);
            Files.writeString(request.workingDirectory().resolve("work.txt"), "change in the phase\n");
        });
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        awaitQuietly(phaseStarted);

        factorySwitch().requestStop();
        phaseMayEnd.countDown();
        waitUntil(() -> worker.issuesInWork().isEmpty());
        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(agent.stoppedIssues()).isEmpty();
        assertThat(agent.requests()).hasSize(1);
        assertThat(record.state()).isEqualTo("build");
        assertThat(record.stage()).isEqualTo("in-progress");
    }

    @Test
    void aStoppedIssueContinuesInItsNextStateAfterTheStart() throws InterruptedException {
        CountDownLatch phaseStarted = new CountDownLatch(1);
        CountDownLatch phaseMayEnd = new CountDownLatch(1);
        FakeAgentRunner agent = new FakeAgentRunner().then(request -> {
            phaseStarted.countDown();
            awaitQuietly(phaseMayEnd);
            Files.writeString(request.workingDirectory().resolve("work.txt"), "change in the phase\n");
        });
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        awaitQuietly(phaseStarted);
        factorySwitch().requestStop();
        phaseMayEnd.countDown();
        waitUntil(() -> worker.issuesInWork().isEmpty());

        factorySwitch().start();
        worker.pollOnce();

        waitUntil(() -> !readRecord(ISSUE).orElseThrow().state().equals("build"));
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isNotIn("prepare", "implement", "build");
    }

    @Test
    void startAgainSetsABlockedIssueBackToTheStart() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        worker.pollOnce();
        IssueRecord blocked = writeBlockedRecordWithEarlierWork();
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.stage()).isEqualTo("queued");
        assertThat(record.state()).isEqualTo("prepare");
        assertThat(record.action()).contains(ActionType.PREPARE);
        assertThat(record.definitionVersion()).isEqualTo(blocked.definitionVersion()).isPresent();
        assertThat(record.sessionId()).isNotEqualTo(blocked.sessionId());
        assertThat(record.agentSessionStarted()).isFalse();
        assertThat(record.entriesOf("implement")).isLessThanOrEqualTo(1);
        assertThat(record.builtTreeHash()).isEmpty();
        assertThat(record.notes()).contains("The owner started the issue again. The earlier work is discarded.");
        assertThat(gitHub.stageOf(ISSUE)).contains("queued");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(START_AGAIN_LABEL);
        assertThat(statusComments(ISSUE)).hasSize(1);
    }

    @Test
    void startAgainWritesTheMoveBackToTheStart() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        worker.pollOnce();
        writeBlockedRecordWithEarlierWork();
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);

        worker.pollOnce();

        assertThat(events.ofType("move")).singleElement().satisfies(line -> {
            assertThat(line.path("from").asText()).isEqualTo("blocked");
            assertThat(line.path("to").asText()).isEqualTo("prepare");
            assertThat(line.path("stage").asText()).isEqualTo("queued");
            assertThat(line.has("event")).isFalse();
        });
    }

    @Test
    void startAgainTakesTheCurrentVersionOfTheDefinition() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        worker.pollOnce();
        IssueRecord blocked = writeBlockedRecordWithEarlierWork();
        String correction = commitDefinition(clone, mainFileFor("echo corrected"));
        assertThat(blocked.definitionVersion()).isPresent().isNotEqualTo(Optional.of(correction));
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("prepare");
        assertThat(record.definitionVersion()).contains(correction);
    }

    @Test
    void startAgainRunsTheAgentInANewSessionAndACleanWorktree() throws InterruptedException, IOException {
        AtomicBoolean strayFileSeen = new AtomicBoolean();
        Path strayFile = worktree().resolve("stray.txt");
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatFails()
                .then(request -> strayFileSeen.set(Files.exists(strayFile)));
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        worker.pollOnce();
        waitUntil(() -> !gitHub.labelsOf(ISSUE).contains(BLOCK_LABEL));
        Files.writeString(strayFile, "a file of the earlier work\n");
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);

        waitUntil(() -> {
            worker.pollOnce();
            return agent.requests().size() >= 2;
        });
        waitForTheLoops();

        List<PhaseRequest> requests = agent.requests();
        assertThat(requests).hasSizeGreaterThanOrEqualTo(2);
        assertThat(requests.get(1).sessionId()).isNotEqualTo(requests.get(0).sessionId());
        assertThat(requests.get(1).newSession()).isTrue();
        assertThat(strayFileSeen).isFalse();
    }

    @Test
    void startAgainHasNoEffectOnAnIssueThatIsNotBlocked() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        worker.pollOnce();
        IssueRecord queued = readRecord(ISSUE).orElseThrow();
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.sessionId()).isEqualTo(queued.sessionId());
        assertThat(record.notes()).contains(
                "Start again has no effect: it works only on a Blocked issue without a live conversation.");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(START_AGAIN_LABEL);
    }

    @Test
    void startAgainNeverMakesTheChangeOfAMergedIssueAgain() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        worker.pollOnce();
        IssueRecord blocked = writeBlockedRecordWithEarlierWork()
                .withPullRequest(gitHub.addMergedPullRequest("factory/issue-" + ISSUE));
        gitHub.editComment(blocked.statusCommentId().orElseThrow(), StatusComment.render(blocked, LIMITS, RecordStates.REVIEW_NAMES));
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.action()).contains(ActionType.FINISH);
        assertThat(record.sessionId()).isEqualTo(blocked.sessionId());
        assertThat(record.notes()).contains("GitHub already merged the pull request, so the issue does not start again.");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(START_AGAIN_LABEL);
    }

    @Test
    void aBlockDuringTheMergeKeepsTheMerge() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true);
        Worker worker = createWorker(agent, 2);
        gitHub.whenSquashMerging(() -> {
            gitHub.addLabel(ISSUE, BLOCK_LABEL);
            worker.pollOnce();
        });

        worker.pollOnce();
        waitForTheLoops();

        assertThat(agent.stoppedIssues()).contains(ISSUE);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(gitHub.stageOf(ISSUE)).contains("done");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(BLOCK_LABEL);
        assertThat(gitHub.squashMergeCalls()).hasSize(1);
    }

    @Test
    void aFailedLabelRemovalAfterTheMergeKeepsTheIssueDone() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true);
        Worker worker = createWorker(agent, 2);
        gitHub.failTheRemoveLabelAfterTheMerge();
        gitHub.whenSquashMerging(() -> {
            gitHub.addLabel(ISSUE, BLOCK_LABEL);
            worker.pollOnce();
        });

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("done");
        assertThat(record.stage()).isNotEqualTo("blocked");
        assertThat(record.notes()).containsExactly(MERGED_NOTE, DONE_BLOCK_NOTE);
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(BLOCK_LABEL);
        assertThat(gitHub.squashMergeCalls()).hasSize(1);
    }

    @Test
    void aDefectInTheFinishActionKeepsTheIssueDone() throws InterruptedException {
        gitHub.failTheRemoveLabelAfterTheMergeWithADefect();
        createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true), 2)
                .pollOnce();
        waitForTheLoops();
        IssueRecord afterTheFailure = readRecord(ISSUE).orElseThrow();
        assertThat(afterTheFailure.state()).isEqualTo("done");
        assertThat(afterTheFailure.stage()).isNotEqualTo("blocked");
        assertThat(afterTheFailure.notes()).containsExactly(MERGED_NOTE, FINISH_FAILURE_NOTE);

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("done");
        assertThat(record.notes()).containsExactly(MERGED_NOTE, FINISH_FAILURE_NOTE);
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(FACTORY_LABEL);
        assertThat(worktree()).doesNotExist();
        assertThat(gitHub.squashMergeCalls()).hasSize(1);
    }

    @Test
    void aFailedFinishActionLeavesTheLabelFactoryForTheNextPoll() throws InterruptedException {
        gitHub.failTheRemoveLabelAfterTheMerge();
        createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true), 2)
                .pollOnce();
        waitForTheLoops();
        assertThat(gitHub.stageOf(ISSUE)).contains("done");
        assertThat(gitHub.labelsOf(ISSUE)).contains(FACTORY_LABEL);
        assertThat(worktree()).doesNotExist();

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(FACTORY_LABEL);
        assertThat(gitHub.removedLabels()).last().isEqualTo(FACTORY_LABEL);
        assertThat(gitHub.squashMergeCalls()).hasSize(1);
    }

    @Test
    void aBlockDuringTheMergeWithALostPublishEndsDone() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true);
        Worker worker = createWorker(agent, 2);
        gitHub.failTheCommentEditAfterTheMerge();
        gitHub.whenSquashMerging(() -> {
            gitHub.addLabel(ISSUE, BLOCK_LABEL);
            worker.pollOnce();
        });
        worker.pollOnce();
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().stage()).isNotEqualTo("blocked");

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("done");
        assertThat(gitHub.editedBodies()).noneMatch(body -> body.contains("Blocked"));
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(BLOCK_LABEL, FACTORY_LABEL);
        assertThat(gitHub.squashMergeCalls()).hasSize(1);
    }

    @Test
    void aBlockOnADoneIssueKeepsItDone() throws InterruptedException {
        createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true), 2)
                .pollOnce();
        waitForTheLoops();
        gitHub.addLabel(ISSUE, FACTORY_LABEL);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("done");
        assertThat(record.notes()).containsExactly(MERGED_NOTE, DONE_BLOCK_NOTE);
        assertThat(gitHub.stageOf(ISSUE)).contains("done");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(BLOCK_LABEL);
    }

    @Test
    void shutDownRefusesNewPhases() throws InterruptedException {
        addLabeledIssue(8);
        FakeAgentRunner agent = new FakeAgentRunner()
                .thenWaitForStop().thatFails().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> List.of(7, 8).stream().allMatch(issueNumber -> readRecord(issueNumber)
                .filter(IssueRecord::agentSessionStarted).isPresent()));

        worker.shutDown(TIME_BOUND);

        assertThat(agent.requests()).hasSize(1);
        for (int issueNumber : List.of(7, 8)) {
            IssueRecord record = readRecord(issueNumber).orElseThrow();
            assertThat(record.stage()).isEqualTo("in-progress");
            assertThat(record.state()).isEqualTo("implement");
            assertThat(record.notes()).isEmpty();
        }
    }

    @Test
    void keepsRunningAfterAFailureOfTheIssueList() {
        gitHub.failTheNextIssueList();
        Worker worker = createWorker(new FakeAgentRunner(), 0);

        worker.pollOnce();
        worker.pollOnce();

        assertThat(worker.isStopped()).isFalse();
        assertThat(gitHub.stageOf(ISSUE)).contains("queued");
    }

    @Test
    void aPollDuringTheBlockDoesNotBlockTwice() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.whenACommentEditContains("The owner blocked the issue.", worker::pollOnce);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(agent.stoppedIssues()).containsExactly(ISSUE);
        assertThat(readRecord(ISSUE).orElseThrow().newestNote()).contains("The owner blocked the issue.");
    }

    @Test
    void shutDownStopsThePhasesInWork() throws InterruptedException {
        addLabeledIssue(8);
        FakeAgentRunner agent = new FakeAgentRunner()
                .thenWaitForStop().thatFails().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);

        boolean loopsEnded = worker.shutDown(TIME_BOUND);

        assertThat(loopsEnded).isTrue();
        assertThat(worker.isStopped()).isTrue();
        assertThat(agent.stoppedIssues()).contains(7, 8);
        assertThat(worker.foundACredentialMismatch()).isFalse();
        for (int issueNumber : List.of(7, 8)) {
            assertThat(readRecord(issueNumber).orElseThrow().stage()).isNotEqualTo("blocked");
        }
    }

    @Test
    void aRestartWithoutTheWorktreeAfterAFixLoopImplementsAgain() throws InterruptedException {
        FakeAgentRunner firstAgent = new FakeAgentRunner().thenChangeFile()
                .thenApproveReview().thenRejectReview("Missing input check").thenApproveReview().thenApproveReview()
                .thenChangeFile()
                .then(request -> {
                    throw new GitHubException("GitHub answered 502 for GET /issues/7");
                });
        createWorker(firstAgent, 2).pollOnce();
        waitForTheLoops();
        IssueRecord stopped = readRecord(ISSUE).orElseThrow();
        assertThat(stopped.state()).isEqualTo("review");
        assertThat(stopped.entriesOf("implement")).isEqualTo(2);
        run(clone, "worktree", "remove", "--force", worktree().toString());
        FakeAgentRunner secondAgent = new FakeAgentRunner()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true);

        createWorker(secondAgent, 2).pollOnce();
        waitForTheLoops();

        PhaseRequest implement = secondAgent.requests().getFirst();
        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("done");
        assertThat(record.entriesOf("implement")).isEqualTo(3);
        assertThat(implement.newSession()).isTrue();
        assertThat(implement.sessionId()).isNotEqualTo(firstAgent.requests().getFirst().sessionId());
        assertThat(implement.prompt()).startsWith("Do the work of the issue below")
                .doesNotContain("Missing input check");
    }

    @Test
    void aRestartWithoutTheWorkFolderAfterARejectedRoundDoesNotBlock() throws InterruptedException, IOException {
        FakeAgentRunner firstAgent = new FakeAgentRunner().thenChangeFile()
                .thenApproveReview().thenRejectReview("Missing input check").thenApproveReview().thenApproveReview()
                .thenChangeFile()
                .then(request -> {
                    throw new GitHubException("GitHub answered 502 for GET /issues/7");
                });
        createWorker(firstAgent, 2).pollOnce();
        waitForTheLoops();
        IssueRecord stopped = readRecord(ISSUE).orElseThrow();
        run(clone, "worktree", "remove", "--force", worktree().toString());
        Path workFolder = temporaryDirectory.resolve("work");
        Files.delete(workFolder.resolve("earlier-findings").resolve("issue-" + ISSUE + ".json"));
        FakeAgentRunner secondAgent = new FakeAgentRunner()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true);

        createWorker(secondAgent, 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(stopped.earlierFindingsHash()).isPresent();
        assertThat(record.state()).isEqualTo("done");
        assertThat(secondAgent.requests().subList(1, 5)).allSatisfy(review -> assertThat(review.prompt())
                .contains("The reviews approved tree is \"\".").doesNotContain("Missing input check"));
    }

    @Test
    void keepsPollingAfterAnUnexpectedFailureOfOneIssue() {
        addLabeledIssue(8);
        gitHub.failTheCommentsOf(ISSUE);
        Worker worker = createWorker(new FakeAgentRunner(), 0);

        worker.pollOnce();

        assertThat(gitHub.stageOf(8)).contains("queued");
        assertThat(worker.isStopped()).isFalse();
    }

    @Test
    void aRestartRunsThePhaseAgainWithoutASecondComment() throws InterruptedException {
        stopAWorkerDuringTheReview();
        FakeAgentRunner secondAgent = new FakeAgentRunner().thenApproveAllReviews().thenAssessRisk("low", true);

        createWorker(secondAgent, 2).pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(secondAgent.requests().getFirst().prompt()).contains(".factory-work/review-");
        assertThat(gitHub.commentsOf(ISSUE)).hasSize(1);
        assertThat(statusComments(ISSUE)).hasSize(1);
        assertThat(gitHub.pullRequests()).hasSize(1);
        assertThat(gitHub.squashMergeCalls()).hasSize(1);
    }

    @Test
    void aRestartWithoutTheWorktreePreparesAgain() throws InterruptedException {
        FakeAgentRunner firstAgent = stopAWorkerDuringTheReview();
        run(clone, "worktree", "remove", "--force", worktree().toString());
        FakeAgentRunner secondAgent = new FakeAgentRunner()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true);

        createWorker(secondAgent, 2).pollOnce();
        waitForTheLoops();

        PhaseRequest firstImplement = firstAgent.requests().getFirst();
        PhaseRequest secondImplement = secondAgent.requests().getFirst();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(secondImplement.prompt()).doesNotContain(".factory-work/review-");
        assertThat(secondImplement.newSession()).isTrue();
        assertThat(secondImplement.sessionId()).isNotEqualTo(firstImplement.sessionId());
        assertThat(statusComments(ISSUE)).hasSize(1);
        assertThat(gitHub.pullRequests()).hasSize(1);
    }

    @Test
    void startsAnApprovedMergeAgain() throws InterruptedException {
        createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("medium", true), 2)
                .pollOnce();
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        gitHub.addLabel(ISSUE, APPROVE_LABEL);

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(gitHub.squashMergeCalls()).hasSize(1);
    }

    @Test
    void anApproveFromThePageMergesTheIssue() throws InterruptedException {
        createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("medium", true), 2)
                .pollOnce();
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        pageRequests.remember(ISSUE, APPROVE_LABEL);
        gitHub.addLabel(ISSUE, APPROVE_LABEL);

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(gitHub.squashMergeCalls()).hasSize(1);
    }

    @Test
    void continuesAnIssueAfterTheOwnerAcceptsAChangedText() throws InterruptedException {
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        gitHub.editIssue(ISSUE, "Change the greeting 7", "Change the greeting to hello.");
        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("text-changed");
        gitHub.addLabel(ISSUE, APPROVE_LABEL);
        FakeAgentRunner agent = new FakeAgentRunner()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true);

        createWorker(agent, 2).pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(agent.requests().getFirst().prompt()).contains("Change the greeting to hello.");
    }

    @Test
    void aBlockStopsTheRunningBuild() throws InterruptedException {
        Path started = temporaryDirectory.resolve("build-started");
        buildCommand = "touch " + started + "; sleep 60";
        Worker worker = createWorker(new FakeAgentRunner().thenChangeFile(),
                createConfiguration(2, Duration.ofSeconds(60)));
        worker.pollOnce();
        waitUntil(() -> Files.exists(started));
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.newestNote()).contains("The owner blocked the issue.");
        assertThat(record.previousState()).contains("build");
        assertThat(record.entriesOf("implement")).isEqualTo(1);
    }

    @Test
    void shutDownStopsTheRunningBuild() throws InterruptedException {
        Path started = temporaryDirectory.resolve("build-started");
        buildCommand = "touch " + started + "; sleep 60";
        Worker worker = createWorker(new FakeAgentRunner().thenChangeFile(),
                createConfiguration(2, Duration.ofSeconds(60)));
        worker.pollOnce();
        waitUntil(() -> Files.exists(started));

        boolean loopsEnded = worker.shutDown(Duration.ofSeconds(20));

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(loopsEnded).isTrue();
        assertThat(record.state()).isEqualTo("build");
        assertThat(record.stage()).isEqualTo("in-progress");
        assertThat(record.entriesOf("implement")).isLessThanOrEqualTo(1);
    }

    @Test
    void aRestartWithoutTheWorktreeOfAMergedIssueWritesTheMoveToDone() throws InterruptedException {
        gitHub.failTheCommentEditAfterTheMerge();
        createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true), 2)
                .pollOnce();
        waitForTheLoops();
        run(clone, "worktree", "remove", "--force", worktree().toString());
        int earlierMoves = events.ofType("move").size();

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(events.ofType("move").subList(earlierMoves, events.ofType("move").size())).first()
                .satisfies(line -> {
                    assertThat(line.path("from").asText()).isEqualTo("merge");
                    assertThat(line.path("to").asText()).isEqualTo("done");
                    assertThat(line.has("event")).isFalse();
                });
    }

    @Test
    void aRestartWithoutTheWorktreeOfAMergedIssueEndsDone() throws InterruptedException {
        gitHub.failTheCommentEditAfterTheMerge();
        createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true), 2)
                .pollOnce();
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("merge");
        run(clone, "worktree", "remove", "--force", worktree().toString());
        FakeAgentRunner secondAgent = new FakeAgentRunner();

        createWorker(secondAgent, 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("done");
        assertThat(secondAgent.requests()).isEmpty();
        assertThat(gitHub.squashMergeCalls()).hasSize(1);
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(FACTORY_LABEL);
    }

    @Test
    void writesTheStartAndOneStopOfTheWorker() throws InterruptedException {
        Worker worker = createWorker(new FakeAgentRunner(), createConfiguration(1, Duration.ofMillis(50)));
        Thread loop = Thread.ofVirtual().start(() -> {
            try {
                worker.runUntilStopped();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        assertTimeoutPreemptively(TIME_BOUND, () -> {
            while (events.ofType("worker").isEmpty()) {
                Thread.sleep(10);
            }
        });

        worker.shutDown(TIME_BOUND);
        worker.shutDown(TIME_BOUND);
        loop.join(TIME_BOUND);

        assertThat(events.ofType("worker")).extracting(line -> line.path("event").asText())
                .containsExactly("start", "stop");
        assertThat(events.ofType("worker").getFirst().path("repository").asText())
                .isEqualTo(createRepositoryName().fullName());
    }

    @Test
    void aStopBeforeTheFirstPollWritesNoWorkerLine() throws InterruptedException {
        Worker worker = createWorker(new FakeAgentRunner(), createConfiguration(1, Duration.ofMillis(50)));

        worker.shutDown(TIME_BOUND);
        assertTimeoutPreemptively(TIME_BOUND, worker::runUntilStopped);
        worker.shutDown(TIME_BOUND);

        assertThat(events.ofType("worker")).isEmpty();
    }

    @Test
    void stopsTheFactoryOnAnApiKey() throws InterruptedException {
        addLabeledIssue(8);
        FakeAgentRunner agent = new FakeAgentRunner().thenDetectAnApiKey().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, createConfiguration(2, Duration.ofMillis(50)));

        assertTimeoutPreemptively(TIME_BOUND, worker::runUntilStopped);
        waitForTheLoops();

        int issueWithTheApiKey = agent.requests().getFirst().issueNumber();
        int otherIssue = issueWithTheApiKey == 7 ? 8 : 7;
        IssueRecord otherRecord = readRecord(otherIssue).orElseThrow();
        assertThat(worker.isStopped()).isTrue();
        assertThat(worker.foundACredentialMismatch()).isTrue();
        assertThat(agent.stoppedIssues()).contains(otherIssue);
        assertThat(otherRecord.stage()).isIn("queued", "in-progress");
        assertThat(otherRecord.state()).isIn("prepare", "implement");
        assertThat(otherRecord.notes()).isEmpty();
    }

    @Test
    void keepsWorkingAfterAGitHubFailure() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner()
                .thenChangeFileAnd(gitHub::failTheNextCommentEdit)
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true);
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> worker.issuesInWork().isEmpty());
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("implement");

        worker.pollOnce();
        waitForTheLoops();

        assertThat(worker.isStopped()).isFalse();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(statusComments(ISSUE)).hasSize(1);
    }

    @Test
    void blocksTheIssueOnAnUnexpectedFailure() throws InterruptedException {
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.previousState()).contains("implement");
        assertThat(record.notes()).anyMatch(note -> note.contains("IllegalStateException")
                && note.contains("The test has no scripted action"));
        assertThat(worker.isStopped()).isFalse();
    }

    @Test
    void neverQueuesAnIssueWithABrokenRecordAgain() {
        gitHub.addCommentBy(ISSUE, WORKER_LOGIN, BROKEN_STATUS_COMMENT);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();
        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.stage()).isEqualTo("blocked");
        assertThat(record.notes()).containsExactly(BROKEN_RECORD_NOTE);
        assertThat(gitHub.commentsOf(ISSUE)).hasSize(2);
        assertThat(worker.issuesInWork()).isEmpty();
    }

    /** A worker runs the issue to the wait for the merge approval, with the worktree and the agent session. */
    private void runToTheMergeApproval() throws InterruptedException {
        createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("medium", true), 2)
                .pollOnce();
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
    }

    /** The owner gives factory:enter on the waiting issue, and a new worker reads it. */
    private Worker enterTheWaitingIssue() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);
        worker.pollOnce();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        return worker;
    }

    private Optional<String> readLiveLink() {
        return readRecord(ISSUE).orElseThrow().live().flatMap(LiveSession::link);
    }

    @Test
    void enterOpensTheConversationOfAWaitingIssue() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(liveSessions.openCalls()).hasSize(1);
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(record.stage()).isEqualTo("waits-for-you");
        assertThat(record.state()).isEqualTo("live");
        assertThat(readLiveLink()).contains("https://claude.ai/code/session_test" + ISSUE);
    }

    @Test
    void enterStopsTheRunningPhaseAndOpensTheConversation() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, ENTER_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(agent.stoppedIssues()).contains(ISSUE);
        assertThat(liveSessions.openCalls()).hasSize(1);
        assertThat(record.previousState()).contains("implement");
        assertThat(record.entriesOf("implement")).isZero();
        assertThat(record.agentSessionStarted()).isTrue();
        assertThat(record.state()).isEqualTo("live");
        assertThat(record.notes()).noneMatch(note -> note.startsWith("The agent session failed"));
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(ENTER_LABEL);
    }

    @Test
    void aStoppedPhaseRunsAgainInTheSameSessionAfterTheContinue() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("medium", true);
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        worker.pollOnce();
        waitForTheLoops();
        liveSessions.requestContinue(ISSUE);

        createWorker(agent, 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        PhaseRequest secondRun = agent.requests().get(1);
        assertThat(secondRun.newSession()).isFalse();
        assertThat(secondRun.sessionId()).isEqualTo(agent.requests().get(0).sessionId());
        assertThat(secondRun.prompt()).startsWith("The owner discussed the issue with you");
        assertThat(record.live()).isEmpty();
        assertThat(record.entriesOf("implement")).isEqualTo(1);
        assertThat(record.state()).isEqualTo("waits-for-approval");
    }

    @Test
    void anOpenLiveSessionHoldsItsSlot() throws InterruptedException {
        enterTheWaitingIssue();
        addLabeledIssue(OTHER_ISSUE);
        FakeAgentRunner agent = new FakeAgentRunner();
        Worker worker = createWorker(agent, 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(OTHER_ISSUE).orElseThrow().stage()).isEqualTo("queued");
        assertThat(agent.requests()).isEmpty();
        assertThat(worker.countUsedSlots()).isEqualTo(1);
    }

    @Test
    void aLiveSessionWhoseStateTheWorkerCannotReadKeepsItsSlotAndThePollContinues() throws InterruptedException {
        enterTheWaitingIssue();
        addLabeledIssue(OTHER_ISSUE);
        liveSessions.failEveryIsOpenOf(ISSUE);
        Worker worker = createWorker(
                new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("medium", true), 2);
        List<String> logLines = new CopyOnWriteArrayList<>();
        Handler logHandler = collectLogLines(logLines);
        WORKER_LOGGER.addHandler(logHandler);
        WORKER_LOGGER.setLevel(Level.ALL);
        try {
            worker.pollOnce();
            waitForTheLoops();
            worker.pollOnce();
        } finally {
            WORKER_LOGGER.removeHandler(logHandler);
            WORKER_LOGGER.setLevel(Level.OFF);
        }

        assertThat(readRecord(OTHER_ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        assertThat(readLiveLink()).contains("https://claude.ai/code/session_test" + ISSUE);
        assertThat(worker.countRunningWork()).isEqualTo(1);
        assertThat(worker.countUsedSlots()).isEqualTo(2);
        assertThat(logLines).anySatisfy(line -> assertThat(line)
                .contains("#" + ISSUE + ", so it keeps its slot")
                .contains("tmux cannot read the session of issue " + ISSUE));
        assertThat(logLines).noneSatisfy(line -> assertThat(line).contains("failed"));
    }

    @Test
    void anEndedLiveSessionIsNotRunningWork() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        liveSessions.endSession(ISSUE);

        worker.pollOnce();

        assertThat(worker.countRunningWork()).isZero();
    }

    @Test
    void anEndedLiveSessionWithAContinueRequestIsNotRunningWorkWhileTheFactoryStops()
            throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        liveSessions.endSession(ISSUE);
        liveSessions.requestContinue(ISSUE);
        factorySwitch().requestStop();

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(worker.countRunningWork()).isZero();
    }

    @Test
    void aContinueStartsWhenTheLiveSessionOfTheOtherIssueEnded() throws InterruptedException {
        enterTheWaitingIssue();
        writeALiveSessionOnTheOtherIssue();
        liveSessions.requestContinue(ISSUE);

        createWorker(new FakeAgentRunner(), 1).pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().live().flatMap(LiveSession::link)).isEmpty();
    }

    @Test
    void aContinueWithoutAFreeSlotShowsWhyItWaits() throws Exception {
        enterTheWaitingIssue();
        writeALiveSessionOnTheOtherIssue();
        liveSessions.open(OTHER_ISSUE, UUID.randomUUID(), temporaryDirectory, List.of());
        liveSessions.requestContinue(ISSUE);
        Worker worker = createWorker(new FakeAgentRunner(), 1);
        List<String> logLines = new CopyOnWriteArrayList<>();
        Handler logHandler = collectLogLines(logLines);
        WORKER_LOGGER.addHandler(logHandler);
        WORKER_LOGGER.setLevel(Level.ALL);
        try {
            worker.pollOnce();
            worker.pollOnce();
        } finally {
            WORKER_LOGGER.removeHandler(logHandler);
            WORKER_LOGGER.setLevel(Level.OFF);
        }

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(findCard(board, ISSUE).orElseThrow().record().newestNote()).hasValueSatisfying(
                note -> assertThat(note).startsWith("The continue waits for a free slot of parallel-issues"));
        assertThat(logLines).anySatisfy(line -> assertThat(line)
                .contains("#" + ISSUE + " does not start: no free slot of parallel-issues")
                .contains("[" + OTHER_ISSUE + "]"));
    }

    @Test
    void aBlockOfALiveConversationPostsTheDecisionsOfTheOwner() throws Exception {
        Worker worker = enterTheWaitingIssue();
        Path decisions = worktree().resolve(".factory-work/decisions.md");
        Files.createDirectories(decisions.getParent());
        Files.writeString(decisions, "Use a formal greeting.");
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("blocked");
        assertThat(gitHub.commentsOf(ISSUE)).anySatisfy(comment -> assertThat(comment.body())
                .startsWith("The owner decided this in the live conversation:").contains("Use a formal greeting."));
        assertThat(decisions).doesNotExist();
    }

    @Test
    void aClosedIssueClosesItsLiveSessionAndHoldsNoSlot() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        gitHub.closeIssueByAPerson(ISSUE);

        worker.pollOnce();

        assertThat(liveSessions.closeCalls()).containsExactly(ISSUE);
        assertThat(liveSessions.isOpen(ISSUE)).isFalse();
        assertThat(worker.countUsedSlots()).isZero();
        assertThat(environment.uncollectedCommand()).isEmpty();
    }

    @Test
    void aClosedIssueHoldsNoSlotAlsoWhenItsLiveSessionDoesNotClose() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        gitHub.closeIssueByAPerson(ISSUE);
        liveSessions.failTheNextClose();

        worker.pollOnce();

        assertThat(liveSessions.isOpen(ISSUE)).isTrue();
        assertThat(worker.countUsedSlots()).isZero();
    }

    @Test
    void anOpenIssueKeepsItsLiveSession() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();

        worker.pollOnce();

        assertThat(liveSessions.closeCalls()).isEmpty();
        assertThat(worker.countRunningWork()).isEqualTo(1);
    }

    @Test
    void aContinueWhileTheFactoryStopsTellsThatTheIssueContinuesAfterStart() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        liveSessions.requestContinue(ISSUE);
        factorySwitch().requestStop();

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(findCard(board, ISSUE).orElseThrow().record().newestNote()).hasValue(
                "The continue waits for the factory: the issue continues after you click Start.");
    }

    @Test
    void aRefusedStartWritesItsLineOnlyWhenTheReasonChanges() throws Exception {
        enterTheWaitingIssue();
        writeALiveSessionOnTheOtherIssue();
        liveSessions.open(OTHER_ISSUE, UUID.randomUUID(), temporaryDirectory, List.of());
        liveSessions.requestContinue(ISSUE);
        Worker worker = createWorker(new FakeAgentRunner(), 1);
        List<String> logLines = new CopyOnWriteArrayList<>();
        Handler logHandler = collectLogLines(logLines);
        WORKER_LOGGER.addHandler(logHandler);
        WORKER_LOGGER.setLevel(Level.ALL);
        try {
            worker.pollOnce();
            worker.pollOnce();
        } finally {
            WORKER_LOGGER.removeHandler(logHandler);
            WORKER_LOGGER.setLevel(Level.OFF);
        }

        assertThat(logLines).filteredOn(line -> line.contains("#" + ISSUE + " does not start")).hasSize(1);
    }

    /** The other issue waits in a live conversation. The fake has no open session for it until a test opens one. */
    private void writeALiveSessionOnTheOtherIssue() {
        addLabeledIssue(OTHER_ISSUE);
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        IssueRecord live = RecordStates.move(readRecord(OTHER_ISSUE).orElseThrow().withAgentSessionStarted(), "live")
                .withActionStarted()
                .withLive(new LiveSession("0123abcd", Optional.of("https://claude.ai/code/session_other"),
                        LivePlace.GITHUB_COMMENT));
        gitHub.editComment(live.statusCommentId().orElseThrow(),
                StatusComment.render(live, LIMITS, RecordStates.REVIEW_NAMES));
    }

    private static Handler collectLogLines(List<String> logLines) {
        return new Handler() {
            @Override
            public void publish(LogRecord logRecord) {
                logLines.add(new SimpleFormatter().formatMessage(logRecord));
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
    }

    @Test
    void anIssueThatWaitsForTheApprovalHoldsItsSlot() throws InterruptedException {
        runToTheMergeApproval();
        addLabeledIssue(OTHER_ISSUE);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).isEmpty();
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().stage()).isEqualTo("queued");
        assertThat(worker.countUsedSlots()).isEqualTo(1);
    }

    @Test
    void aBlockedCardHoldsNoSlot() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        addLabeledIssue(OTHER_ISSUE);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().stage()).isEqualTo("blocked");
        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).containsOnly(OTHER_ISSUE);
    }

    @Test
    void aBlockedCardDoesNotContinueOnAFullBoard() throws InterruptedException {
        runToTheMergeApproval();
        IssueRecord blocked = writeABlockedOtherIssue();
        liveSessions.requestContinue(OTHER_ISSUE);
        Worker worker = createWorker(new FakeAgentRunner(), 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(liveSessions.isContinueRequested(OTHER_ISSUE)).isTrue();
        assertThat(readRecord(OTHER_ISSUE).orElseThrow()).isEqualTo(blocked);
    }

    @Test
    void anApprovedCardContinuesOnAFullBoard() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, APPROVE_LABEL);
        addLabeledIssue(OTHER_ISSUE);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).doesNotContain(OTHER_ISSUE);
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().stage()).isEqualTo("queued");
    }

    @Test
    void takesNoNewCardWhenTheCheckOfAWaitingCardFails() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.failTheCommentsOf(ISSUE);
        addLabeledIssue(OTHER_ISSUE);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).isEmpty();
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().stage()).isEqualTo("queued");
    }

    @Test
    void aLoopThatEndsAtRestKeepsItsSlotBeforeTheNextPoll() throws InterruptedException {
        Worker worker = createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews()
                .thenAssessRisk("medium", true), 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        assertThat(worker.countUsedSlots()).isEqualTo(1);
    }

    @Test
    void aCardThatWaitsForYouIsNotRunningWork() throws InterruptedException {
        runToTheMergeApproval();
        Worker worker = createWorker(new FakeAgentRunner(), 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(worker.countUsedSlots()).isEqualTo(1);
        assertThat(worker.countRunningWork()).isZero();
    }

    /**
     * The other issue waits for the approval of the merge, at rest, so it holds a slot. Its number is higher than
     * the number of ISSUE, so the poll checks it after ISSUE. The tests of a new slot then also test the order.
     */
    private void writeAWaitForTheApprovalOnTheOtherIssue() {
        addLabeledIssue(OTHER_ISSUE);
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        IssueRecord waiting = RecordStates.move(readRecord(OTHER_ISSUE).orElseThrow().withAgentSessionStarted(),
                "waits-for-approval").withActionStarted();
        gitHub.editComment(waiting.statusCommentId().orElseThrow(),
                StatusComment.render(waiting, LIMITS, RecordStates.REVIEW_NAMES));
    }

    /** The issue runs to the wait for the approval, and the owner then blocks it. The worktree stays. */
    private void blockTheIssueAfterItsWork() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().stage()).isEqualTo("blocked");
    }

    @Test
    void anEnterOnABlockedCardWaitsForAFreeSlot() throws InterruptedException {
        blockTheIssueAfterItsWork();
        writeAWaitForTheApprovalOnTheOtherIssue();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 1);

        worker.pollOnce();

        assertThat(liveSessions.openCalls()).isEmpty();
        assertThat(gitHub.labelsOf(ISSUE)).contains(ENTER_LABEL);
        assertThat(readRecord(ISSUE).orElseThrow().stage()).isEqualTo("blocked");
        assertThat(worker.countUsedSlots()).isEqualTo(1);
    }

    @Test
    void anEnterOnABlockedCardOpensTheSessionWithAFreeSlot() throws InterruptedException {
        blockTheIssueAfterItsWork();
        writeAWaitForTheApprovalOnTheOtherIssue();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();

        assertThat(liveSessions.openCalls()).hasSize(1);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(worker.countUsedSlots()).isEqualTo(2);
    }

    @Test
    void anEnterOnABlockedCardWaitsWhenTheCheckOfAnotherCardFails() throws InterruptedException {
        blockTheIssueAfterItsWork();
        writeAWaitForTheApprovalOnTheOtherIssue();
        gitHub.failTheCommentsOf(OTHER_ISSUE);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();

        assertThat(liveSessions.openCalls()).isEmpty();
        assertThat(gitHub.labelsOf(ISSUE)).contains(ENTER_LABEL);
    }

    @Test
    void anEnterOnAQueuedCardNeedsNoSlot() {
        writeAWaitForTheApprovalOnTheOtherIssue();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 1);

        worker.pollOnce();

        assertThat(liveSessions.openCalls()).isEmpty();
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(readRecord(ISSUE).orElseThrow().stage()).isEqualTo("queued");
    }

    @Test
    void anEnterThatComesTooEarlyForgetsTheChosenPlace() {
        writeAWaitForTheApprovalOnTheOtherIssue();
        pageRequests.rememberEnterPlace(ISSUE, LivePlace.TERMINAL);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 1);

        worker.pollOnce();

        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(pageRequests.findEnterPlace(ISSUE)).isEmpty();
    }

    /** The record does not know the open session, and its close fails, so the conversation opens at the next poll. */
    @Test
    void anEnterThatWaitsForTheCloseOfAnUnknownSessionKeepsTheChosenPlace() throws Exception {
        runToTheMergeApproval();
        liveSessions.open(ISSUE, UUID.randomUUID(), temporaryDirectory, List.of());
        liveSessions.failTheNextClose();
        pageRequests.rememberEnterPlace(ISSUE, LivePlace.TERMINAL);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();
        waitForTheLoops();
        worker.pollOnce();
        waitForTheLoops();

        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(readRecord(ISSUE).orElseThrow().live().map(LiveSession::place)).contains(LivePlace.TERMINAL);
        assertThat(liveSessions.openedTerminals()).containsExactly(ISSUE);
        assertThat(pageRequests.findEnterPlace(ISSUE)).isEmpty();
    }

    /** Both issues run to the wait for the approval, one after the other, and the owner then blocks them. */
    private void blockTwoIssuesAfterTheirWork() throws InterruptedException {
        runToTheMergeApproval();
        addLabeledIssue(OTHER_ISSUE);
        createWorker(new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("medium", true), 2)
                .pollOnce();
        waitForTheLoops();
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        gitHub.addLabel(OTHER_ISSUE, BLOCK_LABEL);
        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();
        for (int issueNumber : List.of(ISSUE, OTHER_ISSUE)) {
            assertThat(readRecord(issueNumber).orElseThrow().stage()).isEqualTo("blocked");
            assertThat(temporaryDirectory.resolve("work").resolve("issue-" + issueNumber)).isDirectory();
        }
    }

    /**
     * No version of .factory on the default branch loads, so the worker has no current version. Each record keeps
     * the definition of its own version.
     */
    private static final class DefinitionsWithoutACurrentVersion implements DefinitionSource {

        private final DefinitionSource versionsOfTheRecords;

        DefinitionsWithoutACurrentVersion(DefinitionSource versionsOfTheRecords) {
            this.versionsOfTheRecords = versionsOfTheRecords;
        }

        @Override
        public void refresh() {
            versionsOfTheRecords.refresh();
        }

        @Override
        public Optional<DefinitionVersion> current() {
            return Optional.empty();
        }

        @Override
        public Optional<String> warning() {
            return Optional.of("The default branch has no .factory that loads.");
        }

        @Override
        public FactoryDefinition definitionOf(IssueRecord record) {
            return versionsOfTheRecords.definitionOf(record);
        }
    }

    private Worker createWorkerWithoutACurrentVersion(int parallelIssues) {
        FactoryConfiguration configuration = createConfiguration(parallelIssues, Duration.ofSeconds(60));
        return createWorker(new FakeAgentRunner(), configuration, board,
                new DefinitionsWithoutACurrentVersion(createVersions(configuration)));
    }

    @Test
    void anEnterOnABlockedCardWaitsForTheEndOfTheChecksBeforeTheStartAgain() throws InterruptedException {
        blockTheIssueAfterItsWork();
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorkerWithoutACurrentVersion(1);

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(gitHub.removeLabelRequests()).containsOnlyOnce(START_AGAIN_LABEL);
        assertThat(record.notes()).contains(NO_CURRENT_VERSION_NOTE);
        assertThat(record.state()).isEqualTo("live");
        assertThat(liveSessions.openCalls()).hasSize(1);
    }

    @Test
    void twoEntersOnBlockedCardsWithOneFreeSlotOpenOneSession() throws InterruptedException {
        blockTwoIssuesAfterTheirWork();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        gitHub.addLabel(OTHER_ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 1);

        worker.pollOnce();

        assertThat(liveSessions.openCalls()).extracting(FakeLiveSessions.OpenCall::issueNumber).containsExactly(ISSUE);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().stage()).isEqualTo("blocked");
        assertThat(gitHub.labelsOf(OTHER_ISSUE)).contains(ENTER_LABEL);
        assertThat(worker.countUsedSlots()).isEqualTo(1);
    }

    @Test
    void anEnterThatWaitsOpensItsSessionAtTheNextPollWithAFreeSlot() throws InterruptedException {
        blockTwoIssuesAfterTheirWork();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        gitHub.addLabel(OTHER_ISSUE, ENTER_LABEL);
        createWorker(new FakeAgentRunner(), 1).pollOnce();
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();

        assertThat(liveSessions.openCalls()).extracting(FakeLiveSessions.OpenCall::issueNumber)
                .containsExactly(ISSUE, OTHER_ISSUE);
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(gitHub.labelsOf(OTHER_ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(worker.countUsedSlots()).isEqualTo(2);
    }

    @Test
    void anEnterOnABlockedCardGetsTheSlotBeforeAQueuedCardWithALowerNumber() throws InterruptedException {
        blockTheIssueAfterItsWork();
        int queuedIssue = 3;
        addLabeledIssue(queuedIssue);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 1);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(liveSessions.openCalls()).extracting(FakeLiveSessions.OpenCall::issueNumber).containsExactly(ISSUE);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(agent.requests()).isEmpty();
        assertThat(readRecord(queuedIssue).orElseThrow().stage()).isEqualTo("queued");
        assertThat(worker.countUsedSlots()).isEqualTo(1);
    }

    /**
     * The factory of alice pushed the branch of the issue and waits for the approval of the merge. The caller
     * removes the label first, so that no earlier poll takes the issue into the queue.
     */
    private void writeATakeOverOfAWaitForTheApproval() {
        recordAnEarlierAssignmentOfAlice();
        pushTheBranchOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "waits-for-approval")
                .withIssueTextHash(IssueText.computeHash(gitHub.issue(ISSUE))));
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        gitHub.addLabel(ISSUE, FACTORY_LABEL);
    }

    @Test
    void aTakeOverOfAWaitForTheApprovalWaitsForAFreeSlot() {
        gitHub.removeLabel(ISSUE, FACTORY_LABEL);
        writeAWaitForTheApprovalOnTheOtherIssue();
        writeATakeOverOfAWaitForTheApproval();
        Worker worker = createWorker(new FakeAgentRunner(), 1);

        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(worker.countUsedSlots()).isEqualTo(1);
        assertThat(findCard(board, ISSUE).orElseThrow().record().newestNote())
                .contains("The work of the earlier owner waits for a free slot of parallel-issues.");
    }

    @Test
    void aPauseRemovesTheCardOfATakeOverThatWaitsForAFreeSlot() {
        gitHub.removeLabel(ISSUE, FACTORY_LABEL);
        writeAWaitForTheApprovalOnTheOtherIssue();
        writeATakeOverOfAWaitForTheApproval();
        Worker worker = createWorker(new FakeAgentRunner(), 1);
        worker.pollOnce();
        assertThat(findCard(board, ISSUE)).isPresent();

        collectionSwitch().pause();
        worker.pollOnce();

        assertThat(findCard(board, ISSUE)).isEmpty();
        assertThat(findCard(board, OTHER_ISSUE)).isPresent();
        assertThat(readRecord(ISSUE)).isEmpty();

        collectionSwitch().resume();
        worker.pollOnce();

        assertThat(findCard(board, ISSUE)).isPresent();
    }

    @Test
    void aPausedCollectionStillBlocksANewIssueOfTheWorker() {
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        FakeAgentRunner agent = new FakeAgentRunner();
        Worker worker = createWorker(agent, 2);
        collectionSwitch().pause();

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().stage()).isEqualTo("blocked");
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void aTakeOverOfAWaitForTheApprovalTakesAFreeSlot() {
        gitHub.removeLabel(ISSUE, FACTORY_LABEL);
        writeAWaitForTheApprovalOnTheOtherIssue();
        writeATakeOverOfAWaitForTheApproval();
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        assertThat(worker.countUsedSlots()).isEqualTo(2);
    }

    @Test
    void theSecondCheckOfADeferredTakeOverReadsNoCommentsAgain() {
        gitHub.removeLabel(ISSUE, FACTORY_LABEL);
        writeAWaitForTheApprovalOnTheOtherIssue();
        writeATakeOverOfAWaitForTheApproval();
        Worker worker = createWorker(new FakeAgentRunner(), 1);
        int commentReadsBeforeThePoll = gitHub.commentReads(ISSUE);

        worker.pollOnce();

        assertThat(gitHub.commentReads(ISSUE)).isEqualTo(commentReadsBeforeThePoll + 1);
        assertThat(findCard(board, ISSUE).orElseThrow().record().newestNote())
                .contains("The work of the earlier owner waits for a free slot of parallel-issues.");
    }

    @Test
    void theNextPollOfATakeOverThatWaitsForASlotDoesNotReadTheBranchAgain() {
        gitHub.removeLabel(ISSUE, FACTORY_LABEL);
        writeAWaitForTheApprovalOnTheOtherIssue();
        writeATakeOverOfAWaitForTheApproval();
        Worker worker = createWorker(new FakeAgentRunner(), 1);
        worker.pollOnce();
        int branchHeadReadsAfterTheFirstPoll = gitHub.branchHeadReads();

        worker.pollOnce();

        assertThat(gitHub.branchHeadReads()).isEqualTo(branchHeadReadsAfterTheFirstPoll);
        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(findCard(board, ISSUE).orElseThrow().record().newestNote())
                .contains("The work of the earlier owner waits for a free slot of parallel-issues.");
    }

    @Test
    void aTakeOverThatWaitsForASlotShowsAPullRequestThatOpensLater() {
        gitHub.removeLabel(ISSUE, FACTORY_LABEL);
        writeAWaitForTheApprovalOnTheOtherIssue();
        writeATakeOverOfAWaitForTheApproval();
        Worker worker = createWorker(new FakeAgentRunner(), 1);
        worker.pollOnce();
        PullRequest pullRequest = gitHub.createPullRequest(WorkspaceLayout.branch(ISSUE), "main", "Alice", "");

        for (int poll = 0; poll < WaitingTakeOvers.POLLS_FOR_ONE_PREPARATION; poll++) {
            worker.pollOnce();
        }

        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(findCard(board, ISSUE).orElseThrow().record().pullRequestNumber()).contains(pullRequest.number());
    }

    @Test
    void aTakeOverThatWaitsForASlotStartsWhenTheSlotIsFree() {
        gitHub.removeLabel(ISSUE, FACTORY_LABEL);
        writeAWaitForTheApprovalOnTheOtherIssue();
        writeATakeOverOfAWaitForTheApproval();
        Worker worker = createWorker(new FakeAgentRunner(), 1);
        worker.pollOnce();
        gitHub.removeLabel(OTHER_ISSUE, FACTORY_LABEL);

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        assertThat(worker.countUsedSlots()).isEqualTo(1);
    }

    @Test
    void aSessionThatTheLoopOpensHoldsItsSlotBeforeTheNextPoll() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped();
        Worker worker = createWorker(agent, 1);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, ENTER_LABEL);

        worker.pollOnce();
        waitUntil(() -> worker.issuesInWork().isEmpty());

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(worker.countUsedSlots()).isEqualTo(1);
    }

    @Test
    void anOpenSessionKeepsItsSlotWhenThePollDoesNotFindItsIssue() throws InterruptedException {
        enterTheWaitingIssue();
        FakeAgentRunner agent = new FakeAgentRunner();
        Worker worker = createWorker(agent, 1);
        worker.pollOnce();
        gitHub.removeLabel(ISSUE, FACTORY_LABEL);
        addLabeledIssue(OTHER_ISSUE);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(liveSessions.isOpen(ISSUE)).isTrue();
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().stage()).isEqualTo("queued");
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void anIssueBackFromItsLiveSessionStartsBeforeAStartedIssueWithALowerNumber() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("medium", true);
        Worker worker = createWorker(agent, 1);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        worker.pollOnce();
        waitUntil(() -> worker.issuesInWork().isEmpty());
        addLabeledIssue(3);
        worker.pollOnce();
        IssueRecord started = RecordStates.move(readRecord(3).orElseThrow().withAgentSessionStarted(), "implement");
        gitHub.editComment(started.statusCommentId().orElseThrow(), StatusComment.render(started, LIMITS, RecordStates.REVIEW_NAMES));
        liveSessions.requestContinue(ISSUE);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).doesNotContain(3);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
    }

    @Test
    void anIssueBackFromItsLiveSessionStartsBeforeANewIssue() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("medium", true);
        Worker worker = createWorker(agent, 1);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        worker.pollOnce();
        waitUntil(() -> worker.issuesInWork().isEmpty());
        addLabeledIssue(3);
        worker.pollOnce();
        liveSessions.requestContinue(ISSUE);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).doesNotContain(3);
        assertThat(readRecord(3).orElseThrow().stage()).isEqualTo("queued");
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
    }

    @Test
    void enterBeforeTheSessionFileExistsOpensNoConversationAndBlocksNothing() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().withoutASavedSession().thenWaitForStop().thatIsStopped();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, ENTER_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(liveSessions.openCalls()).isEmpty();
        assertThat(record.stage()).isEqualTo("in-progress");
        assertThat(record.agentSessionStarted()).isFalse();
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(ENTER_LABEL);
    }

    @Test
    void enterStopsTheRunningBuildAndOpensTheConversation() throws InterruptedException {
        Path started = temporaryDirectory.resolve("build-started");
        buildCommand = "touch " + started + "; sleep 60";
        Worker worker = createWorker(new FakeAgentRunner().thenChangeFile(), 2);
        worker.pollOnce();
        waitUntil(() -> Files.exists(started));
        gitHub.addLabel(ISSUE, ENTER_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(liveSessions.openCalls()).hasSize(1);
        assertThat(record.previousState()).contains("build");
        assertThat(record.entriesOf("implement")).isEqualTo(1);
        assertThat(record.state()).isEqualTo("live");
    }

    @Test
    void enterKeepsTheResultOfAnActionThatEndsBeforeTheStop() throws InterruptedException {
        CountDownLatch phaseStarted = new CountDownLatch(1);
        CountDownLatch phaseMayEnd = new CountDownLatch(1);
        FakeAgentRunner agent = new FakeAgentRunner().then(request -> {
            phaseStarted.countDown();
            awaitQuietly(phaseMayEnd);
            Files.writeString(request.workingDirectory().resolve("work.txt"), "change in the phase\n");
        });
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        awaitQuietly(phaseStarted);
        gitHub.addLabel(ISSUE, ENTER_LABEL);

        worker.pollOnce();
        phaseMayEnd.countDown();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(agent.requests()).hasSize(1);
        assertThat(liveSessions.openCalls()).hasSize(1);
        assertThat(record.previousState()).contains("build");
        assertThat(record.state()).isEqualTo("live");
    }

    /** Counts the calls that tell the page about a request. The other calls go to the board of the test. */
    private final class CountingBoardUpdates implements BoardUpdates {

        private int requestChanges;

        @Override
        public void recordPoll(List<Issue> labeledIssues) {
            board.recordPoll(labeledIssues);
        }

        @Override
        public void recordIssue(Issue issue, IssueRecord record) {
            board.recordIssue(issue, record);
        }

        @Override
        public void forgetIssue(int issueNumber) {
            board.forgetIssue(issueNumber);
        }

        @Override
        public synchronized void recordRequestChange() {
            requestChanges++;
        }

        @Override
        public void recordLabelRemoved(int issueNumber, String label) {
            board.recordLabelRemoved(issueNumber, label);
        }

        synchronized int requestChanges() {
            return requestChanges;
        }
    }

    @Test
    void aBlockLabelFromTheGitHubAppBecomesAWaitingRequest() throws InterruptedException {
        CountingBoardUpdates updates = new CountingBoardUpdates();
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped();
        Worker worker = createWorker(agent, createConfiguration(2, Duration.ofSeconds(60)), updates);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(pageRequests.isRemembered(ISSUE, BLOCK_LABEL)).isTrue();
        assertThat(updates.requestChanges()).isEqualTo(1);
    }

    @Test
    void theLastIssueOfAStoppingFactoryTellsThePage() throws InterruptedException {
        CountingBoardUpdates updates = new CountingBoardUpdates();
        CountDownLatch phaseStarted = new CountDownLatch(1);
        CountDownLatch phaseMayEnd = new CountDownLatch(1);
        FakeAgentRunner agent = new FakeAgentRunner().then(request -> {
            phaseStarted.countDown();
            awaitQuietly(phaseMayEnd);
        });
        Worker worker = createWorker(agent, createConfiguration(2, Duration.ofSeconds(60)), updates);
        worker.pollOnce();
        awaitQuietly(phaseStarted);

        factorySwitch().requestStop();
        phaseMayEnd.countDown();
        waitForTheLoops();

        assertThat(worker.issuesInWork()).isEmpty();
        assertThat(updates.requestChanges()).isEqualTo(1);
    }

    @Test
    void anEnterLabelFromTheGitHubAppBecomesAWaitingRequest() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, ENTER_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(pageRequests.isRemembered(ISSUE, ENTER_LABEL)).isTrue();
    }

    @Test
    void anApproveLabelFromTheGitHubAppBecomesAWaitingRequest() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, APPROVE_LABEL);

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(pageRequests.isRemembered(ISSUE, APPROVE_LABEL)).isTrue();
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            assertThat(latch.await(TIME_BOUND.toSeconds(), TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The wait was interrupted", exception);
        }
    }

    @Test
    void continueStartsTheIssueAgain() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        worker.pollOnce();
        assertThat(liveSessions.closeCalls()).isEmpty();
        liveSessions.requestContinue(ISSUE);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.live()).isEmpty();
        assertThat(record.state()).isEqualTo("waits-for-approval");
        assertThat(liveSessions.closeCalls()).containsExactly(ISSUE);
        assertThat(liveSessions.isContinueRequested(ISSUE)).isFalse();
    }

    @Test
    void theLabelContinueEndsTheLiveConversation() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.live()).isEmpty();
        assertThat(record.state()).isEqualTo("waits-for-approval");
        assertThat(liveSessions.closeCalls()).containsExactly(ISSUE);
        assertThat(liveSessions.isContinueRequested(ISSUE)).isFalse();
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL);
    }

    @Test
    void theLabelContinueContinuesABlockedIssueWithItsWork() throws InterruptedException {
        blockTheIssueAfterItsWork();
        IssueRecord blocked = readRecord(ISSUE).orElseThrow();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("waits-for-approval");
        assertThat(record.sessionId()).isEqualTo(blocked.sessionId());
        assertThat(record.pullRequestNumber()).isEqualTo(blocked.pullRequestNumber()).isPresent();
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL);
    }

    @Test
    void theLabelContinueStaysWithoutAFreeSlotAndTheCardShowsWhy() throws InterruptedException {
        blockTheIssueAfterItsWork();
        writeAWaitForTheApprovalOnTheOtherIssue();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 1);

        worker.pollOnce();
        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("blocked");
        assertThat(gitHub.labelsOf(ISSUE)).contains(CONTINUE_LABEL);
        assertThat(findCard(board, ISSUE).orElseThrow().record().newestNote()).hasValueSatisfying(
                note -> assertThat(note).startsWith("The continue waits for a free slot of parallel-issues"));
    }

    @Test
    void theLabelContinueWaitsForTheStartOfAStoppedFactory() throws InterruptedException {
        blockTheIssueAfterItsWork();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);
        factorySwitch().requestStop();
        worker.pollOnce();
        Set<String> labelsWhileStopped = Set.copyOf(gitHub.labelsOf(ISSUE));
        Optional<String> noteWhileStopped = findCard(board, ISSUE).orElseThrow().record().newestNote();

        factorySwitch().start();
        worker.pollOnce();
        waitForTheLoops();

        assertThat(labelsWhileStopped).contains(CONTINUE_LABEL);
        assertThat(noteWhileStopped)
                .contains("The continue waits for the factory: the issue continues after you click Start.");
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL);
    }

    @Test
    void theLabelContinueGoesAwayWithoutEffectOnAnIssueThatWaitsForNoContinue() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        assertThat(liveSessions.isContinueRequested(ISSUE)).isFalse();
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL);
        assertThat(findCard(board, ISSUE).orElseThrow().labels()).doesNotContain(CONTINUE_LABEL);
    }

    @Test
    void theLabelContinueGoesAwayWhileAnActionRuns() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);

        worker.pollOnce();

        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL);
        assertThat(liveSessions.isContinueRequested(ISSUE)).isFalse();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        worker.pollOnce();
        waitForTheLoops();
    }

    @Test
    void theLabelBlockWinsOverTheLabelContinue() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();
        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("blocked");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL, BLOCK_LABEL);
    }

    @Test
    void theLabelBlockWinsAlsoWhenTheRemovalOfTheLabelContinueFails() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        gitHub.failTheNextRemovalOf(CONTINUE_LABEL);

        waitUntil(() -> {
            worker.pollOnce();
            return !gitHub.labelsOf(ISSUE).contains(CONTINUE_LABEL) && !gitHub.labelsOf(ISSUE).contains(BLOCK_LABEL);
        });
        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("blocked");
        assertThat(agent.requests()).hasSize(1);
        assertThat(liveSessions.continueCalls()).isEmpty();
    }

    @Test
    void theLabelEnterWinsAlsoWhenTheRemovalOfTheLabelContinueFails() throws InterruptedException {
        blockTheIssueAfterItsWork();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        gitHub.failTheNextRemovalOf(CONTINUE_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();
        worker.pollOnce();
        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL, ENTER_LABEL);
    }

    @Test
    void theLabelContinueContinuesABlockedIssueWithTheApiKey() throws InterruptedException {
        blockTheIssueAfterItsWork();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        LiveFiles liveFiles = new LiveFiles(new SameUserLiveFolder(temporaryDirectory.resolve("api-key-live")));
        liveFiles.install();
        workerLiveSessions = new UnavailableLiveSessions(liveFiles);

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL);
        assertThat(liveFiles.isContinueRequested(ISSUE)).isFalse();
    }

    @Test
    void theLabelContinueGoesAwayWithoutEffectOnABrokenRecord() throws InterruptedException {
        gitHub.addCommentBy(ISSUE, WORKER_LOGIN, BROKEN_STATUS_COMMENT);
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();
        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("blocked");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL);
        assertThat(liveSessions.continueCalls()).isEmpty();
    }

    @Test
    void twoLabelsContinueForOneFreeSlotContinueOnlyOneIssue() throws InterruptedException {
        blockTheIssueAfterItsWork();
        writeABlockedOtherIssue();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        gitHub.addLabel(OTHER_ISSUE, CONTINUE_LABEL);

        createWorker(new FakeAgentRunner(), 1).pollOnce();
        waitForTheLoops();

        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL);
        assertThat(gitHub.labelsOf(OTHER_ISSUE)).contains(CONTINUE_LABEL);
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().state()).isEqualTo("blocked");
        assertThat(findCard(board, OTHER_ISSUE).orElseThrow().record().newestNote()).hasValueSatisfying(
                note -> assertThat(note).startsWith("The continue waits for a free slot of parallel-issues"));
    }

    @Test
    void theLabelContinueWaitsAfterAFailedCheckOfAnotherIssue() throws InterruptedException {
        blockTheIssueAfterItsWork();
        writeAWaitForTheApprovalOnTheOtherIssue();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        gitHub.failTheCommentsOf(OTHER_ISSUE);

        createWorker(new FakeAgentRunner(), 1).pollOnce();
        waitForTheLoops();

        assertThat(gitHub.labelsOf(ISSUE)).contains(CONTINUE_LABEL);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("blocked");
    }

    private IssueRecord writeABlockedOtherIssue() {
        addLabeledIssue(OTHER_ISSUE);
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        IssueRecord inImplement = RecordStates.move(readRecord(OTHER_ISSUE).orElseThrow().withAgentSessionStarted(),
                "implement");
        IssueRecord blocked = RecordStates.move(inImplement, "blocked").withActionStarted();
        gitHub.editComment(blocked.statusCommentId().orElseThrow(),
                StatusComment.render(blocked, LIMITS, RecordStates.REVIEW_NAMES));
        return blocked;
    }

    @Test
    void theLabelStartAgainWinsOverTheLabelContinue() throws InterruptedException {
        blockTheIssueAfterItsWork();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);

        createWorker(new FakeAgentRunner(), 0).pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("prepare");
        assertThat(liveSessions.isContinueRequested(ISSUE)).isFalse();
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL, START_AGAIN_LABEL);
    }

    @Test
    void theLabelEnterWinsOverTheLabelContinue() throws InterruptedException {
        blockTheIssueAfterItsWork();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();
        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL, ENTER_LABEL);
    }

    @Test
    void theLabelContinueNeverApprovesTheMerge() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);

        worker.pollOnce();
        waitForTheLoops();
        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
    }

    @Test
    void aFailedRemovalOfTheLabelContinueKeepsTheRequestForTheNextPoll() throws InterruptedException {
        blockTheIssueAfterItsWork();
        gitHub.addLabel(ISSUE, CONTINUE_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);
        gitHub.failTheNextRemoveLabel();
        worker.pollOnce();
        String stateAfterTheFailure = readRecord(ISSUE).orElseThrow().state();

        worker.pollOnce();
        waitForTheLoops();

        assertThat(stateAfterTheFailure).isEqualTo("blocked");
        assertThat(liveSessions.continueCalls()).containsExactly(ISSUE);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(CONTINUE_LABEL);
    }

    @Test
    void anEndedSessionAddsANoteOnce() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        liveSessions.endSession(ISSUE);

        worker.pollOnce();
        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.notes()).filteredOn(ENDED_NOTE::equals).hasSize(1);
        assertThat(gitHub.editedBodies()).filteredOn(body -> body.contains(ENDED_NOTE)).hasSize(1);
        assertThat(readLiveLink()).isEmpty();
        assertThat(record.stage()).isEqualTo("waits-for-you");
        assertThat(record.state()).isEqualTo("live");
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        worker.pollOnce();
        assertThat(liveSessions.openCalls()).hasSize(2);
        assertThat(readLiveLink()).isPresent();
    }

    @Test
    void aRestartFindsTheOpenConversation() throws InterruptedException {
        enterTheWaitingIssue();
        Worker secondWorker = createWorker(new FakeAgentRunner(), 2);
        secondWorker.pollOnce();
        assertThat(readRecord(ISSUE).orElseThrow().notes()).doesNotContain(ENDED_NOTE);
        liveSessions.requestContinue(ISSUE);

        secondWorker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.live()).isEmpty();
        assertThat(record.state()).isEqualTo("waits-for-approval");
        assertThat(liveSessions.openCalls()).hasSize(1);
    }

    @Test
    void blockClosesTheLiveSession() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();
        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(liveSessions.closeCalls()).containsExactly(ISSUE);
        assertThat(liveSessions.isOpen(ISSUE)).isFalse();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.newestNote()).contains("The owner blocked the issue.");
        assertThat(record.live()).isEmpty();
        assertThat(record.notes()).doesNotContain(ENDED_NOTE);
        assertThat(environment.uncollectedCommand()).isEmpty();
    }

    @Test
    void aFailedCollectDoesNotStopTheBlock() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        environment.failEachCollect();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        worker.pollOnce();

        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("blocked");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(BLOCK_LABEL);
        assertThat(environment.uncollectedCommand()).contains(CommandType.LIVE_CONVERSATION);
    }

    @Test
    void aBlockAfterAContinueRequestKeepsTheIssueInTheBlockTarget() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        liveSessions.requestContinue(ISSUE);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        worker.pollOnce();

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.newestNote()).contains("The owner blocked the issue.");
        assertThat(liveSessions.isContinueRequested(ISSUE)).isFalse();
    }

    @Test
    void shutDownKeepsTheLiveSession() throws InterruptedException {
        runToTheMergeApproval();
        addLabeledIssue(8);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);

        assertThat(worker.shutDown(TIME_BOUND)).isTrue();

        assertThat(agent.stoppedIssues()).contains(8);
        assertThat(liveSessions.closeCalls()).isEmpty();
        assertThat(liveSessions.isOpen(ISSUE)).isTrue();
    }

    /** The implement phase waits until the test releases it, then changes a file. */
    private static FakeAgentRunner.Action changeFileAfter(CountDownLatch phaseStarted, CountDownLatch phaseMayEnd) {
        return request -> {
            phaseStarted.countDown();
            awaitQuietly(phaseMayEnd);
            Files.writeString(request.workingDirectory().resolve("work.txt"), "change in the phase\n");
        };
    }

    /** The owner continues the blocked issue: the record goes back to its previous state. */
    private void resumeTheBlockedIssue() {
        IssueRecord blocked = readRecord(ISSUE).orElseThrow();
        IssueRecord resumed = RecordStates.move(blocked, blocked.previousState().orElseThrow());
        gitHub.editComment(blocked.statusCommentId().orElseThrow(), StatusComment.render(resumed, LIMITS, RecordStates.REVIEW_NAMES));
    }

    /** The loop can still open the session at the first close, so only its end collects the files. */
    @Test
    void aBlockDuringTheEnterClosesTheNewSession() throws InterruptedException {
        CountDownLatch phaseStarted = new CountDownLatch(1);
        CountDownLatch phaseMayEnd = new CountDownLatch(1);
        Worker worker = createWorker(new FakeAgentRunner().then(changeFileAfter(phaseStarted, phaseMayEnd)), 2);
        worker.pollOnce();
        awaitQuietly(phaseStarted);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        worker.pollOnce();
        liveSessions.whenOpening(() -> {
            gitHub.addLabel(ISSUE, BLOCK_LABEL);
            worker.pollOnce();
        });

        phaseMayEnd.countDown();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(liveSessions.openCalls()).hasSize(1);
        assertThat(liveSessions.closeCalls()).hasSize(2);
        assertThat(environment.steps()).filteredOn("collect-LIVE_CONVERSATION issue-7"::equals).hasSize(1);
        assertThat(environment.uncollectedCommand()).isEmpty();
        assertThat(liveSessions.isOpen(ISSUE)).isFalse();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.newestNote()).contains("The owner blocked the issue.");
        assertThat(record.live()).isEmpty();
    }

    @Test
    void aBlockedEnterRequestDoesNotOpenALaterSession() throws InterruptedException {
        CountDownLatch phaseStarted = new CountDownLatch(1);
        CountDownLatch phaseMayEnd = new CountDownLatch(1);
        FakeAgentRunner agent = new FakeAgentRunner().then(changeFileAfter(phaseStarted, phaseMayEnd))
                .thenChangeFile();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        awaitQuietly(phaseStarted);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        worker.pollOnce();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        worker.pollOnce();
        // The action ends only after the block, so the enter request can never open a session before it.
        phaseMayEnd.countDown();
        waitUntil(() -> worker.issuesInWork().isEmpty()
                && readRecord(ISSUE).orElseThrow().stage().equals("blocked")
                && !gitHub.labelsOf(ISSUE).contains(BLOCK_LABEL));
        gitHub.removeLabel(ISSUE, ENTER_LABEL);
        resumeTheBlockedIssue();

        worker.pollOnce();
        waitForTheLoops();

        assertThat(liveSessions.openCalls()).isEmpty();
        assertThat(agent.requests()).hasSizeGreaterThan(1);
    }

    @Test
    void aLoopThatEndsWithAGitHubFailureForgetsTheEnterRequest() throws InterruptedException {
        CountDownLatch phaseStarted = new CountDownLatch(1);
        CountDownLatch phaseMayEnd = new CountDownLatch(1);
        FakeAgentRunner agent = new FakeAgentRunner().then(request -> {
            phaseStarted.countDown();
            awaitQuietly(phaseMayEnd);
            throw new GitHubException("GitHub answered 502 for GET /issues/7");
        }).thenChangeFile();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        awaitQuietly(phaseStarted);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        worker.pollOnce();
        gitHub.removeLabel(ISSUE, ENTER_LABEL);
        phaseMayEnd.countDown();
        waitUntil(() -> worker.issuesInWork().isEmpty());

        worker.pollOnce();
        waitForTheLoops();

        assertThat(liveSessions.openCalls()).isEmpty();
        assertThat(agent.requests()).hasSizeGreaterThan(1);
    }

    @Test
    void aGitHubFailureInTheEnterKeepsTheLabelForTheNextPoll() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);
        gitHub.failTheNextCommentEdit();

        worker.pollOnce();
        assertThat(gitHub.labelsOf(ISSUE)).contains(ENTER_LABEL);
        assertThat(liveSessions.isOpen(ISSUE)).isFalse();
        worker.pollOnce();

        assertThat(liveSessions.openCalls()).hasSize(2);
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
    }

    @Test
    void aFailedLabelRemovalAfterTheEnterRemovesTheLabelAtTheNextPoll() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);
        gitHub.failTheNextRemoveLabel();

        worker.pollOnce();
        assertThat(gitHub.labelsOf(ISSUE)).contains(ENTER_LABEL);
        worker.pollOnce();

        assertThat(liveSessions.openCalls()).hasSize(1);
        assertThat(liveSessions.isOpen(ISSUE)).isTrue();
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
    }

    @Test
    void doesNotContinueAfterAFailureWithAnOldContinueRequest() throws InterruptedException {
        enterTheWaitingIssue();
        liveSessions.failTheNextClose();
        liveSessions.requestContinue(ISSUE);
        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();
        IssueRecord blocked = readRecord(ISSUE).orElseThrow();

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(blocked.state()).isEqualTo("blocked");
        assertThat(blocked.previousState()).contains("merge");
        assertThat(blocked.live()).isEmpty();
        assertThat(liveSessions.isContinueRequested(ISSUE)).isFalse();
        assertThat(readRecord(ISSUE).orElseThrow()).isEqualTo(blocked);
    }

    @Test
    void continuesAfterAFailureWithANewContinueRequest() throws InterruptedException {
        enterTheWaitingIssue();
        liveSessions.failTheNextClose();
        liveSessions.requestContinue(ISSUE);
        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();
        liveSessions.requestContinue(ISSUE);

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.live()).isEmpty();
        assertThat(record.state()).isEqualTo("waits-for-approval");
        assertThat(liveSessions.isContinueRequested(ISSUE)).isFalse();
    }

    /** Another thread stops the worker, as the shutdown hook does. The action goes on after the stop. */
    private static void stopTheWorkerDuringTheAction(Worker worker) {
        new Thread(() -> worker.shutDown(TIME_BOUND), "test-shutdown").start();
        try {
            waitUntil(worker::isStopped);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The wait was interrupted", exception);
        }
    }

    @Test
    void aStopDuringTheOpenAfterAQuestionKeepsTheLiveRecord() throws InterruptedException {
        Worker worker = createWorker(new FakeAgentRunner().thenAskQuestion("Which greeting do you want?"), 2);
        liveSessions.whenOpening(() -> stopTheWorkerDuringTheAction(worker));

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(worker.isStopped()).isTrue();
        assertThat(liveSessions.isOpen(ISSUE)).isTrue();
        assertThat(readLiveLink()).contains("https://claude.ai/code/session_test" + ISSUE);
        assertThat(record.state()).isEqualTo("live");
    }

    @Test
    void aStopDuringTheContinueKeepsTheRecordAfterTheContinue() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        liveSessions.requestContinue(ISSUE);
        liveSessions.whenClosing(() -> stopTheWorkerDuringTheAction(worker));

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(worker.isStopped()).isTrue();
        assertThat(liveSessions.isOpen(ISSUE)).isFalse();
        assertThat(record.live()).isEmpty();
        assertThat(record.state()).isEqualTo("merge");
    }

    @Test
    void aShutDownAfterItsTimeoutInterruptsTheOpenOfASession() throws InterruptedException {
        CountDownLatch openStarted = new CountDownLatch(1);
        AtomicBoolean openInterrupted = new AtomicBoolean();
        Worker worker = createWorker(new FakeAgentRunner().thenAskQuestion("Which greeting do you want?"), 2);
        liveSessions.whenOpening(() -> {
            openStarted.countDown();
            try {
                Thread.sleep(TIME_BOUND.toMillis());
            } catch (InterruptedException exception) {
                openInterrupted.set(true);
                Thread.currentThread().interrupt();
            }
        });
        worker.pollOnce();
        awaitQuietly(openStarted);

        boolean loopsEnded = worker.shutDown(Duration.ofMillis(200));
        waitForTheLoops();

        assertThat(loopsEnded).isFalse();
        assertThat(openInterrupted).isTrue();
        assertThat(liveSessions.isOpen(ISSUE)).isFalse();
        assertThat(readRecord(ISSUE).orElseThrow().live()).isEmpty();
    }

    @Test
    void countsOneEntryAfterABlockDuringTheAction() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatFails()
                .thenChangeFile().thenApproveAllReviews().thenAssessRisk("medium", true);
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        worker.pollOnce();
        waitForTheLoops();
        IssueRecord blocked = readRecord(ISSUE).orElseThrow();
        liveSessions.requestContinue(ISSUE);

        createWorker(agent, 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(blocked.state()).isEqualTo("blocked");
        assertThat(blocked.entriesOf("implement")).isZero();
        assertThat(record.state()).isEqualTo("waits-for-approval");
        assertThat(record.entriesOf("implement")).isEqualTo(1);
        assertThat(liveSessions.isContinueRequested(ISSUE)).isFalse();
    }

    @Test
    void entersAtOnceAndOpensTheConversation() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("live");
        assertThat(record.previousState()).contains("merge");
        assertThat(readLiveLink()).contains("https://claude.ai/code/session_test" + ISSUE);
        assertThat(liveSessions.openCalls()).hasSize(1);
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(gitHub.stageOf(ISSUE)).contains("waits-for-you");
        assertThat(worker.issuesInWork()).isEmpty();
    }

    @Test
    void stopsTheActionOnEnterAndEntersOnTheKeptRecord() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatIsStopped();
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        gitHub.addLabel(ISSUE, ENTER_LABEL);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(agent.stoppedIssues()).contains(ISSUE);
        assertThat(record.state()).isEqualTo("live");
        assertThat(record.previousState()).contains("implement");
        assertThat(record.entriesOf("implement")).isZero();
        assertThat(record.agentSessionStarted()).isTrue();
        assertThat(readLiveLink()).contains("https://claude.ai/code/session_test" + ISSUE);
        assertThat(statusComments(ISSUE)).hasSize(1);
    }

    @Test
    void blocksTheIssueIntoTheBlockTarget() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.stage()).isEqualTo("blocked");
        assertThat(record.previousState()).contains("merge");
        assertThat(record.newestNote()).contains("The owner blocked the issue.");
        assertThat(gitHub.stageOf(ISSUE)).contains("blocked");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(BLOCK_LABEL);
    }

    @Test
    void doesNothingWhenTheIssueIsInTheBlockTargetAlready() throws InterruptedException {
        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();
        IssueRecord blocked = readRecord(ISSUE).orElseThrow();
        int editsBefore = gitHub.editedBodies().size();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);

        createWorker(new FakeAgentRunner(), 2).pollOnce();
        waitForTheLoops();

        assertThat(blocked.state()).isEqualTo("blocked");
        assertThat(blocked.newestNote()).hasValueSatisfying(note -> assertThat(note)
                .startsWith("An unexpected failure stopped the issue: "));
        assertThat(readRecord(ISSUE).orElseThrow()).isEqualTo(blocked);
        assertThat(gitHub.editedBodies()).hasSize(editsBefore);
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(BLOCK_LABEL);
    }

    @Test
    void movesAnUnexpectedFailureToTheBlockTarget() throws InterruptedException {
        Worker worker = createWorker(new FakeAgentRunner(), 2);

        worker.pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.stage()).isEqualTo("blocked");
        assertThat(record.previousState()).contains("implement");
        assertThat(record.newestNote()).hasValueSatisfying(note -> assertThat(note)
                .startsWith("An unexpected failure stopped the issue: java.lang.IllegalStateException: "));
    }

    @Test
    void startsAgainOnlyFromTheBlockTarget() throws InterruptedException {
        runToTheMergeApproval();
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        worker.pollOnce();
        IssueRecord waiting = readRecord(ISSUE).orElseThrow();
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        worker.pollOnce();
        gitHub.addLabel(ISSUE, START_AGAIN_LABEL);

        worker.pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(waiting.state()).isEqualTo("waits-for-approval");
        assertThat(waiting.newestNote())
                .contains("Start again has no effect: it works only on a Blocked issue without a live conversation.");
        assertThat(record.state()).isEqualTo("prepare");
        assertThat(record.stage()).isEqualTo("queued");
        assertThat(record.entries()).isEmpty();
        assertThat(record.previousState()).contains("prepare");
        assertThat(gitHub.labelsOf(ISSUE)).doesNotContain(START_AGAIN_LABEL, BLOCK_LABEL);
    }

    /** The default branch gets a .factory with this build command. */
    private Worker createWorkerWithBuild(FakeAgentRunner agent, String newBuildCommand) {
        buildCommand = newBuildCommand;
        return createWorker(agent, 2);
    }

    /** Another factory takes the issue: its account becomes the only assignee. */
    private void reassignToAlice() {
        gitHub.unassign(ISSUE, WORKER_LOGIN);
        gitHub.assignBy(ISSUE, ALICE);
    }

    private void reassignToTheWorker() {
        gitHub.unassign(ISSUE, ALICE);
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
    }

    private List<IssueComment> stopComments(int issueNumber) {
        return gitHub.commentsOf(issueNumber).stream()
                .filter(comment -> comment.body().startsWith(STOP_COMMENT_START))
                .toList();
    }

    /** The factory of alice wrote this record on the issue. */
    private void addRecordOfAlice(IssueRecord record) {
        gitHub.addCommentBy(ISSUE, ALICE, StatusComment.render(record, LIMITS, RecordStates.REVIEW_NAMES));
    }

    /** The issue had the assignee alice once, and has it no longer. */
    private void recordAnEarlierAssignmentOfAlice() {
        gitHub.assignBy(ISSUE, ALICE);
        gitHub.unassign(ISSUE, ALICE);
    }

    /** The factory of alice pushed the branch of the issue to the target repository: origin and GitHub. */
    private String pushTheBranchOfAlice() {
        Path aliceClone = temporaryDirectory.resolve("alice");
        run(temporaryDirectory, "clone", "-q", temporaryDirectory.resolve("origin.git").toString(),
                aliceClone.toString());
        run(aliceClone, "config", "user.name", "Alice");
        run(aliceClone, "config", "user.email", "alice@example.com");
        run(aliceClone, "checkout", "-q", "-b", WorkspaceLayout.branch(ISSUE));
        commitFile(aliceClone, "alice.txt", "alice\n", "Change of the factory of alice");
        run(aliceClone, "push", "-q", "origin", WorkspaceLayout.branch(ISSUE));
        run(aliceClone, "push", "-q", temporaryDirectory.resolve("github.git").toString(),
                WorkspaceLayout.branch(ISSUE));
        String pushedCommit = run(aliceClone, "rev-parse", "HEAD").trim();
        gitHub.addBranchHead(WorkspaceLayout.branch(ISSUE), pushedCommit);
        return pushedCommit;
    }

    @Test
    void pollAssignsAnIssueWithoutAssignee() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
        assertThat(readRecord(ISSUE)).isPresent();
    }

    @Test
    void leavesANewIssueWithoutAssigneeUntouched() {
        Worker worker = createWorkerForAssignedIssues();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).isEmpty();
        assertThat(gitHub.commentsOf(ISSUE)).isEmpty();
        assertThat(gitHub.stageOf(ISSUE)).isEmpty();
        assertThat(findCard(board, ISSUE)).isEmpty();
    }

    @Test
    void takesTheIssueAfterTheAssignmentToTheWorker() {
        Worker worker = createWorkerForAssignedIssues();
        worker.pollOnce();
        gitHub.assignBy(ISSUE, WORKER_LOGIN);

        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isPresent();
        assertThat(findCard(board, ISSUE)).isPresent();
    }

    @Test
    void assignsAStartedIssueAgainWhenItLosesItsAssignee() {
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        Worker worker = createWorkerForAssignedIssues();
        worker.pollOnce();
        gitHub.unassign(ISSUE, WORKER_LOGIN);

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
        assertThat(findCard(board, ISSUE)).isPresent();
    }

    @Test
    void assignsAndBlocksAnUnassignedIssueWithABrokenRecord() {
        gitHub.addCommentBy(ISSUE, WORKER_LOGIN, BROKEN_STATUS_COMMENT);
        Worker worker = createWorkerForAssignedIssues();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("blocked");
    }

    @Test
    void leavesAnUnassignedIssueOfAnEarlierFactoryUntouched() {
        recordAnEarlierAssignmentOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review"));
        Worker worker = createWorkerForAssignedIssues();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).isEmpty();
        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(statusComments(ISSUE)).hasSize(1);
    }

    @Test
    void anIssueThatBecomesNewAgainFreesItsSlot() throws InterruptedException {
        runToTheMergeApproval();
        Worker worker = createWorkerForAssignedIssues();
        worker.pollOnce();
        assertThat(worker.countUsedSlots()).isEqualTo(1);
        gitHub.deleteCommentsOf(ISSUE);
        gitHub.unassign(ISSUE, WORKER_LOGIN);

        worker.pollOnce();

        assertThat(worker.countUsedSlots()).isZero();
        assertThat(findCard(board, ISSUE)).isEmpty();
    }

    @Test
    void leavesAnUnassignedIssueWhenItsCommentsCannotBeRead() {
        gitHub.failTheCommentsOf(ISSUE);
        Worker worker = createWorkerForAssignedIssues();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).isEmpty();
        assertThat(findCard(board, ISSUE)).isEmpty();
    }

    @Test
    void leavesTheRequestLabelsOfANewIssueWithoutAssignee() {
        gitHub.addLabel(ISSUE, BLOCK_LABEL);
        gitHub.addLabel(ISSUE, ENTER_LABEL);
        Worker worker = createWorkerForAssignedIssues();

        worker.pollOnce();

        assertThat(gitHub.labelsOf(ISSUE)).contains(BLOCK_LABEL, ENTER_LABEL);
        assertThat(gitHub.commentsOf(ISSUE)).isEmpty();
        assertThat(gitHub.assigneesOf(ISSUE)).isEmpty();
    }

    @Test
    void aStoppedFactoryDoesNotAssignANewIssue() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        factorySwitch().requestStop();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).isEmpty();
        assertThat(gitHub.commentsOf(ISSUE)).isEmpty();
    }

    @Test
    void aStoppedFactoryDoesNotTakeOverANewIssueOfAnEarlierOwner() {
        recordAnEarlierAssignmentOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review"));
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        factorySwitch().requestStop();

        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(statusComments(ISSUE)).hasSize(1);
    }

    @Test
    void aStoppedFactoryAssignsAgainAnIssueWithItsRecord() {
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        gitHub.unassign(ISSUE, WORKER_LOGIN);
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        factorySwitch().requestStop();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
        assertThat(findCard(board, ISSUE)).isPresent();
    }

    @Test
    void aStoppedFactoryAssignsAgainAnIssueWithABrokenRecord() {
        gitHub.addCommentBy(ISSUE, WORKER_LOGIN, BROKEN_STATUS_COMMENT);
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        factorySwitch().requestStop();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
    }

    @Test
    void pollLeavesAnIssueOfAnotherAccount() {
        addLabeledIssue(OTHER_ISSUE);
        gitHub.assignBy(OTHER_ISSUE, ALICE);
        Worker worker = createWorker(new FakeAgentRunner(), 0);

        worker.pollOnce();

        assertThat(gitHub.commentsOf(OTHER_ISSUE)).isEmpty();
        assertThat(gitHub.stageLabelsOf(OTHER_ISSUE)).isEmpty();
        assertThat(gitHub.assigneesOf(OTHER_ISSUE)).containsExactly(ALICE);
        assertThat(findCard(board, OTHER_ISSUE)).isEmpty();
        assertThat(findCard(board, ISSUE)).isPresent();
    }

    @Test
    void runningActionEndsWhenTheAssigneeChanges() throws InterruptedException {
        Path buildStarted = temporaryDirectory.resolve("build-started");
        CountDownLatch pollSawTheNewAssignee = new CountDownLatch(1);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeFileAnd(() -> {
            reassignToAlice();
            awaitQuietly(pollSawTheNewAssignee);
        });
        Worker worker = createWorkerWithBuild(agent, "touch " + buildStarted);
        worker.pollOnce();
        waitUntil(() -> gitHub.assigneesOf(ISSUE).contains(ALICE));

        worker.pollOnce();
        pollSawTheNewAssignee.countDown();
        waitForTheLoops();

        assertThat(agent.requests()).hasSize(1);
        assertThat(agent.stoppedIssues()).isEmpty();
        assertThat(buildStarted).doesNotExist();
        assertThat(readRecord(ISSUE).orElseThrow().handOver()).contains(HandOver.RELEASED);
        assertThat(stopComments(ISSUE)).hasSize(1);
        assertThat(worker.issuesInWork()).isEmpty();
    }

    @Test
    void buildPushRefusedEndsTheLoopWithoutABlock() throws InterruptedException, IOException {
        Path buildStarted = temporaryDirectory.resolve("build-started");
        Path buildMayEnd = temporaryDirectory.resolve("build-may-end");
        String waitingBuild = "touch " + buildStarted + "; while [ ! -f " + buildMayEnd + " ]; do sleep 0.05; done";
        Worker worker = createWorkerWithBuild(new FakeAgentRunner().thenChangeFile(), waitingBuild);
        worker.pollOnce();
        waitUntil(() -> Files.exists(buildStarted));

        reassignToAlice();
        Files.createFile(buildMayEnd);
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isNotEqualTo("blocked");
        assertThat(record.handOver()).contains(HandOver.RELEASED);
        assertThat(gitHub.pullRequests()).isEmpty();
        assertThat(stopComments(ISSUE)).hasSize(1);
    }

    @Test
    void actionResultAfterTheLossDoesNotChangeTheStageLabel() throws InterruptedException {
        CountDownLatch pollSawTheNewAssignee = new CountDownLatch(1);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeFileAnd(() -> {
            reassignToAlice();
            gitHub.setStage(gitHub.issue(ISSUE), "waits-for-you");
            awaitQuietly(pollSawTheNewAssignee);
        });
        Worker worker = createWorker(agent, 2);
        worker.pollOnce();
        waitUntil(() -> gitHub.assigneesOf(ISSUE).contains(ALICE));
        Set<String> stageLabelsOfTheNewOwner = gitHub.stageLabelsOf(ISSUE);

        worker.pollOnce();
        pollSawTheNewAssignee.countDown();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().handOver()).contains(HandOver.RELEASED);
        assertThat(gitHub.stageLabelsOf(ISSUE)).isEqualTo(stageLabelsOfTheNewOwner);
    }

    @Test
    void losingBuildDoesNotRemoveTheApprovalOfTheNewOwner() throws InterruptedException, IOException {
        Path buildStarted = temporaryDirectory.resolve("build-started");
        Path buildMayEnd = temporaryDirectory.resolve("build-may-end");
        String waitingBuild = "touch " + buildStarted + "; while [ ! -f " + buildMayEnd + " ]; do sleep 0.05; done";
        Worker worker = createWorkerWithBuild(new FakeAgentRunner().thenChangeFile(), waitingBuild);
        worker.pollOnce();
        waitUntil(() -> Files.exists(buildStarted));

        reassignToAlice();
        gitHub.addLabel(ISSUE, APPROVE_LABEL);
        Files.createFile(buildMayEnd);
        waitForTheLoops();

        assertThat(gitHub.labelsOf(ISSUE)).contains(APPROVE_LABEL);
        assertThat(readRecord(ISSUE).orElseThrow().handOver()).contains(HandOver.RELEASED);
    }

    @Test
    void liveSessionStaysOpenWhenTheAssigneeChanges() throws InterruptedException {
        Worker worker = enterTheWaitingIssue();
        reassignToAlice();

        worker.pollOnce();
        liveSessions.requestContinue(ISSUE);
        worker.pollOnce();
        waitForTheLoops();

        assertThat(liveSessions.isOpen(ISSUE)).isTrue();
        assertThat(liveSessions.closeCalls()).isEmpty();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("live");
        assertThat(stopComments(ISSUE)).hasSize(1);
    }

    @Test
    void newOwnerContinuesFromThePushedBranch() throws InterruptedException {
        String pushedCommit = pushTheBranchOfAlice();
        recordAnEarlierAssignmentOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review")
                .withIssueTextHash(IssueText.computeHash(gitHub.issue(ISSUE))));
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        FakeAgentRunner agent = new FakeAgentRunner().thenApproveAllReviews().thenAssessRisk("medium", true);

        createWorker(agent, 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(git.headCommit(worktree())).isEqualTo(pushedCommit);
        assertThat(record.state()).isEqualTo("waits-for-approval");
    }

    @Test
    void newOwnerWaitsForTheOwnerWhenTheIssueTextChanged() throws InterruptedException {
        pushTheBranchOfAlice();
        recordAnEarlierAssignmentOfAlice();
        String acceptedTextHash = IssueText.computeHash(gitHub.issue(ISSUE));
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review")
                .withIssueTextHash(acceptedTextHash));
        gitHub.editIssue(ISSUE, "Change the greeting 7", "Change the greeting to hello.");
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        FakeAgentRunner agent = new FakeAgentRunner().thenApproveAllReviews().thenAssessRisk("medium", true);

        createWorker(agent, 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(agent.requests()).isEmpty();
        assertThat(record.stage()).isEqualTo("waits-for-you");
        assertThat(record.state()).isEqualTo("text-changed");
    }

    @Test
    void newOwnerWaitsForTheOwnerWhenTheEarlierRecordHasNoTextHash() throws InterruptedException {
        recordAnEarlierAssignmentOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review"));
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeFile();

        createWorker(agent, 2).pollOnce();
        waitForTheLoops();

        assertThat(agent.requests()).isEmpty();
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("text-changed");
    }

    @Test
    void newOwnerKeepsABlock() throws InterruptedException {
        recordAnEarlierAssignmentOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "blocked")
                .withNewestNote("The owner blocked the issue."));
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        FakeAgentRunner agent = new FakeAgentRunner();

        createWorker(agent, 2).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.stage()).isEqualTo("blocked");
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void factoryThatComesBackContinuesAsANewOwner() throws InterruptedException {
        runToTheMergeApproval();
        reassignToAlice();
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        assertThat(readRecord(ISSUE).orElseThrow().handOver()).contains(HandOver.RELEASED);
        reassignToTheWorker();

        createWorker(new FakeAgentRunner(), 1).pollOnce();
        waitForTheLoops();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.handOver()).contains(HandOver.CONTINUES_PUSHED_BRANCH);
        assertThat(record.pullRequestNumber()).contains(gitHub.pullRequests().getFirst().number());
    }

    @Test
    void factoryThatComesBackWhileOffContinuesThePushedBranch() throws InterruptedException {
        createWorker(new FakeAgentRunner().thenChangeFile().thatFails(), 2).pollOnce();
        waitForTheLoops();
        assertThat(readRecord(ISSUE).orElseThrow().handOver()).isEmpty();
        reassignToAlice();
        String pushedCommit = pushTheBranchOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review")
                .withIssueTextHash(IssueText.computeHash(gitHub.issue(ISSUE))));
        reassignToTheWorker();

        createWorker(new FakeAgentRunner(), 0).pollOnce();
        assertThat(readRecord(ISSUE).orElseThrow().handOver()).contains(HandOver.CONTINUES_PUSHED_BRANCH);
        createWorker(new FakeAgentRunner().thenApproveAllReviews().thenAssessRisk("medium", true), 2).pollOnce();
        waitForTheLoops();

        assertThat(git.headCommit(worktree())).isEqualTo(pushedCommit);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("waits-for-approval");
    }

    @Test
    void secondPollAfterTheTakeOverDoesNotTakeOverAgain() {
        recordAnEarlierAssignmentOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review"));
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        IssueRecord afterTheTakeOver = readRecord(ISSUE).orElseThrow();
        int statusCommentsAfterTheTakeOver = statusComments(ISSUE).size();

        createWorker(new FakeAgentRunner(), 0).pollOnce();

        assertThat(readRecord(ISSUE)).contains(afterTheTakeOver);
        assertThat(statusComments(ISSUE)).hasSize(statusCommentsAfterTheTakeOver);
    }

    @Test
    void strangerStatusCommentDoesNotStartATakeOver() {
        gitHub.addCommentBy(ISSUE, "mallory", StatusComment.render(
                RecordStates.move(RecordStates.queued(ISSUE), "blocked"), LIMITS, RecordStates.REVIEW_NAMES));

        createWorker(new FakeAgentRunner(), 0).pollOnce();

        IssueRecord record = readRecord(ISSUE).orElseThrow();
        assertThat(record.stage()).isEqualTo("queued");
        assertThat(record.state()).isEqualTo("prepare");
        assertThat(record.handOver()).isEmpty();
        assertThat(record.notes()).noneMatch(note -> note.contains("earlier owner"));
    }

    @Test
    void noActionStartsAfterTheAssigneeChangesBetweenPolls() throws InterruptedException {
        Path buildStarted = temporaryDirectory.resolve("build-started");
        gitHub.whenACommentEditContains("\"state\":\"build\"", this::reassignToAlice);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeFile();
        Worker worker = createWorkerWithBuild(agent, "touch " + buildStarted);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(agent.requests()).hasSize(1);
        assertThat(buildStarted).doesNotExist();
        assertThat(readRecord(ISSUE).orElseThrow().handOver()).contains(HandOver.RELEASED);
        assertThat(stopComments(ISSUE)).hasSize(1);
    }

    @Test
    void aPollDuringTheReleaseWritesTheReleaseOnce() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeFileAnd(this::reassignToAlice);
        Worker worker = createWorker(agent, 2);
        gitHub.whenACommentEditContains("\"handOver\":\"RELEASED\"", worker::pollOnce);

        worker.pollOnce();
        waitForTheLoops();

        assertThat(readRecord(ISSUE).orElseThrow().handOver()).contains(HandOver.RELEASED);
        assertThat(stopComments(ISSUE)).hasSize(1);
    }

    @Test
    void claimFailureSkipsOnlyThatIssue() throws InterruptedException {
        addLabeledIssue(3);
        gitHub.whenAssigning(() -> {
            throw new GitHubException("GitHub answered 502 for POST /issues/3/assignees");
        });
        FakeAgentRunner agent = new FakeAgentRunner().thenWaitForStop().thatFails();
        Worker worker = createWorker(agent, 2);

        worker.pollOnce();

        assertThat(worker.issuesInWork()).containsExactly(ISSUE);
        assertThat(readRecord(3)).isEmpty();
        waitUntil(() -> agent.waitingPhaseCount() == 1);
        agent.stopPhase(ISSUE);
        waitForTheLoops();
    }
}

