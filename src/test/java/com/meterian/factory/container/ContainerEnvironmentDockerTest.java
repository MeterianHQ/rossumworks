package com.meterian.factory.container;

import com.meterian.factory.state.ActionType;
import static com.meterian.factory.testing.TemporaryRepository.createBare;
import static com.meterian.factory.testing.TemporaryRepository.createClone;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.agent.ClaudeAgentRunner;
import com.meterian.factory.agent.PhaseRequest;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.build.BuildOutcome;
import com.meterian.factory.build.BuildRunner;
import com.meterian.factory.build.BuildSettings;
import com.meterian.factory.configuration.ClaudeSettings;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandInput;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.IssueCommand;
import com.meterian.factory.environment.SessionFiles;
import com.meterian.factory.provider.SubscriptionProvider;
import com.meterian.factory.testing.TestTools;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs sessions with the fake claude and builds in a container of a real Docker. */
class ContainerEnvironmentDockerTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);
    /** The commands of a fake session that runs until its stop. */
    private static final String LONG_SESSION = "export FAKE_CLAUDE_SLEEP=300\n";

    private static RealDocker docker;
    private static String image;

    @TempDir
    Path directory;

    private final RepositoryName repository = new RepositoryName("Tests", UUID.randomUUID().toString());
    private final String namePrefix = "rossumworks-tests-" + repository.name();
    private final String container = namePrefix + "-issue-7";
    private String proxy;
    private Path workFolder;
    private Path clone;
    private Path worktree;
    private ContainerEnvironment environment;

    @BeforeAll
    static void buildImage() {
        docker = RealDocker.requireOrSkip();
        image = docker.buildImage("normal-user");
    }

    @BeforeEach
    void createWorktree() throws IOException {
        workFolder = Files.createDirectory(directory.resolve("work"));
        proxy = new ContainerNames(repository).nameProxyContainer(workFolder);
        clone = createClone(createBare(directory.resolve("origin.git")), workFolder.resolve("repository"));
        worktree = workFolder.resolve("issue-7");
        environment = createEnvironment(docker.command());
        environment.worktreeGit().addWorktree(clone, worktree, "factory/issue-7", "origin/main");
        environment.worktreeGit().excludeFactoryFolder(worktree);
    }

    @AfterEach
    void removeEverything() {
        environment.remove(worktree);
        docker.run("container", "rm", "--force", proxy);
        docker.run("volume", "rm", "--force", new ContainerNames(repository).nameClaudeVolume());
    }

    @Test
    void aSessionGetsThePromptAndItsFilesComeToTheHost() throws Exception {
        installClaude("echo work > work.txt\n");

        SessionReport report = createAgentRunner().runPhase(createRequest());

        assertThat(report.success()).isTrue();
        assertThat(report.resultText()).isEqualTo("ok");
        assertThat(execute("cat /tmp/prompt.txt")).isEqualTo("Fix it");
        assertThat(worktree.resolve("work.txt")).hasContent("work\n");
    }

    /** Point 5 of the integration tests of the design. */
    @Test
    void aStopEndsAProcessThatLeftItsProcessGroup() throws Exception {
        installClaude("setsid sleep 1234 > /dev/null 2>&1 &\n" + LONG_SESSION);
        ClaudeAgentRunner runner = createAgentRunner();
        CompletableFuture<SessionReport> session = startInBackground(runner);
        waitUntil("ps | grep -v grep | grep 'sleep 1234' && ps | grep -v grep | grep 'sleep 300'");

        runner.stopPhase(7);

        assertThat(session.get(LIMIT.toSeconds(), TimeUnit.SECONDS).stopped()).isTrue();
        assertThat(execute("ps")).doesNotContain("sleep 1234", "sleep 300", "claude");
    }

    /** Claude saves its session when it gets the signal. */
    @Test
    void aStopFirstAsksTheSessionToEnd() throws Exception {
        installClaude("""
                trap 'echo saved > /claude/saved.txt; exit 0' TERM
                touch /tmp/started
                sleep 300 &
                wait
                """);
        ClaudeAgentRunner runner = createAgentRunner();
        CompletableFuture<SessionReport> session = startInBackground(runner);
        waitUntil("test -e /tmp/started");

        runner.stopPhase(7);

        session.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
        assertThat(execute("cat /claude/saved.txt")).isEqualTo("saved");
    }

    /** Point 6 of the integration tests of the design. The docker client has the variables of the worker. */
    @Test
    void theContainerHasNoGitHubTokenAndNoVariableOfTheWorker() throws Exception {
        environment = createEnvironment(createDockerOfAWorkerWithSecrets());
        installClaude("");

        createAgentRunner().runPhase(createRequest());

        assertThat(execute("cat /tmp/environment.txt /proc/1/environ")).doesNotContain("secret");
        assertThat(execute("cut -d = -f 1 /tmp/environment.txt | grep -v ^FAKE_CLAUDE_ | sort").lines())
                .containsExactlyInAnyOrder("ALL_PROXY", "CLAUDE_CONFIG_DIR", "FTP_PROXY", "HOME", "HOSTNAME",
                        "HTTPS_PROXY", "HTTP_PROXY", "LANG", "NO_PROXY", "PATH", "PWD", "SHLVL", "_", "all_proxy",
                        "ftp_proxy", "http_proxy", "https_proxy", "no_proxy");
        assertThat(execute("grep -i _proxy= /tmp/environment.txt").lines()).containsExactlyInAnyOrder(
                "HTTP_PROXY=http://factory-proxy:8888", "http_proxy=http://factory-proxy:8888",
                "HTTPS_PROXY=http://factory-proxy:8888", "https_proxy=http://factory-proxy:8888",
                "NO_PROXY=localhost,127.0.0.1,::1", "no_proxy=localhost,127.0.0.1,::1",
                "FTP_PROXY=", "ftp_proxy=", "ALL_PROXY=", "all_proxy=");
        assertThat(docker.run("container", "inspect", proxy)).doesNotContain("secret");
        assertThat(execute("grep -E '^(HOME|CLAUDE_CONFIG_DIR)=' /tmp/environment.txt | sort"))
                .isEqualTo("CLAUDE_CONFIG_DIR=/claude\nHOME=/home/factory");
    }

    /** The owner can have a proxy with a password in the configuration of the docker client. */
    private DockerCommand createDockerOfAWorkerWithSecrets() throws IOException {
        Path clientConfiguration = Files.createDirectory(directory.resolve("docker-configuration"));
        String proxy = "\"http://owner:secret@proxy.example.com\"";
        Files.writeString(clientConfiguration.resolve("config.json"), "{\"proxies\": {\"default\": {\"httpProxy\": "
                + proxy + ", \"httpsProxy\": " + proxy + ", \"ftpProxy\": " + proxy + ", \"allProxy\": " + proxy
                + ", \"noProxy\": \"secret.example.com\"}}}");
        String host = docker.run("context", "inspect", "--format", "{{.Endpoints.docker.Host}}");
        Path program = Files.writeString(directory.resolve("docker"), """
                #!/bin/sh
                export DOCKER_HOST='%s' DOCKER_CONFIG='%s'
                export GH_TOKEN=secret GITHUB_TOKEN=secret FACTORY_GITHUB_TOKEN=secret VARIABLE_OF_THE_WORKER=secret
                exec docker "$@"
                """.formatted(host, clientConfiguration));
        assertThat(program.toFile().setExecutable(true)).isTrue();
        return new DockerCommand(program.toString(), Duration.ofMinutes(5));
    }

    /** Point 8 of the integration tests of the design, for a worker that stops its actions. */
    @Test
    void theWorkOfASessionArrivesWhenTheWorkerStops() throws Exception {
        installClaude("echo work > work.txt\n" + LONG_SESSION);
        ClaudeAgentRunner runner = createAgentRunner();
        CompletableFuture<SessionReport> session = startInBackground(runner);
        waitUntil("ps | grep -v grep | grep 'sleep 300'");

        runner.refuseNewPhases();
        runner.stopPhase(7);
        session.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
        ContainerEnvironment nextEnvironment = createEnvironment(docker.command());
        nextEnvironment.recover(worktree);

        assertThat(worktree.resolve("work.txt")).hasContent("work\n");
        assertThat(nextEnvironment.takeNotes(worktree)).isEmpty();
    }

    /** Point 8 of the integration tests of the design, for a worker that ends without a stop of its actions. */
    @Test
    void theWorkOfASessionArrivesAfterACrashOfTheWorker() throws Exception {
        environment.prepare(worktree, new CommandContext(CommandType.CODING_SESSION, "main"));
        Process session = environment.createProcess(new IssueCommand(CommandType.CODING_SESSION, worktree,
                List.of("sh", "-c", "echo work > work.txt; sleep 300; echo late > work.txt"), Map.of(),
                CommandInput.FROM_WORKER)).start();
        waitUntil("ps | grep -v grep | grep 'sleep 300'");
        assertThat(worktree.resolve("work.txt")).doesNotExist();

        createEnvironment(docker.command()).recover(worktree);

        assertThat(worktree.resolve("work.txt")).hasContent("work\n");
        assertThat(session.waitFor(LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
        assertThat(execute("ps")).doesNotContain("sleep 300");
    }

    @Test
    void aBuildRunsInTheCloneWithItsVariablesAndWithoutTheFolderOfClaude() {
        BuildOutcome outcome = runBuild("""
                cat
                echo "$PWD $TOOL ${CLAUDE_CONFIG_DIR-none} ${GH_TOKEN-none}"
                """, Map.of("TOOL", "a value with spaces", "GH_TOKEN", "secret"));

        assertThat(outcome.outputTail().strip()).isEqualTo("/workspace/issue-7 a value with spaces none none");
        assertThat(outcome.passed()).isTrue();
    }

    @Test
    void aBuildGivesItsExitCodeAndItsErrorOutput() {
        BuildOutcome outcome = runBuild("echo broken >&2; exit 3", Map.of());

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.outputTail()).contains("broken");
    }

    @Test
    void aBuildThatReachesTheMemoryLimitGivesANoteThatNamesTheLimit() {
        assertThat(runBuild("tail /dev/zero", Map.of()).passed()).isFalse();

        assertThat(environment.takeNotes(worktree)).containsExactly("The container of the issue reached its memory"
                + " limit of 64m, and the system ended a process in it. You can increase isolation.memory in"
                + " worker.yaml.");
        assertThat(runBuild("true", Map.of()).passed()).isTrue();
        assertThat(environment.takeNotes(worktree)).isEmpty();
    }

    @Test
    void theSessionFilesComeFromTheVolumeAlsoWithoutTheContainer() {
        prepareSession();
        UUID session = UUID.randomUUID();
        UUID link = UUID.randomUUID();
        SessionFiles sessionFiles = environment.sessionFiles();
        assertThat(sessionFiles.isSaved(session, worktree)).isFalse();
        execute("""
                folder=/claude/projects/-workspace-issue-7
                mkdir -p $folder
                head -c 200000 /dev/zero | tr '\\0' a > $folder/%s.jsonl
                printf 'the end' >> $folder/%s.jsonl
                ln -s /etc/passwd $folder/%s.jsonl
                """.formatted(session, session, link));

        assertThat(sessionFiles.isSaved(session, worktree)).isTrue();
        assertThat(sessionFiles.readEnd(session, worktree, 7)).contains("the end");
        assertThat(sessionFiles.readEnd(session, worktree, 262_144).orElseThrow()).hasSize(200_007);
        assertThat(sessionFiles.isSaved(link, worktree)).isFalse();
        assertThat(sessionFiles.readEnd(link, worktree, 7)).isEmpty();

        environment.remove(worktree);
        assertThat(sessionFiles.isSaved(session, worktree)).isTrue();
        assertThat(sessionFiles.isSaved(link, worktree)).isFalse();
        assertThat(sessionFiles.readEnd(session, worktree, 7)).isEmpty();
    }

    @Test
    void theApiKeyFilesAreInTheVolumeUntilTheirDelete() {
        String key = "sk-ant-'quoted'";
        Path settings = environment.writeApiKeyFiles("an old key");
        assertThat(environment.writeApiKeyFiles(key)).isEqualTo(settings);
        prepareSession();

        assertThat(settings).isEqualTo(Path.of("/claude/credentials/api-key-settings.json"));
        assertThat(execute("cat " + settings))
                .contains("\"apiKeyHelper\" : \"/claude/credentials/api-key-helper.sh\"")
                .contains("Read(//claude/credentials/**)");
        assertThat(execute("/claude/credentials/api-key-helper.sh")).isEqualTo(key);
        assertThat(execute("stat -c '%a %n' /claude/credentials /claude/credentials/*")).isEqualTo("""
                700 /claude/credentials
                700 /claude/credentials/api-key-helper.sh
                600 /claude/credentials/api-key-settings.json""");

        environment.deleteApiKeyFiles();
        environment.deleteApiKeyFiles();
        assertThat(execute("test -e /claude/credentials || echo missing")).isEqualTo("missing");
    }

    private ContainerEnvironment createEnvironment(DockerCommand command) {
        return new ContainerEnvironment(command, repository, workFolder, clone,
                new ContainerSettings(image, "64m", List.of(), List.of()), issueNumber -> false);
    }

    private void prepareSession() {
        environment.prepare(worktree, new CommandContext(CommandType.CODING_SESSION, "main"));
    }

    /** The container keeps this program for the next prepare. It runs the commands and then the fake claude. */
    private void installClaude(String commands) {
        prepareSession();
        docker.run("container", "exec", container, "sh", "-c",
                "printf '%s' \"$1\" > /home/factory/claude && chmod +x /home/factory/claude", "test", """
                #!/bin/bash
                export FAKE_CLAUDE_STREAM=/opt/stream/success.jsonl
                export FAKE_CLAUDE_ARGUMENTS=/tmp/arguments.txt
                export FAKE_CLAUDE_ENVIRONMENT=/tmp/environment.txt
                export FAKE_CLAUDE_PROMPT=/tmp/prompt.txt
                """ + commands + "exec claude \"$@\"\n");
    }

    private ClaudeAgentRunner createAgentRunner() {
        ClaudeSettings settings = new ClaudeSettings("/home/factory/claude", ClaudeSettings.DEFAULT_DISALLOWED_TOOLS);
        return new ClaudeAgentRunner(settings, Clock.systemUTC(), new SubscriptionProvider(), environment);
    }

    private PhaseRequest createRequest() {
        return new PhaseRequest(7, ActionType.CODING, UUID.randomUUID(), true, worktree, "Fix it", TestTools.ALLOWED_TOOLS,
                new CommandContext(CommandType.CODING_SESSION, "main"));
    }

    private CompletableFuture<SessionReport> startInBackground(ClaudeAgentRunner runner) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return runner.runPhase(createRequest());
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
    }

    private BuildOutcome runBuild(String command, Map<String, String> variables) {
        return new BuildRunner(environment).run(worktree, "main", new BuildSettings(command, variables));
    }

    /** The command of the condition also fails while the container restarts. */
    private void waitUntil(String condition) throws InterruptedException {
        long deadline = System.nanoTime() + LIMIT.toNanos();
        while (!isTrueInTheContainer(condition)) {
            assertThat(System.nanoTime()).as("The condition is not true in time: " + condition).isLessThan(deadline);
            Thread.sleep(100);
        }
    }

    private boolean isTrueInTheContainer(String condition) {
        try {
            execute(condition);
            return true;
        } catch (DockerException exception) {
            return false;
        }
    }

    private String execute(String script) {
        return docker.run("container", "exec", container, "sh", "-c", script);
    }
}
