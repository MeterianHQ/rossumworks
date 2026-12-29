package com.meterian.factory.container;

import static com.meterian.factory.testing.TemporaryRepository.commitFile;
import static com.meterian.factory.testing.TemporaryRepository.createBare;
import static com.meterian.factory.testing.TemporaryRepository.createClone;
import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.agent.LiveFiles;
import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.agent.TmuxLiveSessions;
import com.meterian.factory.configuration.ClaudeSettings;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.environment.CommandInput;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.IssueCommand;
import com.meterian.factory.git.Git;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks the steps on the host with a fake docker. ContainerEnvironmentDockerTest checks the container. */
class ContainerEnvironmentTest {

    private static final String NAME = "rossumworks-octocat-hello-issue-7";
    private static final ContainerSettings SETTINGS =
            new ContainerSettings("my-image:1", "6g", List.of(), List.of());

    @TempDir
    Path directory;

    private FakeDocker docker;
    private Path clone;
    private Path worktree;
    private ContainerEnvironment environment;

    @BeforeEach
    void createEnvironment() throws IOException {
        docker = new FakeDocker(Files.createDirectory(directory.resolve("docker-folder")));
        Path workFolder = Files.createDirectory(directory.resolve("work"));
        clone = workFolder.resolve("repository");
        worktree = workFolder.resolve("issue-7");
        docker.answer("container ls", String.join("\t", NAME, workFolder.toString(), "hash", "running", NAME)
                + "\n");
        environment = new ContainerEnvironment(docker.command(), new RepositoryName("octocat", "hello"), workFolder,
                clone, SETTINGS, issueNumber -> false);
    }

    /** The agent can break the signal, for example with a file that is not correct. */
    @Test
    void theContainerRestartsAlsoWhenTheSignalAndTheMemoryCheckFail() throws Exception {
        docker.fail("container exec", "the signal failed");
        docker.fail("container inspect", "the check failed");
        Process client = new ProcessBuilder("sleep", "60").start();

        environment.stop(worktree, client);

        assertThat(client.isAlive()).isFalse();
        assertThat(docker.commands()).last().isEqualTo("container restart -t 0 " + NAME);
        assertThat(environment.takeNotes(worktree)).isEmpty();
    }

    @Test
    void aCommandThatEndedGetsNoSignalButTheContainerRestarts() throws Exception {
        Process client = new ProcessBuilder("true").start();
        client.waitFor();

        environment.stop(worktree, client);

        assertThat(docker.commands()).noneMatch(command -> command.startsWith("container exec"))
                .last().isEqualTo("container restart -t 0 " + NAME);
    }

    /** A session has the prompt on its input. A build must not wait for an input. */
    @Test
    void onlyACommandWithAnInputIsInteractive() {
        assertThat(createCommand(CommandInput.FROM_WORKER)).contains("--interactive");
        assertThat(createCommand(CommandInput.NONE)).doesNotContain("--interactive");
    }

    private List<String> createCommand(CommandInput input) {
        return environment.createProcess(new IssueCommand(CommandType.BUILD, worktree, List.of("true"), Map.of(),
                input)).command();
    }

    /** An agent could make a link in the worktree to a file of the owner. */
    @Test
    void noGitCommandOfTheWorkerWritesASymbolicLinkToTheWorktree() throws IOException {
        createClone(createBare(directory.resolve("origin.git")), clone);
        addLinkToTheTargetBranch("first-link");
        Git git = environment.worktreeGit();

        git.addWorktree(clone, worktree, "factory/issue-7", "origin/main");
        assertNoLink("first-link");
        Files.writeString(worktree.resolve("work.txt"), "work\n");
        git.commitAll(worktree, "The work");
        assertNoLink("first-link");
        addLinkToTheTargetBranch("second-link");
        git.rebase(worktree, "origin/main");
        assertNoLink("second-link");
        Files.delete(worktree.resolve("first-link"));
        git.resetHard(worktree, "HEAD");
        assertNoLink("first-link");
        assertThat(run(worktree, "ls-tree", "--name-only", "HEAD").lines())
                .containsExactly("a.txt", "first-link", "second-link", "target.txt", "work.txt");
        assertThat(run(worktree, "ls-tree", "HEAD", "first-link", "second-link").lines())
                .allMatch(line -> line.startsWith("120000 blob"));
    }

    private void addLinkToTheTargetBranch(String name) throws IOException {
        Files.createSymbolicLink(clone.resolve(name), Path.of("/etc/passwd"));
        run(clone, "add", name);
        commitFile(clone, "target.txt", name, "Add " + name);
        run(clone, "push", "-q", "origin", "main");
    }

    private void assertNoLink(String name) {
        assertThat(Files.isRegularFile(worktree.resolve(name), LinkOption.NOFOLLOW_LINKS)).isTrue();
        assertThat(worktree.resolve(name)).hasContent("/etc/passwd");
    }

    @Test
    void aTerminalWindowAttachesToTmuxInTheContainerAndDetachesTheOldClient() {
        List<String> command = environment.liveConversations().createAttachCommand(7, "rossumworks", "factory-issue-7");

        assertThat(command.getFirst()).endsWith("/docker");
        assertThat(command.subList(1, command.size())).containsExactly("exec", "-it", "--env", "LANG=C.UTF-8", NAME,
                "tmux", "-L", "rossumworks", "attach", "-d", "-t", "factory-issue-7");
    }

    /** Else, the worker starts an action next to an open live conversation. */
    @Test
    void aLiveConversationIsNotClosedWhenDockerDoesNotAnswer() throws IOException {
        docker.fail("container ls", "Cannot connect to the Docker daemon");
        docker.fail("container exec", "Cannot connect to the Docker daemon");
        LiveSessions sessions = createLiveSessions();

        assertThatThrownBy(() -> sessions.isOpen(7)).isInstanceOf(DockerException.class);
        assertThatThrownBy(() -> sessions.close(7)).isInstanceOf(DockerException.class);
    }

    @Test
    void anIssueWithoutAContainerHasNoLiveConversation() throws IOException {
        docker.answer("container ls", "");
        docker.fail("container exec", "No such container");
        LiveSessions sessions = createLiveSessions();

        assertThat(sessions.isOpen(7)).isFalse();
        assertThatCode(() -> sessions.close(7)).doesNotThrowAnyException();
    }

    /** The board can continue a blocked issue that has no container. */
    @Test
    void aContinueRequestOfTheBoardNeedsNoDocker() throws IOException {
        LiveSessions sessions = createLiveSessions();

        sessions.requestContinue(7);
        assertThat(sessions.isContinueRequested(7)).isTrue();
        assertThat(sessions.isContinueRequested(8)).isFalse();
        sessions.clearContinueRequest(7);

        assertThat(sessions.isContinueRequested(7)).isFalse();
        assertThat(docker.commands()).isEmpty();
    }

    /** A block closes the conversation of each issue, also of an issue that runs a build. */
    @Test
    void aCollectWithoutALiveConversationDoesNotRestartTheContainer() throws IOException {
        environment.collect(worktree, CommandType.LIVE_CONVERSATION);

        assertThat(docker.commands()).isEmpty();
    }

    private LiveSessions createLiveSessions() {
        ClaudeSettings settings = new ClaudeSettings("claude", ClaudeSettings.DEFAULT_DISALLOWED_TOOLS);
        return new TmuxLiveSessions(settings, new LiveFiles(environment.liveFolder()), environment.liveConversations(),
                Map.of(), Duration.ofSeconds(1), List.of("false"));
    }
}
