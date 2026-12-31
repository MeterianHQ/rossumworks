package com.meterian.factory;

import com.meterian.factory.account.AvatarDownload;
import com.meterian.factory.account.FactoryAccount;
import com.meterian.factory.agent.ClaudeAgentRunner;
import com.meterian.factory.agent.LiveContextReader;
import com.meterian.factory.agent.LiveFiles;
import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.agent.TmuxLiveSessions;
import com.meterian.factory.agent.UnavailableLiveSessions;
import com.meterian.factory.board.BoardState;
import com.meterian.factory.board.CollectionSwitch;
import com.meterian.factory.board.FactorySwitch;
import com.meterian.factory.build.BuildRunner;
import com.meterian.factory.configuration.ConfigurationException;
import com.meterian.factory.configuration.ConfigurationLoader;
import com.meterian.factory.configuration.ConfigurationReport;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.configuration.WebSettings;
import com.meterian.factory.container.ContainerEnvironment;
import com.meterian.factory.container.DockerCommand;
import com.meterian.factory.definition.BuiltInDefinition;
import com.meterian.factory.definition.DefinitionChoice;
import com.meterian.factory.definition.DefinitionCopies;
import com.meterian.factory.definition.DefinitionReport;
import com.meterian.factory.definition.DefinitionLookup;
import com.meterian.factory.definition.DefinitionSource;
import com.meterian.factory.definition.FolderDefinitionVersions;
import com.meterian.factory.definition.GitDefinitionVersions;
import com.meterian.factory.environment.ContinueRequestWatcher;
import com.meterian.factory.environment.IssueEnvironment;
import com.meterian.factory.environment.LiveFolder;
import com.meterian.factory.environment.SameUserEnvironment;
import com.meterian.factory.environment.SessionFiles;
import com.meterian.factory.events.ConsoleLines;
import com.meterian.factory.events.EventLines;
import com.meterian.factory.events.EventLinesFanOut;
import com.meterian.factory.events.EventsFile;
import com.meterian.factory.events.FactoryVersion;
import com.meterian.factory.events.WorkerEvents;
import com.meterian.factory.feature.FeatureDefinitionSource;
import com.meterian.factory.feature.FeatureIssueCheck;
import com.meterian.factory.feature.FeatureStart;
import com.meterian.factory.feature.WorkFolderLock;
import com.meterian.factory.git.Gatekeeper;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.GitException;
import com.meterian.factory.git.ProcessGit;
import com.meterian.factory.github.GitHubAccount;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.HttpGitHubClient;
import com.meterian.factory.ownership.GitHubOwnershipGuard;
import com.meterian.factory.ownership.LostIssues;
import com.meterian.factory.ownership.OwnershipGuard;
import com.meterian.factory.provider.Provider;
import com.meterian.factory.provider.Providers;
import com.meterian.factory.provider.SubscriptionProvider;
import com.meterian.factory.reviews.ReviewResultsStore;
import com.meterian.factory.setup.CreateCommand;
import com.meterian.factory.setup.CreateOptions;
import com.meterian.factory.setup.DefaultConfiguration;
import com.meterian.factory.setup.DefaultDefinitionChooser;
import com.meterian.factory.setup.ProcessGitSettingReader;
import com.meterian.factory.setup.RunningProgram;
import com.meterian.factory.setup.SystemSetupConsole;
import com.meterian.factory.setup.WorkerFileFinder;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.statistics.StatisticsReader;
import com.meterian.factory.statistics.StatisticsTable;
import com.meterian.factory.usage.ContextTracker;
import com.meterian.factory.usage.CostEvents;
import com.meterian.factory.usage.CostRecorder;
import com.meterian.factory.usage.PhaseGuard;
import com.meterian.factory.usage.UsageProbe;
import com.meterian.factory.usage.UsageTracker;
import com.meterian.factory.web.BoardPage;
import com.meterian.factory.web.ConsolePage;
import com.meterian.factory.web.ConsoleRenderer;
import com.meterian.factory.web.LabelWriter;
import com.meterian.factory.web.NoPasswordLogin;
import com.meterian.factory.web.PageActions;
import com.meterian.factory.web.PageLogin;
import com.meterian.factory.web.PageModelSource;
import com.meterian.factory.web.ReviewResultsPage;
import com.meterian.factory.web.SettingsPage;
import com.meterian.factory.web.WebPages;
import com.meterian.factory.web.WebServer;
import com.meterian.factory.web.login.PasswordHash;
import com.meterian.factory.web.login.PasswordLogin;
import com.meterian.factory.web.login.PasswordRules;
import com.meterian.factory.worker.PhaseStopper;
import com.meterian.factory.worker.Worker;
import com.meterian.factory.workflow.IssueWorkflow;
import com.meterian.factory.workflow.LiveFileCollector;
import com.meterian.factory.workflow.RetrySettings;
import com.meterian.factory.workflow.PageRequests;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.io.Console;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * The command line: run [--config <file> | --defaults] [--definition <folder>]
 * [--feature <issue> --feature-branch <branch>], stats, hash-password, or create.
 */
public final class Main {

    public static final int EXIT_SUCCESS = 0;
    public static final int EXIT_FAILURE = 1;
    static final int EXIT_CREDENTIAL_MISMATCH = 2;

    private static final String STATS_COMMAND = "stats";
    private static final String STATS_COMMAND_LINE = "rossumworks stats [--config <file> | --defaults]";
    private static final String USAGE = RunOptions.USAGE + "\n"
            + "       " + STATS_COMMAND_LINE + "\n"
            + "       rossumworks hash-password\n"
            + "       " + CreateOptions.COMMAND_LINE + "\n"
            + "       rossumworks self-check\n"
            + "       rossumworks --version\n"
            + CreateOptions.JAR_NOTE;
    private static final URI GITHUB_API = URI.create("https://api.github.com");
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration MERGE_RETRY_DELAY = Duration.ofSeconds(10);
    private static final Duration LOOP_END_TIMEOUT = Duration.ofMinutes(1);
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(10);
    private static final String CLAUDE_HOME_VARIABLE = "CLAUDE_CONFIG_DIR";
    private static final String LAN_WARNING = "The web page is open to the LAN with plain HTTP. "
            + "Another device on the LAN can read the password and the cookie.";
    private static final String SESSION_COOKIE_NAME = "factory_session";
    private static final String NO_PASSWORD_NOTE = "The web page has no password.";
    private static final String LAN_WITHOUT_PASSWORD_WARNING = "The web page is open to the LAN without a password. "
            + "Every device on the LAN can use the page.";

    /** A check before the start failed. The message tells the owner what to do. */
    public static final class StartupException extends Exception {

        public StartupException(String message) {
            super(message);
        }
    }

    /** The objects in memory that the worker, the workflow, and the page share. Main makes each one once. */
    record SharedState(BoardState board, ContextTracker contexts, PageRequests pageRequests, UsageTracker usage,
                       PhaseGuard guard, FactorySwitch factorySwitch, CollectionSwitch collectionSwitch,
                       LostIssues lostIssues, WorkerEvents events, ConsoleLines consoleLines) {

        static SharedState create(FactoryConfiguration configuration) throws StartupException {
            return create(configuration, new SubscriptionProvider());
        }

        /** The budget of API key mode uses the time zone of this machine for its midnight. */
        static SharedState create(FactoryConfiguration configuration, Provider provider) throws StartupException {
            UsageTracker usage = new UsageTracker(configuration.limits().usageThreshold(), Clock.systemUTC());
            BoardState board = new BoardState(Clock.systemUTC());
            EventsFile eventsFile = EventsFile.inWorkFolder(configuration.workDirectory());
            ConsoleLines consoleLines = ConsoleLines.readFrom(eventsFile.file());
            EventLines destinations = new EventLinesFanOut(List.of(eventsFile, consoleLines,
                    line -> board.recordRequestChange()));
            WorkerEvents events = new WorkerEvents(destinations, Clock.systemUTC());
            PhaseGuard guard = createGuard(provider, usage, new CostEvents(eventsFile.file()), events);
            return new SharedState(board, new ContextTracker(),
                    new PageRequests(Clock.systemUTC()), usage, guard,
                    new FactorySwitch(configuration.workDirectory()),
                    new CollectionSwitch(configuration.workDirectory()), new LostIssues(), events, consoleLines);
        }

        private static PhaseGuard createGuard(Provider provider, UsageTracker usage, CostEvents costEvents,
                                              WorkerEvents events) throws StartupException {
            try {
                PhaseGuard guard = provider.createPhaseGuard(usage, costEvents, Clock.systemDefaultZone());
                return new CostRecorder(guard, events, provider.paysEachSession(), costEvents.readSessionTotals());
            } catch (IOException exception) {
                throw new StartupException("The worker cannot read the cost of today from " + EventsFile.FILE_NAME
                        + ": " + exception.getMessage() + ". Make the file readable, and start the worker again.");
            }
        }
    }

    private Main() {
    }

    public static void main(String[] arguments) {
        if (isVersionCommand(arguments)) {
            System.exit(showVersion(System.out));
        }
        if (isSelfCheckCommand(arguments)) {
            System.exit(SelfCheck.withAllSteps(System.out).run());
        }
        if (isHashPasswordCommand(arguments)) {
            System.exit(hashPassword(Main::readPasswordFromConsole, System.out, System.err));
        }
        if (isCreateCommand(arguments)) {
            System.exit(create(Arrays.asList(arguments).subList(1, arguments.length), System.out, System.err));
        }
        if (isStatsCommand(arguments)) {
            WorkerFileFinder finder = WorkerFileFinder.ofCurrentFolder(Path.of(System.getProperty("user.home")),
                    Path.of("").toAbsolutePath());
            System.exit(showStatistics(arguments, finder, System.out, System.err));
        }
        System.exit(run(arguments, System.getenv(), System.err));
    }

    static boolean isVersionCommand(String[] arguments) {
        return arguments.length == 1 && arguments[0].equals("--version");
    }

    static int showVersion(PrintStream output) {
        output.println("RossumWorks " + FactoryVersion.current());
        return EXIT_SUCCESS;
    }

    static boolean isSelfCheckCommand(String[] arguments) {
        return arguments.length == 1 && arguments[0].equals("self-check");
    }

    static boolean isHashPasswordCommand(String[] arguments) {
        return arguments.length == 1 && arguments[0].equals("hash-password");
    }

    static boolean isCreateCommand(String[] arguments) {
        return arguments.length >= 1 && arguments[0].equals("create");
    }

    static boolean isStatsCommand(String[] arguments) {
        return arguments.length >= 1 && arguments[0].equals(STATS_COMMAND);
    }

    /** Prints the time and the cost of each action of each issue. It needs no token and no network. */
    static int showStatistics(String[] arguments, WorkerFileFinder finder, PrintStream output, PrintStream errors) {
        try {
            RunOptions options = readStatsOptions(arguments);
            Path workDirectory = readConfiguration(options, finder, errors).configuration().workDirectory();
            Path eventsFile = EventsFile.inWorkFolder(workDirectory).file();
            if (!Files.exists(eventsFile)) {
                throw new StartupException("The file " + eventsFile + " does not exist. The worker writes it when it "
                        + "runs.");
            }
            StatisticsTable.format(StatisticsReader.read(eventsFile)).forEach(output::println);
            return EXIT_SUCCESS;
        } catch (StartupException | ConfigurationException exception) {
            errors.println(exception.getMessage());
            return EXIT_FAILURE;
        } catch (IOException exception) {
            errors.println("The file " + EventsFile.FILE_NAME + " cannot be read: " + exception.getMessage());
            return EXIT_FAILURE;
        }
    }

    /** The options of run without --definition, --feature, and --feature-branch. */
    private static RunOptions readStatsOptions(String[] arguments) throws StartupException {
        try {
            RunOptions options = RunOptions.parse(STATS_COMMAND, arguments);
            if (options.definitionFolder().isEmpty() && options.feature().isEmpty()) {
                return options;
            }
        } catch (StartupException exception) {
            throw new StartupException(USAGE);
        }
        throw new StartupException(USAGE);
    }

    /** Runs the command create with the console, the environment, and the folders of this process. */
    static int create(List<String> arguments, PrintStream output, PrintStream errors) {
        CreateCommand command = new CreateCommand(new SystemSetupConsole(), System.getenv(), output, errors,
                StartChecks::readTokenFromGh, new ProcessGit(),
                Main::connectToGitHub,
                Path.of("").toAbsolutePath(), Path.of(System.getProperty("user.home")), RunningProgram.find(),
                new ProcessGitSettingReader(Path.of("").toAbsolutePath()));
        return command.run(arguments);
    }

    /** Reads a password without echo. A test gives another source, so that it never uses the console. */
    @FunctionalInterface
    interface PasswordSource {
        Optional<char[]> read(String prompt);
    }

    private static Optional<char[]> readPasswordFromConsole(String prompt) {
        Console console = System.console();
        return console == null ? Optional.empty() : Optional.ofNullable(console.readPassword("%s", prompt));
    }

    /** Asks for the password two times and writes the hash line. It never prints the password. */
    static int hashPassword(PasswordSource passwords, PrintStream output, PrintStream errors) {
        char[] password = passwords.read("Password: ").orElse(null);
        if (password == null) {
            errors.println("Run hash-password in a terminal.");
            return EXIT_FAILURE;
        }
        char[] repeated = passwords.read("Repeat the password: ").orElse(new char[0]);
        try {
            Optional<String> problem = PasswordRules.verify(password, repeated);
            if (problem.isPresent()) {
                errors.println(problem.get());
                return EXIT_FAILURE;
            }
            output.println("password-hash: " + PasswordHash.create(password).format());
            return EXIT_SUCCESS;
        } finally {
            Arrays.fill(password, '\0');
            Arrays.fill(repeated, '\0');
        }
    }

    /** Starts the worker after the checks. A test gives another starter, so that it never reaches the network. */
    @FunctionalInterface
    interface WorkerStarter {
        int start(FactoryConfiguration configuration, Provider provider, RetrySettings retries, String token,
                  PrintStream errors, DefinitionChoice definition)
                throws InterruptedException, StartupException;
    }

    static int run(String[] arguments, Map<String, String> environment, PrintStream errors) {
        return run(arguments, environment, errors, StartChecks::readTokenFromGh, Main::runWorker, new ProcessGit());
    }

    /** Runs the checks in order, so that a wrong argument or environment stops the factory before any network. */
    static int run(String[] arguments, Map<String, String> environment, PrintStream errors,
                   StartChecks.TokenSource ghToken,
                   WorkerStarter workerStarter, Git git) {
        WorkerFileFinder finder = WorkerFileFinder.ofCurrentFolder(Path.of(System.getProperty("user.home")),
                Path.of("").toAbsolutePath());
        return run(arguments, environment, errors, ghToken, workerStarter, git, finder, Main::connectToGitHub);
    }

    static int run(String[] arguments, Map<String, String> environment, PrintStream errors,
                   StartChecks.TokenSource ghToken,
                   WorkerStarter workerStarter, Git git, WorkerFileFinder finder,
                   CreateCommand.GitHubConnector gitHubConnector) {
        try {
            RunOptions options = readRunOptions(arguments);
            LoadedConfiguration loaded = readConfiguration(options, finder, errors);
            FactoryConfiguration configuration = options.feature()
                    .map(loaded.configuration()::forFeature)
                    .orElse(loaded.configuration());
            ConfigurationLoader.verifyReadOnlyMounts(configuration);
            ConfigurationReport.describe(configuration, loaded.keysFromFile()).forEach(errors::println);
            Optional<Path> definitionFolder = options.verifyDefinitionFolder();
            RetrySettings retries = readRetrySettings();
            StartChecks.verifyCredential(environment, configuration.claude().provider());
            verifyCommands(configuration, environment.getOrDefault("PATH", ""));
            if (configuration.feature().isPresent()) {
                String token = StartChecks.readToken(environment, ghToken);
                new FeatureIssueCheck(gitHubConnector.connect(configuration.repository(), token))
                        .verifyIsOpenIssue(configuration.feature().get().issueNumber());
            }
            WorkFolderUse workFolderUse = () -> {
                Gatekeeper.ensure(configuration.gatekeeperDirectory().toAbsolutePath(),
                        configuration.repository().sshUrl());
                String token = StartChecks.readToken(environment, ghToken);
                cloneRepositoryIfMissing(configuration, git);
                DefinitionChoice definition = chooseDefinition(options, definitionFolder, configuration, git);
                Provider provider = Providers.create(configuration, environment);
                errors.println(provider.describe());
                return workerStarter.start(configuration, provider, retries, token, errors, definition);
            };
            return runInWorkFolder(configuration, workFolderUse);
        } catch (StartupException | ConfigurationException | GitException | GitHubException exception) {
            errors.println(exception.getMessage());
            return EXIT_FAILURE;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            errors.println("The factory was interrupted.");
            return EXIT_FAILURE;
        }
    }

    /** The part of a run that writes into the work folder: the preparation of the folder, and then the worker. */
    @FunctionalInterface
    private interface WorkFolderUse {
        int run() throws InterruptedException, StartupException;
    }

    /** Only a feature factory locks its work folder. It keeps the lock until its worker ends. */
    private static int runInWorkFolder(FactoryConfiguration configuration, WorkFolderUse workFolderUse)
            throws InterruptedException, StartupException {
        if (configuration.feature().isEmpty()) {
            return workFolderUse.run();
        }
        try (WorkFolderLock lock = WorkFolderLock.acquire(configuration.workDirectory())) {
            return workFolderUse.run();
        }
    }

    /**
     * A configuration, and the key paths that its worker.yaml gives.
     *
     * @param keysFromFile empty in the default mode
     */
    record LoadedConfiguration(FactoryConfiguration configuration, Set<String> keysFromFile) {
    }

    /** With --defaults, the default configuration of the repository of the current folder. Else, worker.yaml. */
    static LoadedConfiguration readConfiguration(RunOptions options, WorkerFileFinder finder, PrintStream errors)
            throws StartupException, ConfigurationException {
        if (!options.defaults()) {
            Path file = options.findConfigurationFile(finder);
            return new LoadedConfiguration(ConfigurationLoader.load(file), ConfigurationLoader.listKeyPaths(file));
        }
        RepositoryName repository = finder.findRepository();
        Path ignoredFile = finder.findDefaultConfigurationFile(repository);
        if (Files.exists(ignoredFile)) {
            errors.println("The worker ignores the file " + ignoredFile + ", because of the option --defaults.");
        }
        return new LoadedConfiguration(DefaultConfiguration.forRepository(repository, finder.home()), Set.of());
    }

    /** --definition wins. In the default mode, the default branch decides. Else, .factory of the default branch. */
    private static DefinitionChoice chooseDefinition(RunOptions options, Optional<Path> definitionFolder,
                                                     FactoryConfiguration configuration, Git git)
            throws StartupException {
        if (definitionFolder.isPresent()) {
            return DefinitionChoice.ofFolder(definitionFolder.get());
        }
        if (options.defaults()) {
            return new DefaultDefinitionChooser(git).choose(configuration.cloneDirectory(),
                    configuration.workDirectory());
        }
        return DefinitionChoice.ofDefaultBranch();
    }

    /** Only a wrong system property is a startup failure. Another IllegalArgumentException is a defect. */
    static RetrySettings readRetrySettings() throws StartupException {
        try {
            return RetrySettings.fromSystemProperties();
        } catch (IllegalArgumentException exception) {
            throw new StartupException(exception.getMessage());
        }
    }

    /** The worker owns its clone. A clone that exists stays as it is. */
    static void cloneRepositoryIfMissing(FactoryConfiguration configuration, Git git) {
        Path clone = configuration.cloneDirectory();
        if (Files.exists(clone)) {
            return;
        }
        try {
            Files.createDirectories(clone.toAbsolutePath().getParent());
        } catch (IOException exception) {
            throw new GitException("Cannot create the work folder " + clone.getParent(), exception);
        }
        git.cloneRepository(configuration.repository().sshUrl(), clone);
    }

    /** A wrong command shows the usage of all the commands, not only of run. */
    private static RunOptions readRunOptions(String[] arguments) throws StartupException {
        try {
            return RunOptions.parse(arguments);
        } catch (StartupException exception) {
            throw new StartupException(USAGE);
        }
    }

    private static void verifyCommands(FactoryConfiguration configuration, String path) throws StartupException {
        List<String> commands = configuration.isolationMode() == IsolationMode.CONTAINER
                ? StartChecks.listRequiredCommandsForContainers()
                : StartChecks.listRequiredCommands(configuration.claude().command());
        StartChecks.verifyCommandsOnPath(commands, path);
    }

    private static GitHubClient connectToGitHub(RepositoryName repository, String token) {
        return new HttpGitHubClient(GITHUB_API, token, repository, createHttpClient());
    }

    static HttpClient createHttpClient() {
        return HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
    }

    private static int runWorker(FactoryConfiguration configuration, Provider provider, RetrySettings retries,
                                 String token, PrintStream errors,
                                 DefinitionChoice definition)
            throws InterruptedException, StartupException {
        IsolationStart.verifyWorktreesOfTheMode(configuration);
        IsolationStart.prepareWorktreeAttributes(configuration);
        AtomicReference<LiveSessions> liveSessionsOfTheWorker = new AtomicReference<>();
        Optional<ContainerEnvironment> containers = createContainerEnvironment(configuration,
                issueNumber -> liveSessionsOfTheWorker.get().isOpen(issueNumber));
        IssueEnvironment environment = containers.<IssueEnvironment>map(container -> container)
                .orElseGet(() -> createSameUserEnvironment(configuration));
        LiveFiles liveFiles = installLiveFiles(environment.liveFolder());
        GitHubClient gitHub = connectToGitHub(configuration.repository(), token);
        GitHubAccount gitHubAccount = gitHub.authenticatedAccount();
        String workerLogin = gitHubAccount.login();
        SharedState shared = SharedState.create(configuration, provider);
        if (containers.isPresent()) {
            IsolationStart.startContainers(containers.get(), configuration, provider, System.getenv(),
                    shared.usage());
        }
        ClaudeAgentRunner agentRunner = new ClaudeAgentRunner(configuration.claude(), Clock.systemUTC(), provider,
                environment);
        findIgnoredBuildVariables(configuration, environment).ifPresent(errors::println);
        Git git = environment.worktreeGit().withCommitIdentity(configuration.commitIdentity());
        DefinitionSource source = createDefinitionSource(git, configuration, definition.folder());
        source.refresh();
        DefinitionSource definitions = prepareFeatureDefinitions(configuration, gitHub, git, source);
        DefinitionReport.describe(definition, definitions).forEach(errors::println);
        BuildRunner buildRunner = new BuildRunner(environment);
        LiveSessions liveSessions = createLiveSessions(configuration, provider, liveFiles, environment);
        liveSessionsOfTheWorker.set(liveSessions);
        IssueWorkflow workflow = createWorkflow(configuration, gitHub, git, agentRunner, buildRunner,
                workerLogin, liveSessions, shared, definitions, retries, environment);
        ExecutorService executor = Executors.newFixedThreadPool(configuration.limits().parallelIssues());
        PhaseStopper phaseStopper = new PhaseStopper(agentRunner, buildRunner,
                new WorkspaceLayout(configuration.workDirectory()), liveSessions, new LiveFileCollector(environment));
        Worker worker = new Worker(configuration, gitHub, workflow, definitions, phaseStopper, shared.pageRequests(),
                workerLogin, executor, liveSessions, Clock.systemUTC(), shared.board(), shared.factorySwitch(),
                shared.collectionSwitch(), shared.lostIssues(), shared.events(), environment.resultFiles());
        AvatarDownload avatarDownload = new AvatarDownload(createHttpClient());
        startAvatarDownload(configuration, gitHubAccount, avatarDownload);
        Optional<WebServer> webServer = createWebServer(configuration, shared, liveSessions, provider.hasLiveMode(),
                createLabelWriter(gitHub),
                definitions, () -> worker.findFeatureWarning().or(definitions::warning),
                worker::countUsedSlots, worker::countRunningWork, worker::requestEarlyPoll,
                environment.sessionFiles(), new FactoryAccount(workerLogin, avatarDownload));
        startWebServerIfPresent(webServer, configuration, errors, worker);
        ContinueRequestWatcher continueWatcher = environment.liveFolder().createContinueWatcher(() -> {
            shared.board().recordRequestChange();
            worker.requestEarlyPoll();
        });
        startContinueWatcher(continueWatcher, errors);
        if (provider.readsUsageWindows() && containers.isEmpty()) {
            new UsageProbe(configuration.claude().command(), System.getenv(), Clock.systemUTC(),
                    UsageProbe.DEFAULT_TIMEOUT).startRecording(shared.usage());
        }
        Runtime.getRuntime().addShutdownHook(createShutdownHook(worker, webServer));
        try {
            worker.runUntilStopped();
            worker.shutDown(LOOP_END_TIMEOUT);
        } finally {
            continueWatcher.close();
            webServer.ifPresent(WebServer::stop);
        }
        if (!worker.foundACredentialMismatch()) {
            errors.println("The factory stopped.");
            return EXIT_SUCCESS;
        }
        errors.println("The factory stopped: a claude session did not use the credential of the provider "
                + provider.name().configurationValue() + ".");
        return EXIT_CREDENTIAL_MISMATCH;
    }

    private static IssueEnvironment createSameUserEnvironment(FactoryConfiguration configuration) {
        Path claudeHome = findClaudeHome(System.getenv(), Path.of(System.getProperty("user.home")));
        return new SameUserEnvironment(claudeHome, configuration.liveDirectory(), System.getenv());
    }

    /** Only the isolation mode container has containers. */
    private static Optional<ContainerEnvironment> createContainerEnvironment(FactoryConfiguration configuration,
            IntPredicate hasOpenLiveConversation) {
        return configuration.containerSettings().map(settings -> new ContainerEnvironment(new DockerCommand(),
                configuration.repository(), configuration.workDirectory(), configuration.cloneDirectory(), settings,
                hasOpenLiveConversation));
    }

    /** The command create writes JAVA_HOME to worker.yaml, so the owner must know that it has no effect. */
    static Optional<String> findIgnoredBuildVariables(FactoryConfiguration configuration,
                                                      IssueEnvironment environment) {
        if (environment.usesBuildVariablesOfTheMachine() || configuration.buildEnvironment().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of("The worker ignores build.environment of worker.yaml: the builds run in a container, and"
                + " its image sets the variables of the tools.");
    }

    /** A feature factory starts its feature, and then merges into the feature branch. */
    static DefinitionSource prepareFeatureDefinitions(FactoryConfiguration configuration, GitHubClient gitHub,
                                                      Git git, DefinitionSource source)
            throws StartupException {
        if (configuration.feature().isEmpty()) {
            return source;
        }
        FeatureTarget feature = configuration.feature().get();
        new FeatureStart(gitHub, git.defaultBranch(configuration.cloneDirectory())).prepare(feature, source);
        return new FeatureDefinitionSource(source, feature.branch());
    }

    /** API key mode has no live mode: an interactive claude gets no answer with the key. */
    private static LiveSessions createLiveSessions(FactoryConfiguration configuration, Provider provider,
                                                   LiveFiles liveFiles, IssueEnvironment environment) {
        if (!provider.hasLiveMode()) {
            return new UnavailableLiveSessions(liveFiles);
        }
        return new TmuxLiveSessions(configuration.claude(), liveFiles, environment.liveConversations(),
                System.getenv(), TmuxLiveSessions.DEFAULT_OPEN_TIMEOUT, configuration.terminalCommand());
    }

    /** With --definition, the definition folder. Else, the folder .factory of the default branch. */
    private static DefinitionSource createDefinitionSource(Git git, FactoryConfiguration configuration,
                                                           Optional<Path> definitionFolder)
            throws StartupException {
        if (definitionFolder.isPresent()) {
            return new FolderDefinitionVersions(definitionFolder.get(),
                    DefinitionCopies.inWorkFolder(configuration.workDirectory()), BuiltInDefinition.load());
        }
        return createDefinitionVersions(git, configuration);
    }

    /**
     * The default branch is read once, at the start. The first poll reads its definition: until a version loads,
     * the worker takes no new issue.
     */
    private static GitDefinitionVersions createDefinitionVersions(Git git, FactoryConfiguration configuration)
            throws StartupException {
        Path clone = configuration.cloneDirectory();
        try {
            return new GitDefinitionVersions(git, clone, git.defaultBranch(clone), BuiltInDefinition.load());
        } catch (GitException exception) {
            throw new StartupException("The factory cannot read the default branch of the clone " + clone + ": "
                    + exception.getMessage());
        }
    }

    /** Only the web page shows the avatar, so a worker without a web section does not download it. */
    static Optional<Thread> startAvatarDownload(FactoryConfiguration configuration, GitHubAccount account,
                                                AvatarDownload download) {
        return configuration.web().flatMap(settings -> account.avatarAddress()).map(download::start);
    }

    /** The page gets only the label request of the GitHub client. */
    static LabelWriter createLabelWriter(GitHubClient gitHub) {
        return gitHub::addLabel;
    }

    /**
     * Without a web section, the worker serves no page. The page gets only a label writer, never the GitHub
     * client.
     *
     * @param liveModeAvailable false when the provider has no live mode: the page then hides the live buttons
     * @param definitions       the definition version of each record, for the limits and the block target of its card
     * @param warning           the reason why the feature is not open, or why the definition does not load
     * @param account           the GitHub account of the factory, for the settings page
     */
    static Optional<WebServer> createWebServer(FactoryConfiguration configuration, SharedState shared,
                                               LiveSessions liveSessions, boolean liveModeAvailable,
                                               LabelWriter labels, DefinitionLookup definitions,
                                               Supplier<Optional<String>> warning,
                                               IntSupplier usedSlots, IntSupplier runningWork,
                                               Runnable earlyPollRequest,
                                               SessionFiles sessionFiles, FactoryAccount account) {
        ConsoleRenderer console = new ConsoleRenderer(shared.consoleLines(), ZoneId.systemDefault(),
                Clock.systemUTC());
        return configuration.web().map(settings -> new WebServer(settings,
                createLogin(settings, configuration.feature()),
                new PageModelSource(shared.board(), shared.factorySwitch(), shared.collectionSwitch(), shared.usage(),
                        shared.guard(),
                        shared.contexts(), new LiveContextReader(sessionFiles), liveSessions, liveModeAvailable,
                        shared.pageRequests(),
                        new WorkspaceLayout(configuration.workDirectory()), configuration, definitions,
                        warning, usedSlots, runningWork, Clock.systemUTC()),
                createPages(console, account), shared.board(),
                new PageActions(labels, shared.pageRequests(), liveSessions, liveModeAvailable, shared.board(),
                        shared.factorySwitch(), shared.collectionSwitch(), earlyPollRequest, definitions),
                console,
                new ReviewResultsStore(configuration.workDirectory()),
                new ReviewResultsPage(configuration.repository().fullName(), ZoneId.systemDefault()), account));
    }

    /** The console page and the lines of the console read the same log events. */
    private static WebPages createPages(ConsoleRenderer console, FactoryAccount account) {
        return new WebPages(new BoardPage(ZoneId.systemDefault()),
                new ConsolePage(ZoneId.systemDefault(), console),
                new SettingsPage(ZoneId.systemDefault(), FactoryVersion.current(), account));
    }

    /** Without a password hash, the page has no login. */
    static PageLogin createLogin(WebSettings settings, Optional<FeatureTarget> feature) {
        return settings.passwordHash()
                .<PageLogin>map(hash -> new PasswordLogin(hash, Clock.systemDefaultZone(), new SecureRandom(),
                        nameSessionCookie(feature)))
                .orElseGet(NoPasswordLogin::new);
    }

    /** The boards of a normal factory and of the feature factories on one host keep separate logins. */
    private static String nameSessionCookie(Optional<FeatureTarget> feature) {
        return SESSION_COOKIE_NAME + feature.map(target -> "_feature_" + target.issueNumber()).orElse("");
    }

    /** A web server that cannot start stops the worker before its first poll. */
    private static void startWebServerIfPresent(Optional<WebServer> webServer, FactoryConfiguration configuration,
                                                PrintStream errors, Worker worker) throws StartupException {
        if (webServer.isEmpty()) {
            return;
        }
        try {
            startWebServer(webServer.get(), configuration.web().orElseThrow(), errors);
        } catch (StartupException exception) {
            worker.shutDown(SHUTDOWN_TIMEOUT);
            throw exception;
        }
    }

    static void startWebServer(WebServer webServer, WebSettings settings, PrintStream errors)
            throws StartupException {
        try {
            webServer.start();
        } catch (IOException exception) {
            throw new StartupException("The web page cannot listen on " + settings.address() + ":" + settings.port()
                    + ": " + exception.getMessage());
        }
        errors.println("The web page is at " + describeWebAddress(settings.address(), webServer.port()));
        findWebWarning(settings).ifPresent(errors::println);
    }

    static String describeWebAddress(WebSettings settings) {
        return describeWebAddress(settings.address(), settings.port());
    }

    private static String describeWebAddress(String address, int port) {
        String host = address.contains(":") ? "[" + address + "]" : address;
        return "http://" + host + ":" + port + "/";
    }

    /**
     * Only a loopback address keeps the plain HTTP on this computer. An address that is not known also warns. A
     * page without a password always gets a line.
     */
    static Optional<String> findWebWarning(WebSettings settings) {
        boolean isLoopback = isLoopbackAddress(settings.address());
        if (settings.passwordHash().isEmpty()) {
            return Optional.of(isLoopback ? NO_PASSWORD_NOTE : LAN_WITHOUT_PASSWORD_WARNING);
        }
        return isLoopback ? Optional.empty() : Optional.of(LAN_WARNING);
    }

    private static boolean isLoopbackAddress(String address) {
        try {
            return InetAddress.getByName(address).isLoopbackAddress();
        } catch (UnknownHostException exception) {
            return false;
        }
    }

    /** The claude home holds the session files of the live sessions. */
    static Path findClaudeHome(Map<String, String> environment, Path userHome) {
        String configured = environment.getOrDefault(CLAUDE_HOME_VARIABLE, "");
        return configured.isBlank() ? userHome.resolve(".claude") : Path.of(configured.strip());
    }

    /** Without the watch the worker still works: it sees /factory:continue at the next poll. */
    private static void startContinueWatcher(ContinueRequestWatcher watcher, PrintStream errors) {
        try {
            watcher.start();
        } catch (IOException exception) {
            errors.println("The worker sees /factory:continue only at the next poll: " + exception.getMessage());
        }
    }

    /** The install runs before the first poll: a live folder that is not private stops the start. */
    private static LiveFiles installLiveFiles(LiveFolder liveFolder) throws StartupException {
        LiveFiles liveFiles = new LiveFiles(liveFolder);
        try {
            liveFiles.install();
        } catch (IllegalStateException | UncheckedIOException | UnsupportedOperationException exception) {
            throw new StartupException(describeLiveFilesFailure(exception));
        }
        return liveFiles;
    }

    private static String describeLiveFilesFailure(RuntimeException exception) {
        if (exception instanceof UnsupportedOperationException) {
            return "The factory needs a file system with POSIX permissions for the live folder.";
        }
        Throwable cause = exception.getCause();
        return cause == null ? exception.getMessage() : exception.getMessage() + ": " + cause.getMessage();
    }

    /** On Ctrl-C or a kill, the hook ends the claude process groups. They lead their own sessions and get no signal. */
    static Thread createShutdownHook(Worker worker, Optional<WebServer> webServer) {
        return new Thread(() -> {
            webServer.ifPresent(WebServer::stop);
            worker.shutDown(SHUTDOWN_TIMEOUT);
        }, "factory-shutdown");
    }

    private static IssueWorkflow createWorkflow(FactoryConfiguration configuration, GitHubClient gitHub, Git git,
                                                ClaudeAgentRunner agentRunner, BuildRunner buildRunner,
                                                String workerLogin,
                                                LiveSessions liveSessions, SharedState shared,
                                                DefinitionSource definitions, RetrySettings retries,
                                                IssueEnvironment environment) {
        WorkspaceLayout layout = new WorkspaceLayout(configuration.workDirectory());
        OwnershipGuard ownershipGuard = new GitHubOwnershipGuard(gitHub, workerLogin);
        return new IssueWorkflow(configuration, gitHub, git, agentRunner, definitions,
                buildRunner, MERGE_RETRY_DELAY, shared.guard(), layout, workerLogin, liveSessions,
                shared.board(), shared.contexts(), shared.pageRequests(), retries, ownershipGuard,
                shared.lostIssues(), shared.events(), environment);
    }
}
