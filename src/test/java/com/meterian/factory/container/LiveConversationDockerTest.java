package com.meterian.factory.container;

import static com.meterian.factory.testing.TemporaryRepository.createBare;
import static com.meterian.factory.testing.TemporaryRepository.createClone;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.agent.LiveFiles;
import com.meterian.factory.agent.LiveSessionException;
import com.meterian.factory.agent.TmuxLiveSessions;
import com.meterian.factory.configuration.ClaudeSettings;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.ContinueRequestWatcher;
import com.meterian.factory.testing.TestTools;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs the live conversation with the fake claude in tmux, in a container of a real Docker. */
class LiveConversationDockerTest {

    private static final int ISSUE = 7;
    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final String LINK = "https://claude.ai/code/session_FAKE123";
    /** The owner types this text, and claude gives it to the hook of the settings file. */
    private static final String TYPE_CONTINUE = """
            hook=$(jq -r '.hooks.UserPromptSubmit[0].hooks[0].command' /workspace/live/issue-7.settings.json)
            echo '{"prompt": "/factory:continue"}' | sh -c "$hook" || echo "exit code $?"
            """;

    private static RealDocker docker;
    private static String image;

    @TempDir
    Path directory;

    private final RepositoryName repository = new RepositoryName("Tests", UUID.randomUUID().toString());
    private final String namePrefix = "rossumworks-tests-" + repository.name();
    private final String container = namePrefix + "-issue-7";
    private String conversationImage = image;
    private String proxy;
    private Path workFolder;
    private Path clone;
    private Path worktree;
    private ContainerEnvironment environment;
    private TmuxLiveSessions sessions;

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
        startWorker();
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
    void theSessionRunsInTheCloneWithTheLiveFilesOfTheContainer() throws Exception {
        UUID sessionId = UUID.randomUUID();
        prepareConversation("");

        assertThat(sessions.open(ISSUE, sessionId, worktree, TestTools.ALLOWED_TOOLS)).isEqualTo(LINK);

        assertThat(sessions.isOpen(ISSUE)).isTrue();
        assertThat(execute("cat /tmp/directory.txt")).isEqualTo("/workspace/issue-7");
        assertThat(execute("cat /tmp/arguments.txt").lines()).containsSubsequence("--resume", sessionId.toString(),
                "--settings", "/workspace/live/issue-7.settings.json", "--plugin-dir", "/workspace/live/plugin");
        assertThat(execute("cut -d = -f 1 /tmp/environment.txt | grep -v ^FAKE_CLAUDE_ | sort").lines())
                .contains("HOME", "PATH", "HTTPS_PROXY")
                .doesNotContain("TMUX", "TMUX_PANE", "TERM_PROGRAM", "TERM_PROGRAM_VERSION");
        assertThat(execute("grep -E '^(LANG|CLAUDE_CONFIG_DIR|TERM)=' /tmp/environment.txt | sort"))
                .isEqualTo("CLAUDE_CONFIG_DIR=/claude\nLANG=C.UTF-8\nTERM=tmux-256color");
        assertThat(execute("cd /workspace/live && stat -c '%a %n' . issue-7.launch.sh continue-hook.sh"
                + " plugin/commands/continue.md plugin/.claude-plugin/plugin.json")).isEqualTo("""
                700 .
                700 issue-7.launch.sh
                755 continue-hook.sh
                644 plugin/commands/continue.md
                644 plugin/.claude-plugin/plugin.json""");
        assertThat(workFolder.resolve("live")).doesNotExist();
    }

    @Test
    void aSecondTerminalWindowTakesTheSessionFromTheFirst() throws Exception {
        openConversation("");

        sessions.openTerminal(ISSUE);
        waitUntil("test -n \"$(tmux -L rossumworks list-clients -F '#{client_pid}')\"");
        String firstClient = listClients();
        sessions.openTerminal(ISSUE);
        waitUntil("test \"$(tmux -L rossumworks list-clients -F '#{client_pid}')\" != '" + firstClient + "'");

        assertThat(listClients().lines()).singleElement().isNotEqualTo(firstClient);
        assertThat(sessions.isOpen(ISSUE)).isTrue();
    }

    @Test
    void continueCallsTheListenerAndTheCloseBringsTheFiles() throws Exception {
        openConversation("");
        Semaphore newRequests = new Semaphore(0);
        try (ContinueRequestWatcher watcher = environment.liveFolder().createContinueWatcher(newRequests::release)) {
            watcher.start();
            execute("echo agreed > agreed.txt; git add agreed.txt; git -c user.name=a -c user.email=a commit -qm agreed");
            assertThat(sessions.isContinueRequested(ISSUE)).isFalse();

            assertThat(execute(TYPE_CONTINUE)).isEqualTo("exit code 2");

            assertThat(newRequests.tryAcquire(LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
        }
        assertThat(sessions.isContinueRequested(ISSUE)).isTrue();
        assertThat(worktree.resolve("agreed.txt")).doesNotExist();

        closeAndCollect();

        assertThat(sessions.isOpen(ISSUE)).isFalse();
        assertThat(worktree.resolve("agreed.txt")).hasContent("agreed\n");
        assertThat(environment.worktreeGit().hasUncommittedChanges(worktree)).isTrue();
        sessions.clearContinueRequest(ISSUE);
        assertThat(sessions.isContinueRequested(ISSUE)).isFalse();
    }

    /** Else, the next check of the watcher continues an issue that the owner blocked. */
    @Test
    void aClearAlsoDeletesARequestThatTheWatcherDidNotSee() throws Exception {
        openConversation("");
        execute(TYPE_CONTINUE);

        sessions.clearContinueRequest(ISSUE);

        assertThat(((ContainerLiveFolder) environment.liveFolder()).moveContinueRequestsToTheHost()).isFalse();
        assertThat(sessions.isContinueRequested(ISSUE)).isFalse();
    }

    /** The function lets bash run the trap at once, because bash does not wait for a program in the foreground. */
    @Test
    void theCloseGivesClaudeTimeAndThenEndsTheOtherProcesses() throws Exception {
        openConversation("""
                sleep() { command sleep "$@" & wait $!; }
                trap 'command sleep 1; echo saved > /claude/saved.txt; exit 0' HUP
                setsid env -u CLAUDE_CONFIG_DIR sleep 1234 > /dev/null 2>&1 &
                """);
        waitUntil("ps | grep -v grep | grep 'sleep 1234'");

        closeAndCollect();

        assertThat(execute("cat /claude/saved.txt")).isEqualTo("saved");
        assertThat(execute("ps")).doesNotContain("sleep 1234", "tmux");
    }

    @Test
    void theNextWorkerFindsTheOpenConversationAndItsFiles() throws Exception {
        openConversation("");
        execute("echo agreed > agreed.txt");

        startWorker();
        environment.recover(worktree);

        assertThat(sessions.isOpen(ISSUE)).isTrue();
        assertThat(worktree.resolve("agreed.txt")).doesNotExist();
        closeAndCollect();
        assertThat(worktree.resolve("agreed.txt")).hasContent("agreed\n");
    }

    @Test
    void aStoppedContainerHasNoOpenConversationAndItsFilesArriveAtTheRecover() throws Exception {
        openConversation("");
        execute("echo agreed > agreed.txt");
        docker.run("container", "kill", container);

        assertThat(sessions.isOpen(ISSUE)).isFalse();
        environment.recover(worktree);

        assertThat(worktree.resolve("agreed.txt")).hasContent("agreed\n");
    }

    /** A note on GitHub shows the message, so a mention or a link of the agent must have no effect. */
    @Test
    void theErrorTextOfATmuxOfTheAgentIsShortCode() throws Exception {
        prepareConversationWithATmuxOfTheAgent("""
                echo '@octocat [link](https://example.com) <img src=x>' >&2
                head -c 3000000 /dev/zero | tr '\\0' x >&2
                exit 1
                """);

        assertThatThrownBy(() -> sessions.open(ISSUE, UUID.randomUUID(), worktree, TestTools.ALLOWED_TOOLS))
                .isInstanceOf(LiveSessionException.class)
                .hasMessageStartingWith("The command tmux new-session failed:"
                        + " ` @octocat [link](https://example.com) <img src=x> xxx")
                .hasMessageEndingWith("x `")
                .satisfies(failure -> assertThat(failure.getMessage()).hasSizeLessThan(5_000));
    }

    @Test
    void theOutputOfATmuxOfTheAgentHasAMaximumSize() throws Exception {
        prepareConversationWithATmuxOfTheAgent("exec head -c 5000000 /dev/zero\n");

        assertThatThrownBy(() -> sessions.isOpen(ISSUE)).isInstanceOf(DockerException.class)
                .hasMessage("The output of tmux in the container is too large.");
    }

    /** In this image, the first folder of PATH is a folder of the user. */
    private void prepareConversationWithATmuxOfTheAgent(String script) throws IOException {
        conversationImage = docker.buildImage("user-path");
        startWorker();
        prepareConversation("");
        docker.run("container", "exec", container, "sh", "-c", "mkdir -p /home/factory/bin"
                + " && printf '%s' \"$1\" > /home/factory/bin/tmux && chmod +x /home/factory/bin/tmux", "test",
                "#!/bin/sh\n" + script);
    }

    /** The environment asks the sessions about the open conversation, and the sessions use the environment. */
    private void startWorker() throws IOException {
        environment = new ContainerEnvironment(docker.command(), repository, workFolder, clone,
                new ContainerSettings(conversationImage, "128m", List.of(), List.of()),
                issueNumber -> sessions.isOpen(issueNumber));
        LiveFiles liveFiles = new LiveFiles(environment.liveFolder());
        liveFiles.install();
        ClaudeSettings settings = new ClaudeSettings("/home/factory/claude", ClaudeSettings.DEFAULT_DISALLOWED_TOOLS);
        sessions = new TmuxLiveSessions(settings, liveFiles, environment.liveConversations(), System.getenv(), LIMIT,
                List.of(writeTerminal().toString()));
    }

    /** The program script gives the attach command a terminal, as a terminal window does. */
    private Path writeTerminal() throws IOException {
        Path terminal = Files.writeString(directory.resolve("terminal"), """
                #!/bin/sh
                exec setsid script -q -c "$*" /dev/null
                """);
        assertThat(terminal.toFile().setExecutable(true)).isTrue();
        return terminal;
    }

    private void openConversation(String commands) throws Exception {
        prepareConversation(commands);
        sessions.open(ISSUE, UUID.randomUUID(), worktree, TestTools.ALLOWED_TOOLS);
    }

    /** The session runs the commands, and then the fake claude in the same shell, so that a trap stays. */
    private void prepareConversation(String commands) {
        environment.prepare(worktree, new CommandContext(CommandType.LIVE_CONVERSATION, "main"));
        docker.run("container", "exec", container, "sh", "-c",
                "printf '%s' \"$1\" > /home/factory/claude && chmod +x /home/factory/claude", "test", """
                #!/bin/bash
                export FAKE_CLAUDE_ARGUMENTS=/tmp/arguments.txt
                export FAKE_CLAUDE_ENVIRONMENT=/tmp/environment.txt
                export FAKE_CLAUDE_DIRECTORY=/tmp/directory.txt
                export FAKE_CLAUDE_ANSWER=/tmp/answer.txt
                """ + commands + "source /usr/local/bin/claude-live\n");
    }

    /** The two steps of each close in the workflow. */
    private void closeAndCollect() {
        sessions.close(ISSUE);
        environment.collect(worktree, CommandType.LIVE_CONVERSATION);
    }

    private String listClients() {
        return execute("tmux -L rossumworks list-clients -F '#{client_pid}'");
    }

    private void waitUntil(String condition) throws InterruptedException {
        long deadline = System.nanoTime() + LIMIT.toNanos();
        while (!execute("if " + condition + " > /dev/null; then echo yes; fi").equals("yes")) {
            assertThat(System.nanoTime()).as("The condition is not true in time: " + condition).isLessThan(deadline);
            Thread.sleep(100);
        }
    }

    private String execute(String script) {
        return docker.run("container", "exec", "--workdir", "/workspace/issue-7", container, "sh", "-c", script);
    }
}
