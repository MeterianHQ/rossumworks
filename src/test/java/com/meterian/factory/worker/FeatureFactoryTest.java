package com.meterian.factory.worker;

import com.meterian.factory.workflow.LiveFileCollector;
import com.meterian.factory.environment.SameUserEnvironment;
import com.meterian.factory.environment.IssueEnvironment;
import static com.meterian.factory.testing.DefinitionCommits.builtInWithBuild;
import static com.meterian.factory.testing.DefinitionCommits.commitDefinition;
import static com.meterian.factory.testing.DefinitionCommits.mainFileFor;
import static com.meterian.factory.testing.TemporaryRepository.commitFile;
import static com.meterian.factory.testing.TemporaryRepository.createBare;
import static com.meterian.factory.testing.TemporaryRepository.createClone;
import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.board.BoardState;
import com.meterian.factory.board.CollectionSwitch;
import com.meterian.factory.board.FactorySwitch;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.build.BuildRunner;
import com.meterian.factory.configuration.ClaudeSettings;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.configuration.WorkerLimits;
import com.meterian.factory.definition.DefinitionSource;
import com.meterian.factory.definition.DefinitionVersion;
import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.definition.GitDefinitionVersions;
import com.meterian.factory.feature.FeatureDefinitionSource;
import com.meterian.factory.git.Gatekeeper;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.ProcessGit;
import com.meterian.factory.github.IssueComment;
import com.meterian.factory.ownership.GitHubOwnershipGuard;
import com.meterian.factory.ownership.LostIssues;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.LivePlace;
import com.meterian.factory.state.LiveSession;
import com.meterian.factory.state.StatusComment;
import com.meterian.factory.testing.CollectedEvents;
import com.meterian.factory.testing.FakeAgentRunner;
import com.meterian.factory.testing.FakeGitHubClient;
import com.meterian.factory.testing.FakeLiveSessions;
import com.meterian.factory.testing.RecordStates;
import com.meterian.factory.usage.ContextTracker;
import com.meterian.factory.usage.UsageTracker;
import com.meterian.factory.workflow.IssueWorkflow;
import com.meterian.factory.workflow.PageRequests;
import com.meterian.factory.workflow.RetrySettings;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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

/** A normal factory and a feature factory of the same user, on one repository. */
class FeatureFactoryTest {

    private static final int FEATURE_ISSUE = 170;
    private static final int SUB_ISSUE = 7;
    private static final int OTHER_ISSUE = 8;
    private static final FeatureTarget FEATURE = new FeatureTarget(FEATURE_ISSUE, "feature/isolation");
    private static final String WORKER_LOGIN = "factory-bot";
    private static final String FACTORY_LABEL = "factory";
    private static final String FEATURE_LABEL = "factory:feature";
    private static final String BUILD_COMMAND = "true";
    private static final String CLOSED_FEATURE_WARNING = "The feature issue #170 is closed, or it does not have the"
            + " label factory:feature. The factory starts no action.";
    private static final RepositoryName REPOSITORY = new RepositoryName("MeterianHQ", "sample");
    private static final FeatureTarget OTHER_FEATURE_BRANCH = new FeatureTarget(FEATURE_ISSUE, "feature/other");
    private static final String ISSUE_BRANCH = "factory/issue-7";
    private static final String START_AGAIN_LABEL = "factory:start-again";
    private static final String ENTER_LABEL = "factory:enter";
    private static final String CONTINUE_LABEL = "factory:continue";
    private static final String CLOSED_NOTE = "The factory closed the issue after the merge.";
    private static final String MERGED_ALREADY_NOTE = "The change of this issue is merged already, so the factory"
            + " does no more work on it. Create a new issue for more work.";
    private static final String BLOCK_NOTE_START = "This issue started for another target branch.";
    private static final String BLOCK_NOTE = "This issue started for another target branch. To start it again for "
            + "`feature/isolation`, delete the branch `factory/issue-7` on GitHub, and then add the label "
            + "`factory:start-again`.";
    private static final String EARLIER_OWNER = "alice";
    private static final String MISSING_VERSION = "local:" + "0".repeat(64);
    private static final Duration TIME_BOUND = Duration.ofSeconds(30);
    /** A static reference: the logging framework keeps only a weak reference to a logger. */
    private static final Logger WORKER_LOGGER = Logger.getLogger(Worker.class.getName());

    @TempDir
    Path temporaryDirectory;

    private final Git git = new ProcessGit();
    private final FakeGitHubClient gitHub = new FakeGitHubClient();
    private final List<ExecutorService> executors = new ArrayList<>();
    private Path githubRepository;

    /** A worker with its own board. The factories share only GitHub. */
    private record Factory(Worker worker, BoardState board, FakeLiveSessions liveSessions,
                           FactorySwitch factorySwitch, PageRequests pageRequests) {

        private void pollAndFinishTheWork() throws InterruptedException {
            worker.pollOnce();
            finishTheWork();
        }

        private void finishTheWork() throws InterruptedException {
            waitUntil(() -> worker.issuesInWork().isEmpty());
        }

        private List<Integer> findCardNumbers() {
            return board.snapshot().cards().stream().map(IssueCard::issueNumber).toList();
        }
    }

    /** The tests cause the failures on purpose, so the log of the worker is only noise. */
    @BeforeAll
    static void silenceTheWorkerLog() {
        WORKER_LOGGER.setLevel(Level.OFF);
    }

    @BeforeEach
    void createRepositoryAndIssues() {
        githubRepository = createBare(temporaryDirectory.resolve("github.git"));
        Path person = createClone(githubRepository, temporaryDirectory.resolve("person"));
        commitDefinition(person, mainFileFor(BUILD_COMMAND));
        run(person, "push", "-q", "origin", "main:" + FEATURE.branch());
        gitHub.setAuthenticatedLogin(WORKER_LOGIN);
        gitHub.readPullRequestHeadsFrom(githubRepository);
        gitHub.addIssue(FEATURE_ISSUE, "Isolate the workers", "The parent of the sub-issues.");
        gitHub.addLabel(FEATURE_ISSUE, FEATURE_LABEL);
        addLabeledIssue(SUB_ISSUE);
        gitHub.setParent(SUB_ISSUE, FEATURE_ISSUE);
        addLabeledIssue(OTHER_ISSUE);
    }

    @AfterEach
    void stopTheExecutors() throws InterruptedException {
        for (ExecutorService executor : executors) {
            executor.shutdownNow();
            executor.awaitTermination(TIME_BOUND.toSeconds(), TimeUnit.SECONDS);
        }
    }

    private void addLabeledIssue(int number) {
        gitHub.addIssue(number, "Change the greeting " + number, "The greeting must change.");
        gitHub.addLabel(number, FACTORY_LABEL);
    }

    private FactoryConfiguration createNormalConfiguration() {
        Path workDirectory = temporaryDirectory.resolve("work");
        return new FactoryConfiguration(REPOSITORY, workDirectory, workDirectory.resolve("gatekeeper.git"),
                workDirectory.resolve("live"), new WorkerLimits(2, Duration.ofSeconds(60), 0.90), Map.of(),
                IsolationMode.SAME_USER, ClaudeSettings.createDefaults(), Optional.empty(),
                FactoryConfiguration.DEFAULT_TERMINAL_COMMAND, false);
    }

    private Factory createNormalFactory(FakeAgentRunner agent) {
        FactoryConfiguration configuration = createNormalConfiguration();
        return createFactory(agent, configuration, createDefinitions(configuration));
    }

    private Factory createFeatureFactory(FakeAgentRunner agent) {
        return createFeatureFactory(agent, FEATURE);
    }

    private Factory createFeatureFactory(FakeAgentRunner agent, FeatureTarget feature) {
        FactoryConfiguration configuration = createNormalConfiguration().forFeature(feature);
        return createFactory(agent, configuration,
                new FeatureDefinitionSource(createDefinitions(configuration), feature.branch()));
    }

    private DefinitionSource createDefinitions(FactoryConfiguration configuration) {
        return new GitDefinitionVersions(git, configuration.cloneDirectory(), "main",
                builtInWithBuild(BUILD_COMMAND));
    }

    private Factory createFactory(FakeAgentRunner agent, FactoryConfiguration configuration,
                                  DefinitionSource definitions) {
        createCloneAndGatekeeper(configuration);
        WorkspaceLayout layout = new WorkspaceLayout(configuration.workDirectory());
        BoardState board = new BoardState(Clock.systemUTC());
        IssueEnvironment environment = new SameUserEnvironment(temporaryDirectory.resolve("claude-home"),
                configuration.liveDirectory(), System.getenv());
        BuildRunner buildRunner = new BuildRunner(environment);
        FakeLiveSessions liveSessions = new FakeLiveSessions();
        PageRequests pageRequests = new PageRequests(Clock.systemUTC());
        LostIssues lostIssues = new LostIssues();
        IssueWorkflow workflow = new IssueWorkflow(configuration, gitHub, git, agent, definitions, buildRunner,
                Duration.ZERO, new UsageTracker(0.90, Clock.systemUTC()), layout, WORKER_LOGIN, liveSessions, board,
                new ContextTracker(), pageRequests, RetrySettings.defaults(),
                new GitHubOwnershipGuard(gitHub, WORKER_LOGIN), lostIssues, CollectedEvents.discarded(), environment);
        FactorySwitch factorySwitch = new FactorySwitch(configuration.workDirectory());
        ExecutorService executor = Executors.newFixedThreadPool(configuration.limits().parallelIssues());
        executors.add(executor);
        Worker worker = new Worker(configuration, gitHub, workflow, definitions,
                new PhaseStopper(agent, buildRunner, layout, liveSessions, new LiveFileCollector(environment)), pageRequests, WORKER_LOGIN, executor,
                liveSessions, Clock.systemUTC(), board, factorySwitch,
                new CollectionSwitch(configuration.workDirectory()), lostIssues, CollectedEvents.discarded(),
                environment.resultFiles());
        return new Factory(worker, board, liveSessions, factorySwitch, pageRequests);
    }

    private void createCloneAndGatekeeper(FactoryConfiguration configuration) {
        Path clone = configuration.cloneDirectory();
        if (!Files.exists(clone)) {
            run(temporaryDirectory, "clone", "-q", githubRepository.toString(), clone.toString());
        }
        run(clone, "config", "user.name", "Factory Test");
        run(clone, "config", "user.email", "factory-test@example.com");
        Path gatekeeper = configuration.gatekeeperDirectory();
        Gatekeeper.ensure(gatekeeper, REPOSITORY.sshUrl());
        // The gatekeeper forwards to the local "github" repository, not to the network.
        run(gatekeeper, "config", "url." + githubRepository + ".insteadOf", REPOSITORY.sshUrl());
    }

    private static FakeAgentRunner createAgentForOneIssue() {
        return new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("low", true);
    }

    private static FakeAgentRunner createAgentThatNeedsAnApproval() {
        return new FakeAgentRunner().thenChangeFile().thenApproveAllReviews().thenAssessRisk("high", false);
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        Instant deadline = Instant.now().plus(TIME_BOUND);
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).isBefore(deadline);
            Thread.sleep(20);
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            assertThat(latch.await(TIME_BOUND.toSeconds(), TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The wait was interrupted", exception);
        }
    }

    private Optional<IssueRecord> readRecord(int issueNumber) {
        return StatusComment.findRecord(gitHub.commentsOf(issueNumber), WORKER_LOGIN);
    }

    private List<IssueComment> findStatusComments(int issueNumber) {
        return gitHub.commentsOf(issueNumber).stream()
                .filter(comment -> comment.body().contains("<!-- factory-record")).toList();
    }

    /** The issue has a pull request to main, and it waits for the approval of the merge. */
    private void startTheIssueInTheNormalFactory() throws InterruptedException {
        gitHub.removeLabel(OTHER_ISSUE, FACTORY_LABEL);
        gitHub.removeParent(SUB_ISSUE);
        createNormalFactory(createAgentThatNeedsAnApproval()).pollAndFinishTheWork();
        assertThatTheIssueWaitsForTheApproval();
    }

    /** The issue has a pull request to the feature branch, and it waits for the approval of the merge. */
    private void startTheIssueInTheFeatureFactory() throws InterruptedException {
        gitHub.removeLabel(OTHER_ISSUE, FACTORY_LABEL);
        createFeatureFactory(createAgentThatNeedsAnApproval()).pollAndFinishTheWork();
        assertThatTheIssueWaitsForTheApproval();
    }

    private void assertThatTheIssueWaitsForTheApproval() {
        IssueRecord record = readRecord(SUB_ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("waits-for-approval");
        assertThat(record.pullRequestNumber()).isPresent();
    }

    private void moveTheIssueIntoTheFeature() {
        gitHub.setParent(SUB_ISSUE, FEATURE_ISSUE);
    }

    private void writeRecordOf(String login, IssueRecord record) {
        gitHub.addCommentBy(SUB_ISSUE, login, StatusComment.render(record, Map.of(), RecordStates.REVIEW_NAMES));
    }

    private static IssueRecord createRecordWithoutAVersionThatLoads(String state) {
        return RecordStates.queued(SUB_ISSUE).withMove(state, Optional.of(ActionType.CODING), "in-progress")
                .withDefinitionVersion(MISSING_VERSION);
    }

    private void assertThatTheIssueIsBlockedWith(String note) {
        IssueRecord record = readRecord(SUB_ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("blocked");
        assertThat(record.action()).isEmpty();
        assertThat(record.newestNote()).contains(note);
        assertThat(gitHub.stageOf(SUB_ISSUE)).contains("blocked");
    }

    private void assertThatTheIssueEndsWithoutABlock() {
        IssueRecord record = readRecord(SUB_ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("done");
        assertThat(record.notes()).noneMatch(note -> note.startsWith(BLOCK_NOTE_START));
    }

    private void assertThatTheIssueIsUntouched(int issueNumber) {
        assertThat(gitHub.commentsOf(issueNumber)).isEmpty();
        assertThat(gitHub.assigneesOf(issueNumber)).isEmpty();
        assertThat(gitHub.stageLabelsOf(issueNumber)).isEmpty();
    }

    /** Runs the change and one poll while the agent works on the sub-issue. Then the action ends. */
    private void changeGitHubDuringTheCoding(Factory factory, FakeAgentRunner agent, Runnable change)
            throws InterruptedException {
        CountDownLatch codingStarted = new CountDownLatch(1);
        CountDownLatch codingMayEnd = new CountDownLatch(1);
        agent.thenChangeFileAnd(() -> {
            codingStarted.countDown();
            awaitQuietly(codingMayEnd);
        });
        factory.worker().pollOnce();
        awaitQuietly(codingStarted);
        change.run();
        factory.worker().pollOnce();
        codingMayEnd.countDown();
        factory.finishTheWork();
    }

    private static List<String> collectWarningLines(Runnable work) {
        return collectLogLines(Level.WARNING, work);
    }

    private static List<String> collectIgnoredSubIssueLines(Runnable work) {
        return collectLogLines(Level.INFO, work).stream()
                .filter(line -> line.contains("belongs to the feature")).toList();
    }

    private static List<String> collectLogLines(Level level, Runnable work) {
        List<String> logLines = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord logRecord) {
                if (logRecord.getLevel().equals(level)) {
                    logLines.add(new SimpleFormatter().formatMessage(logRecord));
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        WORKER_LOGGER.addHandler(handler);
        WORKER_LOGGER.setLevel(level);
        try {
            work.run();
        } finally {
            WORKER_LOGGER.removeHandler(handler);
            WORKER_LOGGER.setLevel(Level.OFF);
        }
        return logLines;
    }

    @Test
    void eachIssueGetsWorkFromOneWorkerOnly() throws InterruptedException {
        FakeAgentRunner normalAgent = createAgentForOneIssue();
        FakeAgentRunner featureAgent = createAgentForOneIssue();
        Factory normalFactory = createNormalFactory(normalAgent);
        Factory featureFactory = createFeatureFactory(featureAgent);

        normalFactory.worker().pollOnce();
        featureFactory.worker().pollOnce();
        normalFactory.finishTheWork();
        featureFactory.finishTheWork();

        assertThat(featureAgent.requests()).extracting(PhaseRequest::issueNumber).containsOnly(SUB_ISSUE);
        assertThat(normalAgent.requests()).extracting(PhaseRequest::issueNumber).containsOnly(OTHER_ISSUE);
        assertThat(readRecord(SUB_ISSUE).orElseThrow().feature()).contains(FEATURE);
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().feature()).isEmpty();
        assertThat(readRecord(SUB_ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(readRecord(OTHER_ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(findStatusComments(SUB_ISSUE)).hasSize(1);
        assertThat(findStatusComments(OTHER_ISSUE)).hasSize(1);
    }

    @Test
    void ignoresAnIssueOutsideTheFeature() throws InterruptedException {
        Factory featureFactory = createFeatureFactory(createAgentForOneIssue());

        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsUntouched(OTHER_ISSUE);
        assertThat(featureFactory.findCardNumbers()).containsExactly(SUB_ISSUE);
    }

    @Test
    void stopsAfterTheActionWhenTheFeatureCloses() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner();
        Factory featureFactory = createFeatureFactory(agent);

        changeGitHubDuringTheCoding(featureFactory, agent, () -> gitHub.closeIssueByAPerson(FEATURE_ISSUE));
        featureFactory.pollAndFinishTheWork();

        assertThat(agent.stoppedIssues()).isEmpty();
        assertThat(agent.requests()).hasSize(1);
        assertThat(readRecord(SUB_ISSUE).orElseThrow().state()).isEqualTo("build");
        assertThat(featureFactory.worker().findFeatureWarning()).contains(CLOSED_FEATURE_WARNING);
    }

    @Test
    void continuesWhenTheFeatureOpensAgain() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner();
        Factory featureFactory = createFeatureFactory(agent);
        changeGitHubDuringTheCoding(featureFactory, agent, () -> gitHub.closeIssueByAPerson(FEATURE_ISSUE));
        agent.thenApproveAllReviews().thenAssessRisk("low", true);

        gitHub.reopenIssue(FEATURE_ISSUE);
        featureFactory.pollAndFinishTheWork();

        assertThat(readRecord(SUB_ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(featureFactory.worker().findFeatureWarning()).isEmpty();
    }

    @Test
    void stopsAfterTheActionWhenTheIssueLeavesTheFeature() throws InterruptedException {
        FakeAgentRunner agent = new FakeAgentRunner();
        Factory featureFactory = createFeatureFactory(agent);

        changeGitHubDuringTheCoding(featureFactory, agent, () -> gitHub.removeParent(SUB_ISSUE));
        featureFactory.pollAndFinishTheWork();

        assertThat(featureFactory.findCardNumbers()).isEmpty();
        assertThat(agent.stoppedIssues()).isEmpty();
        assertThat(agent.requests()).hasSize(1);
        assertThat(readRecord(SUB_ISSUE).orElseThrow().state()).isEqualTo("build");
        assertThat(featureFactory.worker().findFeatureWarning()).isEmpty();
    }

    @Test
    void aFailedReadOfTheFeaturesStopsThePoll() {
        FakeAgentRunner agent = new FakeAgentRunner();
        Factory normalFactory = createNormalFactory(agent);
        gitHub.failTheNextListOf(FEATURE_LABEL);

        normalFactory.worker().pollOnce();

        assertThat(normalFactory.worker().issuesInWork()).isEmpty();
        assertThat(agent.requests()).isEmpty();
        assertThatTheIssueIsUntouched(SUB_ISSUE);
        assertThatTheIssueIsUntouched(OTHER_ISSUE);
    }

    @Test
    void writesOneLogLineForEachChangeOfTheWarning() {
        gitHub.removeLabel(SUB_ISSUE, FACTORY_LABEL);
        Worker worker = createFeatureFactory(new FakeAgentRunner()).worker();

        List<String> warningLines = collectWarningLines(() -> {
            worker.pollOnce();
            gitHub.closeIssueByAPerson(FEATURE_ISSUE);
            worker.pollOnce();
            worker.pollOnce();
            gitHub.reopenIssue(FEATURE_ISSUE);
            worker.pollOnce();
            gitHub.removeLabel(FEATURE_ISSUE, FEATURE_LABEL);
            worker.pollOnce();
        });

        assertThat(warningLines).containsExactly(CLOSED_FEATURE_WARNING, CLOSED_FEATURE_WARNING);
    }

    @Test
    void blocksARecordOfTheNormalFactory() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        FakeAgentRunner featureAgent = new FakeAgentRunner();
        Factory featureFactory = createFeatureFactory(featureAgent);

        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(readRecord(SUB_ISSUE).orElseThrow().feature()).isEmpty();
        assertThat(findStatusComments(SUB_ISSUE)).hasSize(1);
        assertThat(featureFactory.board().snapshot().cards()).extracting(card -> card.record().newestNote())
                .containsExactly(Optional.of(BLOCK_NOTE));
        assertThat(featureAgent.requests()).isEmpty();
        assertThat(featureFactory.worker().countUsedSlots()).isZero();
    }

    @Test
    void blocksARecordOfAFeatureInTheNormalFactory() throws InterruptedException {
        startTheIssueInTheFeatureFactory();
        gitHub.removeParent(SUB_ISSUE);
        FakeAgentRunner normalAgent = new FakeAgentRunner();

        createNormalFactory(normalAgent).pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE.replace("feature/isolation", "main"));
        assertThat(readRecord(SUB_ISSUE).orElseThrow().feature()).contains(FEATURE);
        assertThat(normalAgent.requests()).isEmpty();
    }

    @Test
    void blocksARecordOfAnotherFeatureBranch() throws InterruptedException {
        startTheIssueInTheFeatureFactory();
        FakeAgentRunner agent = new FakeAgentRunner();

        createFeatureFactory(agent, OTHER_FEATURE_BRANCH).pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE.replace("feature/isolation", "feature/other"));
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void theNoteNamesOnlyTheBranchOfTheLastFactory() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        createFeatureFactory(new FakeAgentRunner()).pollAndFinishTheWork();

        createFeatureFactory(new FakeAgentRunner(), OTHER_FEATURE_BRANCH).pollAndFinishTheWork();

        assertThat(readRecord(SUB_ISSUE).orElseThrow().notes()).filteredOn(note -> note.startsWith(BLOCK_NOTE_START))
                .containsExactly(BLOCK_NOTE.replace("feature/isolation", "feature/other"));
    }

    @Test
    void continueBlocksTheIssueAgain() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        FakeAgentRunner featureAgent = new FakeAgentRunner();
        Factory featureFactory = createFeatureFactory(featureAgent);
        featureFactory.pollAndFinishTheWork();

        featureFactory.liveSessions().requestContinue(SUB_ISSUE);
        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(featureFactory.liveSessions().isContinueRequested(SUB_ISSUE)).isFalse();
        assertThat(featureAgent.requests()).isEmpty();
    }

    @Test
    void aBlockedRecordCostsNoMoreWrites() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        Factory featureFactory = createFeatureFactory(new FakeAgentRunner());
        featureFactory.pollAndFinishTheWork();
        int editsOfTheBlock = gitHub.editedBodies().size();

        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(gitHub.editedBodies()).hasSize(editsOfTheBlock);
        assertThat(findStatusComments(SUB_ISSUE)).hasSize(1);
    }

    @Test
    void blocksARecordWhoseDefinitionDoesNotLoad() throws InterruptedException {
        writeRecordOf(WORKER_LOGIN, createRecordWithoutAVersionThatLoads("implement"));
        Factory featureFactory = createFeatureFactory(new FakeAgentRunner());

        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);

        featureFactory.factorySwitch().requestStop();
        gitHub.addLabel(SUB_ISSUE, START_AGAIN_LABEL);
        featureFactory.pollAndFinishTheWork();

        IssueRecord startedAgain = readRecord(SUB_ISSUE).orElseThrow();
        assertThat(startedAgain.stage()).isEqualTo("queued");
        assertThat(startedAgain.definitionVersion()).contains(run(githubRepository, "rev-parse", "main").trim());
        assertThat(startedAgain.feature()).contains(FEATURE);
    }

    @Test
    void blocksARecordWithAStateThatTheCurrentVersionDoesNotHave() throws InterruptedException {
        writeRecordOf(WORKER_LOGIN, createRecordWithoutAVersionThatLoads("a-state-of-another-version"));

        createFeatureFactory(new FakeAgentRunner()).pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
    }

    @Test
    void withoutACurrentVersionTheRecordStaysAsItIs() throws InterruptedException {
        IssueRecord record = createRecordWithoutAVersionThatLoads("implement");
        writeRecordOf(WORKER_LOGIN, record);
        FakeAgentRunner agent = new FakeAgentRunner();
        Factory featureFactory = createFactory(agent, createNormalConfiguration().forFeature(FEATURE),
                new DefinitionsWithoutAVersion());

        featureFactory.pollAndFinishTheWork();

        assertThat(readRecord(SUB_ISSUE)).contains(record);
        assertThat(gitHub.editedBodies()).isEmpty();
        assertThat(agent.requests()).isEmpty();
        assertThat(featureFactory.findCardNumbers()).containsExactly(SUB_ISSUE);
    }

    @Test
    void closesTheLiveSessionOfTheRecord() throws Exception {
        LiveSession live = new LiveSession("abc", Optional.of("https://claude.ai/code/session_test7"),
                LivePlace.GITHUB_COMMENT);
        writeRecordOf(WORKER_LOGIN, RecordStates.move(RecordStates.queued(SUB_ISSUE), "live").withLive(live));
        Factory featureFactory = createFeatureFactory(new FakeAgentRunner());
        featureFactory.liveSessions().open(SUB_ISSUE, UUID.randomUUID(), temporaryDirectory, List.of());

        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(readRecord(SUB_ISSUE).orElseThrow().live()).isEmpty();
        assertThat(featureFactory.liveSessions().isOpen(SUB_ISSUE)).isFalse();
    }

    @Test
    void startAgainTakesTheCurrentFeature() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        int earlierPullRequest = readRecord(SUB_ISSUE).orElseThrow().pullRequestNumber().orElseThrow();
        moveTheIssueIntoTheFeature();
        Factory featureFactory = createFeatureFactory(createAgentThatNeedsAnApproval());
        featureFactory.pollAndFinishTheWork();
        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);

        gitHub.deleteBranchByAPerson(ISSUE_BRANCH);
        gitHub.addLabel(SUB_ISSUE, START_AGAIN_LABEL);
        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueWaitsForTheApproval();
        IssueRecord startedAgain = readRecord(SUB_ISSUE).orElseThrow();
        int newPullRequest = startedAgain.pullRequestNumber().orElseThrow();
        assertThat(startedAgain.feature()).contains(FEATURE);
        assertThat(newPullRequest).isNotEqualTo(earlierPullRequest);
        assertThat(gitHub.pullRequestBase(earlierPullRequest)).isEqualTo("main");
        assertThat(gitHub.pullRequestBase(newPullRequest)).isEqualTo(FEATURE.branch());
    }

    @Test
    void aLateResultOfTheOtherFactoryGetsASecondBlock() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        IssueComment lateResult = findStatusComments(SUB_ISSUE).get(0);
        moveTheIssueIntoTheFeature();
        FakeAgentRunner featureAgent = new FakeAgentRunner();
        Factory featureFactory = createFeatureFactory(featureAgent);
        featureFactory.pollAndFinishTheWork();

        gitHub.editComment(lateResult.id(), lateResult.body());
        assertThatTheIssueWaitsForTheApproval();
        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(featureAgent.requests()).isEmpty();
    }

    @Test
    void aFinishedRecordGetsNoBlock() throws InterruptedException {
        gitHub.removeLabel(OTHER_ISSUE, FACTORY_LABEL);
        gitHub.removeParent(SUB_ISSUE);
        createNormalFactory(createAgentForOneIssue()).pollAndFinishTheWork();
        assertThatTheIssueEndsWithoutABlock();

        gitHub.addLabel(SUB_ISSUE, FACTORY_LABEL);
        moveTheIssueIntoTheFeature();
        createFeatureFactory(new FakeAgentRunner()).pollAndFinishTheWork();

        assertThatTheIssueEndsWithoutABlock();
    }

    /** The normal factory merges, but its record on GitHub does not show it. */
    @Test
    void aRecordWithAMergedPullRequestGetsNoBlock() throws InterruptedException {
        gitHub.removeLabel(OTHER_ISSUE, FACTORY_LABEL);
        gitHub.removeParent(SUB_ISSUE);
        gitHub.failTheCommentEditAfterTheMerge();
        createNormalFactory(createAgentForOneIssue()).pollAndFinishTheWork();
        assertThat(readRecord(SUB_ISSUE).orElseThrow().state()).isEqualTo("merge");

        moveTheIssueIntoTheFeature();
        createFeatureFactory(new FakeAgentRunner()).pollAndFinishTheWork();

        assertThatTheIssueEndsWithoutABlock();
    }

    @Test
    void aTakeoverOfAnotherTargetIsBlocked() throws InterruptedException {
        gitHub.assignBy(SUB_ISSUE, EARLIER_OWNER);
        gitHub.unassign(SUB_ISSUE, EARLIER_OWNER);
        writeRecordOf(EARLIER_OWNER, RecordStates.move(RecordStates.queued(SUB_ISSUE), "implement"));
        FakeAgentRunner featureAgent = new FakeAgentRunner();
        Factory featureFactory = createFeatureFactory(featureAgent);

        featureFactory.pollAndFinishTheWork();
        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(featureAgent.requests()).isEmpty();
    }

    @Test
    void mergesASubIssueIntoTheFeatureBranchAndClosesIt() throws InterruptedException {
        Factory featureFactory = createFeatureFactory(createAgentForOneIssue());
        gitHub.squashMergeInto(createNormalConfiguration().forFeature(FEATURE).cloneDirectory());
        String mainBeforeTheMerge = readCommitOf("main");
        String featureBranchBeforeTheMerge = readCommitOf(FEATURE.branch());

        featureFactory.pollAndFinishTheWork();

        IssueRecord record = readRecord(SUB_ISSUE).orElseThrow();
        assertThat(record.state()).isEqualTo("done");
        assertThat(gitHub.pullRequestBase(record.pullRequestNumber().orElseThrow())).isEqualTo(FEATURE.branch());
        assertThat(readCommitOf(FEATURE.branch())).isNotEqualTo(featureBranchBeforeTheMerge);
        assertThat(readCommitOf("main")).isEqualTo(mainBeforeTheMerge);
        assertThat(gitHub.closedByTheFactory()).containsExactly(SUB_ISSUE);
        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(FACTORY_LABEL);
        assertThat(gitHub.isClosed(FEATURE_ISSUE)).isFalse();
    }

    @Test
    void closesTheSubIssueAgainAfterAFailedClose() throws InterruptedException {
        Factory featureFactory = createFeatureFactory(createAgentForOneIssue());
        gitHub.failTheNextClose();
        featureFactory.pollAndFinishTheWork();
        assertThat(gitHub.isClosed(SUB_ISSUE)).isFalse();
        assertThat(gitHub.labelsOf(SUB_ISSUE)).contains(FACTORY_LABEL);

        featureFactory.pollAndFinishTheWork();

        assertThat(gitHub.closedByTheFactory()).containsExactly(SUB_ISSUE);
        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(FACTORY_LABEL);
    }

    /** The feature factory merges, and its record on GitHub does not show it. Then the feature ends. */
    @Test
    void theNormalFactoryClosesAMergedSubIssueAfterTheEndOfTheFeature() throws InterruptedException {
        gitHub.removeLabel(OTHER_ISSUE, FACTORY_LABEL);
        gitHub.failTheCommentEditAfterTheMerge();
        createFeatureFactory(createAgentForOneIssue()).pollAndFinishTheWork();
        assertThat(readRecord(SUB_ISSUE).orElseThrow().state()).isEqualTo("merge");
        assertThat(gitHub.closedByTheFactory()).isEmpty();

        gitHub.closeIssueByAPerson(FEATURE_ISSUE);
        createNormalFactory(new FakeAgentRunner()).pollAndFinishTheWork();

        assertThatTheIssueEndsWithoutABlock();
        assertThat(gitHub.closedByTheFactory()).containsExactly(SUB_ISSUE);
        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(FACTORY_LABEL);
    }

    @Test
    void theNormalFactoryClosesNoIssue() throws InterruptedException {
        createNormalFactory(createAgentForOneIssue()).pollAndFinishTheWork();

        assertThat(readRecord(OTHER_ISSUE).orElseThrow().state()).isEqualTo("done");
        assertThat(gitHub.labelsOf(OTHER_ISSUE)).doesNotContain(FACTORY_LABEL);
        assertThat(gitHub.closedByTheFactory()).isEmpty();
    }

    @Test
    void doesNotCloseAReopenedSubIssueAgain() throws InterruptedException {
        Factory featureFactory = createFeatureFactory(createAgentForOneIssue());
        featureFactory.pollAndFinishTheWork();
        assertThat(readRecord(SUB_ISSUE).orElseThrow().notes()).contains(CLOSED_NOTE);

        gitHub.reopenIssue(SUB_ISSUE);
        gitHub.addLabel(SUB_ISSUE, FACTORY_LABEL);
        featureFactory.pollAndFinishTheWork();

        assertThatTheReopenedIssueStaysOpen();
    }

    @Test
    void doesNotCloseAReopenedSubIssueAgainAfterAFailedRemovalOfTheLabel() throws InterruptedException {
        gitHub.whenACommentEditContains(CLOSED_NOTE, gitHub::failTheNextRemoveLabel);
        Factory featureFactory = createFeatureFactory(createAgentForOneIssue());
        featureFactory.pollAndFinishTheWork();
        assertThat(gitHub.isClosed(SUB_ISSUE)).isTrue();
        assertThat(gitHub.labelsOf(SUB_ISSUE)).contains(FACTORY_LABEL);

        gitHub.reopenIssue(SUB_ISSUE);
        featureFactory.pollAndFinishTheWork();

        assertThatTheReopenedIssueStaysOpen();
    }

    /** The poll reads the list of the issues before the close, and it checks the issue after the close. */
    @Test
    void aClosedSubIssueInAnOutdatedListGetsNoNoteAboutMoreWork() throws InterruptedException {
        gitHub.removeLabel(OTHER_ISSUE, FACTORY_LABEL);
        Factory featureFactory = createFeatureFactory(createAgentForOneIssue());
        featureFactory.pollAndFinishTheWork();
        assertThat(gitHub.isClosed(SUB_ISSUE)).isTrue();

        gitHub.showInTheNextListOf(FACTORY_LABEL, SUB_ISSUE);
        featureFactory.pollAndFinishTheWork();

        assertThat(readRecord(SUB_ISSUE).orElseThrow().newestNote()).contains(CLOSED_NOTE);
        assertThat(gitHub.closedByTheFactory()).containsExactly(SUB_ISSUE);
    }

    private void assertThatTheReopenedIssueStaysOpen() {
        assertThat(gitHub.isClosed(SUB_ISSUE)).isFalse();
        assertThat(gitHub.closedByTheFactory()).containsExactly(SUB_ISSUE);
        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(FACTORY_LABEL);
        assertThat(readRecord(SUB_ISSUE).orElseThrow().newestNote()).contains(MERGED_ALREADY_NOTE);
    }

    @Test
    void enterOnABlockedRecordOfAnotherTargetOpensNoConversation() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        Factory featureFactory = createFeatureFactory(new FakeAgentRunner());
        featureFactory.pollAndFinishTheWork();
        assertThat(readRecord(SUB_ISSUE).orElseThrow().agentSessionStarted()).isTrue();
        assertThat(gitHub.removeLabelRequests()).doesNotContain(ENTER_LABEL);

        gitHub.addLabel(SUB_ISSUE, ENTER_LABEL);
        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(featureFactory.board().snapshot().cards()).singleElement()
                .satisfies(card -> assertThat(card.labels()).doesNotContain(ENTER_LABEL));
        assertThat(featureFactory.liveSessions().isOpen(SUB_ISSUE)).isFalse();
    }

    @Test
    void theLabelContinueOnABlockedRecordOfAnotherTargetGoesAwayWithoutEffect() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        Factory featureFactory = createFeatureFactory(new FakeAgentRunner());
        featureFactory.pollAndFinishTheWork();

        gitHub.addLabel(SUB_ISSUE, CONTINUE_LABEL);
        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(CONTINUE_LABEL);
        assertThat(featureFactory.liveSessions().isContinueRequested(SUB_ISSUE)).isFalse();
    }

    @Test
    void aRefusedEnterForgetsTheChosenPlace() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        Factory featureFactory = createFeatureFactory(new FakeAgentRunner());
        featureFactory.pollAndFinishTheWork();

        featureFactory.pageRequests().rememberEnterPlace(SUB_ISSUE, LivePlace.TERMINAL);
        gitHub.addLabel(SUB_ISSUE, ENTER_LABEL);
        featureFactory.pollAndFinishTheWork();

        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(ENTER_LABEL);
        assertThat(featureFactory.pageRequests().findEnterPlace(SUB_ISSUE)).isEmpty();
    }

    @Test
    void theLabelEnterStaysWhileTheRecordHasNoNoteOfTheBlock() throws InterruptedException {
        writeRecordOf(WORKER_LOGIN, createRecordWithoutAVersionThatLoads("implement"));
        Factory featureFactory = createFactory(new FakeAgentRunner(),
                createNormalConfiguration().forFeature(FEATURE), new DefinitionsWithoutAVersion());
        gitHub.addLabel(SUB_ISSUE, ENTER_LABEL);

        featureFactory.pollAndFinishTheWork();

        assertThat(gitHub.labelsOf(SUB_ISSUE)).contains(ENTER_LABEL);
        assertThat(featureFactory.liveSessions().isOpen(SUB_ISSUE)).isFalse();
    }

    @Test
    void theWaitingEnterIsRefusedWhenAVersionLoads() throws InterruptedException {
        writeRecordOf(WORKER_LOGIN, createRecordWithoutAVersionThatLoads("implement"));
        gitHub.addLabel(SUB_ISSUE, ENTER_LABEL);
        createFactory(new FakeAgentRunner(), createNormalConfiguration().forFeature(FEATURE),
                new DefinitionsWithoutAVersion()).pollAndFinishTheWork();
        assertThat(gitHub.labelsOf(SUB_ISSUE)).contains(ENTER_LABEL);

        createFeatureFactory(new FakeAgentRunner()).pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(ENTER_LABEL);
    }

    @Test
    void anEnterOnARecordWithTheNoteOfTheBlockIsRefusedWithoutAVersion() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        createFeatureFactory(new FakeAgentRunner()).pollAndFinishTheWork();
        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);

        gitHub.addLabel(SUB_ISSUE, ENTER_LABEL);
        createFactory(new FakeAgentRunner(), createNormalConfiguration().forFeature(FEATURE),
                new DefinitionsWithoutAVersion()).pollAndFinishTheWork();

        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(ENTER_LABEL);
    }

    @Test
    void startAgainWaitsForTheDeletionOfTheOldBranch() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        FakeAgentRunner featureAgent = createAgentThatNeedsAnApproval();
        Factory featureFactory = createFeatureFactory(featureAgent);
        featureFactory.pollAndFinishTheWork();

        gitHub.addLabel(SUB_ISSUE, START_AGAIN_LABEL);
        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(START_AGAIN_LABEL);
        assertThat(featureAgent.requests()).isEmpty();

        gitHub.deleteBranchByAPerson(ISSUE_BRANCH);
        gitHub.addLabel(SUB_ISSUE, START_AGAIN_LABEL);
        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueWaitsForTheApproval();
        assertThat(readRecord(SUB_ISSUE).orElseThrow().feature()).contains(FEATURE);
    }

    /** A person blocked the issue before the move, so the block has another note. */
    @Test
    void aRefusedStartAgainWritesTheNoteOfTheOtherTarget() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        gitHub.addLabel(SUB_ISSUE, "factory:block");
        createNormalFactory(new FakeAgentRunner()).pollAndFinishTheWork();
        assertThatTheIssueIsBlockedWith("The owner blocked the issue.");
        moveTheIssueIntoTheFeature();

        gitHub.addLabel(SUB_ISSUE, START_AGAIN_LABEL);
        createFeatureFactory(new FakeAgentRunner()).pollAndFinishTheWork();

        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);
        assertThat(gitHub.labelsOf(SUB_ISSUE)).doesNotContain(START_AGAIN_LABEL);
    }

    @Test
    void startAgainWithAMergedPullRequestGoesToTheFinishState() throws InterruptedException {
        startTheIssueInTheNormalFactory();
        moveTheIssueIntoTheFeature();
        Factory featureFactory = createFeatureFactory(new FakeAgentRunner());
        featureFactory.pollAndFinishTheWork();
        assertThatTheIssueIsBlockedWith(BLOCK_NOTE);

        gitHub.mergeByAPerson(readRecord(SUB_ISSUE).orElseThrow().pullRequestNumber().orElseThrow());
        gitHub.addLabel(SUB_ISSUE, START_AGAIN_LABEL);
        featureFactory.pollAndFinishTheWork();

        assertThat(readRecord(SUB_ISSUE).orElseThrow().state()).isEqualTo("done");
    }

    @Test
    void startAgainInTheSameFeatureDoesNotReadTheBranch() throws InterruptedException {
        startTheIssueInTheFeatureFactory();
        Factory featureFactory = createFeatureFactory(new FakeAgentRunner());
        gitHub.addLabel(SUB_ISSUE, "factory:block");
        featureFactory.pollAndFinishTheWork();
        int readsBeforeTheStart = gitHub.branchHeadReads();

        featureFactory.factorySwitch().requestStop();
        gitHub.addLabel(SUB_ISSUE, START_AGAIN_LABEL);
        featureFactory.pollAndFinishTheWork();

        assertThat(readRecord(SUB_ISSUE).orElseThrow().stage()).isEqualTo("queued");
        assertThat(gitHub.branchHeadReads()).isEqualTo(readsBeforeTheStart);
    }

    @Test
    void aNormalFactoryWritesOneLogLineForAnIgnoredSubIssue() {
        gitHub.removeLabel(OTHER_ISSUE, FACTORY_LABEL);
        Worker worker = createNormalFactory(new FakeAgentRunner()).worker();

        List<String> lines = collectIgnoredSubIssueLines(() -> {
            worker.pollOnce();
            worker.pollOnce();
        });

        assertThat(lines).containsExactly(
                "The issue #7 belongs to the feature #170, so this factory ignores it.");
    }

    @Test
    void aFeatureFactoryWritesNoLogLineForAnIgnoredSubIssue() {
        gitHub.removeLabel(SUB_ISSUE, FACTORY_LABEL);
        gitHub.addIssue(200, "The reports", "Another feature.");
        gitHub.addLabel(200, FEATURE_LABEL);
        gitHub.setParent(OTHER_ISSUE, 200);
        Worker worker = createFeatureFactory(new FakeAgentRunner()).worker();

        assertThat(collectIgnoredSubIssueLines(worker::pollOnce)).isEmpty();
    }

    /** The target branch moves too, so the refused merge leaves a rebased branch for the Continue. */
    @Test
    void continueMergesAfterAPersonCorrectsTheBase() throws InterruptedException {
        startTheIssueInTheFeatureFactory();
        int pullRequest = readRecord(SUB_ISSUE).orElseThrow().pullRequestNumber().orElseThrow();
        gitHub.changeBaseByAPerson(pullRequest, "main");
        Path person = temporaryDirectory.resolve("person");
        commitFile(person, "other.txt", "other\n", "Change another file");
        run(person, "push", "-q", "origin", "main:" + FEATURE.branch());
        Factory featureFactory = createFeatureFactory(new FakeAgentRunner());
        gitHub.addLabel(SUB_ISSUE, "factory:approve");
        featureFactory.pollAndFinishTheWork();
        assertThatTheIssueIsBlockedWith("The merge failed: The pull request #" + pullRequest
                + " goes to the branch main, and not to the target branch feature/isolation. Change the base of the"
                + " pull request to feature/isolation on GitHub, and then push Continue.");

        gitHub.changeBaseByAPerson(pullRequest, FEATURE.branch());
        featureFactory.liveSessions().requestContinue(SUB_ISSUE);
        featureFactory.pollAndFinishTheWork();

        assertThatTheIssueEndsWithoutABlock();
        assertThat(gitHub.squashMergeCalls()).containsExactly(pullRequest);
    }

    private String readCommitOf(String branch) {
        return run(githubRepository, "rev-parse", "refs/heads/" + branch);
    }

    /** No version of .factory loads. */
    private static final class DefinitionsWithoutAVersion implements DefinitionSource {

        @Override
        public FactoryDefinition definitionOf(IssueRecord record) {
            throw new IllegalStateException("The definition does not load");
        }

        @Override
        public Optional<DefinitionVersion> current() {
            return Optional.empty();
        }

        @Override
        public void refresh() {
        }

        @Override
        public Optional<String> warning() {
            return Optional.empty();
        }
    }
}
