package com.meterian.factory.worker;

import static com.meterian.factory.testing.DefinitionCommits.builtInWithBuild;
import static com.meterian.factory.testing.DefinitionCommits.commitDefinition;
import static com.meterian.factory.testing.DefinitionCommits.mainFileFor;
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
import com.meterian.factory.definition.GitDefinitionVersions;
import com.meterian.factory.feature.FeatureDefinitionSource;
import com.meterian.factory.git.Gatekeeper;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.ProcessGit;
import com.meterian.factory.github.IssueComment;
import com.meterian.factory.ownership.GitHubOwnershipGuard;
import com.meterian.factory.ownership.LostIssues;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.StatusComment;
import com.meterian.factory.testing.CollectedEvents;
import com.meterian.factory.testing.FakeAgentRunner;
import com.meterian.factory.testing.FakeGitHubClient;
import com.meterian.factory.testing.FakeLiveSessions;
import com.meterian.factory.usage.ContextTracker;
import com.meterian.factory.usage.UsageTracker;
import com.meterian.factory.workflow.IssueWorkflow;
import com.meterian.factory.workflow.PageRequests;
import com.meterian.factory.workflow.RetrySettings;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private record Factory(Worker worker, BoardState board) {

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
        FactoryConfiguration configuration = createNormalConfiguration().forFeature(FEATURE);
        return createFactory(agent, configuration,
                new FeatureDefinitionSource(createDefinitions(configuration), FEATURE.branch()));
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
        BuildRunner buildRunner = new BuildRunner();
        FakeLiveSessions liveSessions = new FakeLiveSessions();
        PageRequests pageRequests = new PageRequests(Clock.systemUTC());
        LostIssues lostIssues = new LostIssues();
        IssueWorkflow workflow = new IssueWorkflow(configuration, gitHub, git, agent, definitions, buildRunner,
                Duration.ZERO, new UsageTracker(0.90, Clock.systemUTC()), layout, WORKER_LOGIN, liveSessions, board,
                new ContextTracker(), pageRequests, RetrySettings.defaults(),
                new GitHubOwnershipGuard(gitHub, WORKER_LOGIN), lostIssues, CollectedEvents.discarded());
        ExecutorService executor = Executors.newFixedThreadPool(configuration.limits().parallelIssues());
        executors.add(executor);
        Worker worker = new Worker(configuration, gitHub, workflow, definitions,
                new PhaseStopper(agent, buildRunner, layout, liveSessions), pageRequests, WORKER_LOGIN, executor,
                liveSessions, Clock.systemUTC(), board, new FactorySwitch(configuration.workDirectory()),
                new CollectionSwitch(configuration.workDirectory()), lostIssues, CollectedEvents.discarded());
        return new Factory(worker, board);
    }

    private void createCloneAndGatekeeper(FactoryConfiguration configuration) {
        Path clone = configuration.cloneDirectory();
        run(temporaryDirectory, "clone", "-q", githubRepository.toString(), clone.toString());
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

    private void assertThatTheIssueIsUntouched(int issueNumber) {
        assertThat(gitHub.commentsOf(issueNumber)).isEmpty();
        assertThat(gitHub.assigneesOf(issueNumber)).isEmpty();
        assertThat(gitHub.columnLabelsOf(issueNumber)).isEmpty();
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
        List<String> warningLines = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord logRecord) {
                if (logRecord.getLevel().equals(Level.WARNING)) {
                    warningLines.add(new SimpleFormatter().formatMessage(logRecord));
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
        WORKER_LOGGER.setLevel(Level.WARNING);
        try {
            work.run();
        } finally {
            WORKER_LOGGER.removeHandler(handler);
            WORKER_LOGGER.setLevel(Level.OFF);
        }
        return warningLines;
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
}
