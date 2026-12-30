package com.meterian.factory.container;

import static com.meterian.factory.testing.TemporaryRepository.commitFile;
import static com.meterian.factory.testing.TemporaryRepository.createBare;
import static com.meterian.factory.testing.TemporaryRepository.createClone;
import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.git.GitException;
import com.meterian.factory.git.ProcessGit;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntPredicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Copies the files of an issue to a container in a real Docker and back. The test acts as the agent there. */
class IssueTransfersDockerTest {

    private static final long MAXIMUM_BUNDLE_BYTES = 1_000_000;

    private static RealDocker docker;
    private static String normalImage;

    @TempDir
    Path directory;

    private String image = normalImage;
    private final RepositoryName repository = new RepositoryName("Tests", UUID.randomUUID().toString());
    private final String namePrefix = "rossumworks-tests-" + repository.name();
    private final String container = namePrefix + "-issue-7";
    private final AtomicBoolean hasOpenLiveConversation = new AtomicBoolean();
    private final ProcessGit git = ProcessGit.createWithoutSymbolicLinks();
    private Path clone;
    private String proxy;
    private Path workFolder;
    private Path worktree;
    private IssueTransfers transfers;

    @BeforeAll
    static void buildImage() {
        docker = RealDocker.requireOrSkip();
        normalImage = docker.buildImage("normal-user");
    }

    @BeforeEach
    void createWorktree() throws IOException {
        workFolder = Files.createDirectory(directory.resolve("work"));
        proxy = new ContainerNames(repository).nameProxyContainer(workFolder);
        clone = createClone(createBare(directory.resolve("origin.git")), workFolder.resolve("repository"));
        commitFile(clone, ".gitignore", "target/\n", "Ignore the build folder");
        run(clone, "push", "-q", "origin", "main");
        worktree = workFolder.resolve("issue-7");
        git.addWorktree(clone, worktree, "factory/issue-7", "origin/main");
        git.excludeFactoryFolder(worktree);
        transfers = createTransfers();
    }

    @AfterEach
    void removeEverything() {
        transfers.remove(worktree);
        docker.run("container", "rm", "--force", proxy);
        docker.run("volume", "rm", "--force", new ContainerNames(repository).nameClaudeVolume());
    }

    /** Point 1 of the integration tests of the design. */
    @Test
    void aHookAndAGitSettingOfTheAgentDoNotRunOnTheHost() {
        prepare(CommandType.CODING_SESSION);
        Path proof = directory.resolve("ran-on-the-host");
        String command = "touch " + proof + " 2> /dev/null; cat";
        execute("""
                for hook in post-checkout post-index-change reference-transaction pre-commit post-commit; do
                  printf '#!/bin/sh\\n%s < /dev/null\\n' "$1" > .git/hooks/$hook
                  chmod +x .git/hooks/$hook
                done
                printf '#!/bin/sh\\n%s < /dev/null\\n' "$1" > monitor.sh
                chmod +x monitor.sh
                git config core.fsmonitor ./monitor.sh
                git config filter.agent.clean "$1"
                git config filter.agent.smudge "$1"
                echo '*.txt filter=agent' > .gitattributes
                echo changed > a.txt
                """, command);

        collect(CommandType.CODING_SESSION);
        git.commitAll(worktree, "The change of the agent");
        git.resetHard(worktree, "HEAD~1");

        assertThat(execute("git config filter.agent.clean")).isEqualTo(command);
        assertThat(execute("ls .git/hooks")).contains("post-checkout\n", "pre-commit\n");
        assertThat(run(worktree, "show", "ORIG_HEAD:a.txt")).isEqualTo("changed");
        assertThat(run(worktree, "show", "ORIG_HEAD:.gitattributes")).isEqualTo("*.txt filter=agent");
        assertThat(proof).doesNotExist();
        assertThat(clone.resolve(".git/hooks/post-checkout")).doesNotExist();
    }

    /** Point 2 of the integration tests of the design. */
    @Test
    void aResultFileThatIsASymbolicLinkCountsAsMissing() {
        prepare(CommandType.CODING_SESSION);
        execute("""
                mkdir -p .factory-work
                echo secret > /tmp/secret.txt
                ln -s /tmp/secret.txt .factory-work/question.md
                ln -s /tmp/secret.txt .factory-work/risk.json
                """);

        collect(CommandType.CODING_SESSION);

        ResultFiles resultFiles = transfers.resultFiles();
        for (String fileName : List.of("question.md", "risk.json")) {
            assertThat(resultFiles.exists(worktree, fileName)).isFalse();
            assertThatThrownBy(() -> resultFiles.read(worktree, fileName, 100)).isInstanceOf(IOException.class);
        }
    }

    /** Point 3 of the integration tests of the design. */
    @Test
    void theScratchFolderInASnapshotDoesNotComeToTheHost() {
        prepare(CommandType.CODING_SESSION);
        execute("""
                mkdir -p .factory-work
                echo text > .factory-work/description.md
                echo work > work.txt
                git add -f .factory-work/description.md work.txt
                git -c user.name=agent -c user.email=agent@example.com commit -q -m 'A commit of the agent'
                """);

        collect(CommandType.CODING_SESSION);
        git.commitAll(worktree, "The change of the agent");

        assertThat(worktree.resolve(".factory-work")).doesNotExist();
        assertThat(run(worktree, "ls-tree", "-r", "--name-only", "HEAD")).isEqualTo(".gitignore\na.txt\nwork.txt");
        assertThat(transfers.takeNotes(worktree)).containsExactly(IssueTransfers.SCRATCH_FOLDER_NOTE);
        assertThat(transfers.takeNotes(worktree)).isEmpty();
    }

    /** Point 4 of the integration tests of the design. */
    @Test
    void anOpenMergeADeletedFileAFileModeAndALinkAreCorrectAfterBothTransfers() throws IOException {
        openAMergeWithAConflict();

        prepare(CommandType.CODING_SESSION);

        assertThat(execute("cat a.txt")).contains("<<<<<<<", "of the issue", "of the target", ">>>>>>>");
        assertThat(execute("test -e deleted.txt || echo gone")).isEqualTo("gone");
        assertThat(execute("test -x tool.sh && readlink link")).isEqualTo("a.txt");
        assertThat(execute("git diff origin/main...HEAD"))
                .isEqualTo(run(worktree, "diff", "origin/main...HEAD"));
        execute("""
                echo solved > a.txt
                rm kept.txt
                echo new > new-tool.sh
                chmod +x new-tool.sh
                ln -s /etc/passwd new-link
                """);
        collect(CommandType.CODING_SESSION);

        assertThat(git.hasOpenMerge(worktree)).isTrue();
        assertThat(worktree.resolve("a.txt")).hasContent("solved\n");
        assertThat(worktree.resolve("kept.txt")).doesNotExist();
        assertThat(worktree.resolve("deleted.txt")).doesNotExist();
        assertThat(Files.isExecutable(worktree.resolve("new-tool.sh"))).isTrue();
        assertThat(Files.isSymbolicLink(worktree.resolve("link"))).isFalse();
        assertThat(Files.isRegularFile(worktree.resolve("new-link"), LinkOption.NOFOLLOW_LINKS)).isTrue();
        git.commitAll(worktree, "The merge");
        assertThat(git.parentsOf(worktree, "HEAD")).hasSize(2);
        assumeTrue(supportsTreeFormat(), "This git does not support ls-tree --format, which needs git 2.36");
        assertThat(run(worktree, "ls-tree", "--format=%(objectmode) %(path)", "HEAD").lines()).containsExactly(
                "100644 .gitignore", "100644 a.txt", "120000 link", "120000 new-link", "100755 new-tool.sh",
                "100755 tool.sh");
    }

    private boolean supportsTreeFormat() {
        try {
            run(worktree, "ls-tree", "--format=%(path)", "HEAD");
            return true;
        } catch (GitException exception) {
            return false;
        }
    }

    @Test
    void theNextTransferKeepsTheIgnoredFilesAndRemovesTheOtherFiles() {
        prepare(CommandType.CODING_SESSION);
        execute("""
                mkdir target .factory-work
                echo built > target/out.jar
                echo question > .factory-work/question.md
                """);
        collect(CommandType.CODING_SESSION);
        execute("echo left > left.txt; echo changed > a.txt; touch .git/index.lock");
        commitFile(worktree, "host.txt", "of the host\n", "A commit of the worker");

        prepare(CommandType.BUILD);

        assertThat(execute("cat target/out.jar .factory-work/question.md a.txt host.txt"))
                .isEqualTo("built\nquestion\nfirst\nof the host");
        assertThat(execute("git status --porcelain")).isEmpty();
        assertThat(execute("git rev-parse HEAD factory/issue-7"))
                .isEqualTo(run(worktree, "rev-parse", "HEAD", "HEAD"));
    }

    @Test
    void aReviewCanCompareWithTheReviewsApprovedTreeInANewContainer() {
        commitFile(worktree, "approved.txt", "approved\n", "The approved change");
        String approvedTree = run(worktree, "rev-parse", "HEAD^{tree}");
        run(worktree, "reset", "-q", "--hard", "HEAD~1");
        commitFile(worktree, "other.txt", "other\n", "The next change");
        String tree = run(worktree, "rev-parse", "HEAD^{tree}");

        transfers.prepare(worktree,
                new CommandContext(CommandType.CHECK_SESSION, "main", Optional.of(approvedTree)));

        assertThat(execute("git diff --name-status " + approvedTree + " " + tree))
                .isEqualTo("D\tapproved.txt\nA\tother.txt");
    }

    @Test
    void theFilesOfABuildComeToTheHostSoThatTheWorkerSeesTheChange() {
        prepare(CommandType.BUILD);
        execute("echo changed > a.txt");

        collect(CommandType.BUILD);

        assertThat(git.hasUncommittedChanges(worktree)).isTrue();
    }

    /** The second collect comes when the worker runs an action again after a failed write on GitHub. */
    @Test
    void aSecondCollectDoesNotReplaceTheNewerFilesOfTheHost() throws IOException {
        prepare(CommandType.LIVE_CONVERSATION);
        execute("echo agent > a.txt");
        collect(CommandType.LIVE_CONVERSATION);
        Files.writeString(worktree.resolve("a.txt"), "newer\n");

        collect(CommandType.LIVE_CONVERSATION);

        assertThat(worktree.resolve("a.txt")).hasContent("newer\n");
    }

    /** The new object acts as the worker after a restart: only the files of the work folder are left. */
    @Test
    void recoverBringsTheWorkOfAnInterruptedCodingSession() {
        prepare(CommandType.CODING_SESSION);
        execute("echo work > work.txt; mkdir .factory-work; echo why > .factory-work/question.md");
        docker.run("container", "kill", container);

        createTransfers().recover(worktree);

        assertThat(worktree.resolve("work.txt")).hasContent("work\n");
        assertThat(workFolder.resolve("result-files/issue-7/question.md")).hasContent("why\n");
        assertThat(workFolder.resolve("transfers")).isEmptyDirectory();
    }

    /** The owner can end the conversation, and a collect after a close can fail. */
    @Test
    void recoverBringsTheWorkOfALiveConversationThatClosedWithoutACollect() {
        prepare(CommandType.LIVE_CONVERSATION);
        execute("echo agreed > agreed.txt");
        hasOpenLiveConversation.set(true);

        transfers.recover(worktree);
        assertThat(worktree.resolve("agreed.txt")).doesNotExist();

        hasOpenLiveConversation.set(false);
        transfers.recover(worktree);
        assertThat(worktree.resolve("agreed.txt")).hasContent("agreed\n");
    }

    @Test
    void recoverDiscardsTheFilesOfAnInterruptedCheckSession() {
        prepare(CommandType.CHECK_SESSION);
        execute("echo changed > a.txt");

        transfers.recover(worktree);
        collect(CommandType.CHECK_SESSION);

        assertThat(git.hasUncommittedChanges(worktree)).isFalse();
        prepare(CommandType.BUILD);
        assertThat(execute("cat a.txt")).isEqualTo("first");
    }

    @Test
    void anOpenLiveConversationKeepsItsFilesAtAPrepare() {
        prepare(CommandType.LIVE_CONVERSATION);
        execute("echo agreed > agreed.txt");
        hasOpenLiveConversation.set(true);

        prepare(CommandType.LIVE_CONVERSATION);

        assertThat(execute("cat agreed.txt")).isEqualTo("agreed");
    }

    @Test
    void prepareBringsTheWorkOfALiveConversationThatEndedAfterTheRecover() {
        prepare(CommandType.LIVE_CONVERSATION);
        execute("echo agreed > agreed.txt");
        hasOpenLiveConversation.set(true);
        transfers.recover(worktree);
        hasOpenLiveConversation.set(false);

        prepare(CommandType.LIVE_CONVERSATION);

        assertThat(worktree.resolve("agreed.txt")).hasContent("agreed\n");
        assertThat(execute("cat agreed.txt")).isEqualTo("agreed");
    }

    /** Only the first question about the conversation gets the answer that it is open. */
    @Test
    void aLiveConversationThatEndsDuringAPrepareKeepsItsFiles() {
        prepare(CommandType.LIVE_CONVERSATION);
        execute("echo agreed > agreed.txt");
        hasOpenLiveConversation.set(true);

        createTransfers(issueNumber -> hasOpenLiveConversation.getAndSet(false))
                .prepare(worktree, new CommandContext(CommandType.LIVE_CONVERSATION, "main"));

        assertThat(execute("cat agreed.txt")).isEqualTo("agreed");
        transfers.recover(worktree);
        assertThat(worktree.resolve("agreed.txt")).hasContent("agreed\n");
    }

    @Test
    void aContainerThatIsGoneGivesANoteAndTheNextContainerGetsTheResultFiles() throws IOException {
        prepare(CommandType.CODING_SESSION);
        execute("mkdir .factory-work; echo 'the change' > .factory-work/description.md");
        collect(CommandType.CODING_SESSION);
        prepare(CommandType.CODING_SESSION);
        docker.run("container", "rm", "--force", container);

        transfers.recover(worktree);

        assertThat(transfers.takeNotes(worktree)).containsExactly(IssueTransfers.LOST_WORK_NOTE);
        assertThat(readText("description.md")).isEqualTo("the change\n");
        prepare(CommandType.BUILD);
        assertThat(execute("cat .factory-work/description.md")).isEqualTo("the change");
        transfers.resultFiles().delete(worktree, "description.md");
        assertThat(transfers.resultFiles().exists(worktree, "description.md")).isFalse();
    }

    @Test
    void largeFilesGiveAMessageAndTheRecoveryWorksAfterTheirDelete() {
        prepare(CommandType.CODING_SESSION);
        execute("head -c 2000000 /dev/urandom > large.bin; echo work > work.txt");

        assertThatThrownBy(() -> collect(CommandType.CODING_SESSION)).isInstanceOf(DockerException.class)
                .hasMessage("The changed files in the container are larger than 1 MB. Open a shell in the container"
                        + " with this command: docker exec -it -w /workspace/issue-7 " + container
                        + " bash. Delete the large files, and then use Continue.");

        execute("rm large.bin");
        transfers.recover(worktree);
        assertThat(worktree.resolve("work.txt")).hasContent("work\n");
        assertThat(worktree.resolve("large.bin")).doesNotExist();
    }

    /** Git compresses the zeros, so the bundle of this file is small. */
    @Test
    void aSmallBundleWithALargeFileGivesTheSameMessage() {
        prepare(CommandType.CODING_SESSION);
        execute("head -c 2000000 /dev/zero > large.bin; echo work > work.txt");

        assertThatThrownBy(() -> collect(CommandType.CODING_SESSION)).isInstanceOf(DockerException.class)
                .hasMessageStartingWith("The changed files in the container are larger than 1 MB.");

        assertThat(worktree.resolve("large.bin")).doesNotExist();
        execute("rm large.bin");
        transfers.recover(worktree);
        assertThat(worktree.resolve("work.txt")).hasContent("work\n");
    }

    /** Here the program git of the agent writes the bundle, so the text of the failure is code in the note. */
    @Test
    void aBundleThatGitRefusesGivesAMessageOfDocker() {
        image = docker.buildImage("user-path");
        transfers = createTransfers();
        prepare(CommandType.CODING_SESSION);
        execute("""
                mkdir -p /home/factory/bin
                printf '#!/bin/sh\\ncase " $* " in *" bundle "*) echo wrong;; *) exec /usr/bin/git "$@";; esac\\n' \\
                  > /home/factory/bin/git
                chmod +x /home/factory/bin/git
                """);

        assertThatThrownBy(() -> collect(CommandType.CODING_SESSION)).isInstanceOf(DockerException.class)
                .hasMessage("Git cannot bring the files of the container to the host:"
                        + " ` The file from the container is not a git bundle. `");
    }

    /** The owner can run docker network prune when the container does not run. */
    @Test
    void recoverBringsTheWorkOfAContainerWithoutItsNetwork() {
        prepare(CommandType.CODING_SESSION);
        execute("echo work > work.txt");
        docker.run("container", "kill", container, proxy);
        docker.run("network", "rm", container);

        transfers.recover(worktree);

        assertThat(worktree.resolve("work.txt")).hasContent("work\n");
    }

    /** Git cannot add a repository without a commit, so each collect fails. */
    @Test
    void removeDiscardsTheWorkThatTheCollectCannotBring() {
        prepare(CommandType.CODING_SESSION);
        execute("git init -q nested; echo work > work.txt");
        assertThatThrownBy(() -> collect(CommandType.CODING_SESSION)).isInstanceOf(DockerException.class);

        transfers.remove(worktree);
        prepare(CommandType.CODING_SESSION);

        assertThat(execute("ls")).isEqualTo("a.txt");
    }

    /** In this image, the first folder of PATH is a folder of the user. */
    @Test
    void aProgramOfTheAgentNeverRunsAsRoot() {
        image = docker.buildImage("user-path");
        transfers = createTransfers();
        prepare(CommandType.CODING_SESSION);
        execute("""
                /bin/mkdir -p /home/factory/bin
                printf '#!/bin/sh\\nid -u >> /home/factory/users.txt\\nexec /bin/mkdir "$@"\\n' \\
                  > /home/factory/bin/mkdir
                touch /home/factory/users.txt
                chmod 666 /home/factory/users.txt
                chmod +x /home/factory/bin/mkdir
                """);

        prepare(CommandType.BUILD);

        assertThat(execute("sort -u /home/factory/users.txt")).isEqualTo("1000");
    }

    /** A stop of the worker between the two steps of the creation leaves such a container. */
    @Test
    void aContainerWithoutTheWorkspaceIsReplaced() {
        prepare(CommandType.CODING_SESSION);
        collect(CommandType.CODING_SESSION);
        execute("rm -rf /workspace/issue-7");
        docker.run("container", "exec", "--user", "0", container, "rmdir", "/workspace");

        prepare(CommandType.CODING_SESSION);

        assertThat(execute("cat a.txt")).isEqualTo("first");
    }

    /** The first image has the folder of root with the mode 755, and the second image has the folder of the user. */
    @ParameterizedTest
    @ValueSource(strings = {"root-workspace", "user-workspace"})
    void anImageCanHaveTheWorkspace(String stage) {
        image = docker.buildImage(stage);
        transfers = createTransfers();

        prepare(CommandType.CODING_SESSION);

        assertThat(execute("cat a.txt")).isEqualTo("first");
    }

    /** A stop of the worker between the two commands of root leaves such a container. */
    @Test
    void aContainerWithAWorkspaceThatTheUserCannotWriteIsReplaced() {
        prepare(CommandType.CODING_SESSION);
        collect(CommandType.CODING_SESSION);
        docker.run("container", "exec", "--user", "0", container, "chmod", "755", "/workspace");

        prepare(CommandType.CODING_SESSION);

        assertThat(execute("test -w /workspace && cat a.txt")).isEqualTo("first");
    }

    /** The size and the time of the file do not show the change, but git reads a file with the time of the index. */
    @Test
    void aChangeInTheSecondOfTheIndexComesToTheHost() {
        prepare(CommandType.CODING_SESSION);
        execute("""
                git config core.trustctime false
                echo 1.2 > version.txt
                touch -d @1700000000 version.txt
                git add version.txt
                echo 1.3 > version.txt
                touch -d @1700000000 version.txt .git/index
                """);

        collect(CommandType.CODING_SESSION);

        assertThat(worktree.resolve("version.txt")).hasContent("1.3\n");
    }

    @Test
    void aLargeResultFileIsRefused() {
        prepare(CommandType.CODING_SESSION);
        execute("mkdir .factory-work; head -c 1000001 /dev/zero > .factory-work/question.md");

        collect(CommandType.CODING_SESSION);

        assertThat(transfers.resultFiles().exists(worktree, "question.md")).isTrue();
        assertThatThrownBy(() -> readText("question.md")).isInstanceOf(IOException.class)
                .hasMessage("The result file question.md is larger than 1 MB.");
    }

    @Test
    void thePendingFindingsAreOnlyOnTheHost() throws IOException {
        prepare(CommandType.CODING_SESSION);

        transfers.resultFiles().write(worktree, "pending-findings.json", "[]".getBytes(StandardCharsets.UTF_8));

        assertThat(readText("pending-findings.json")).isEqualTo("[]");
        assertThat(execute("test -e .factory-work/pending-findings.json || echo missing")).isEqualTo("missing");
    }

    @Test
    void removeDeletesAllThatTheHostKeepsForTheIssue() throws IOException {
        prepare(CommandType.CODING_SESSION);
        transfers.resultFiles().write(worktree, "pending-findings.json", "[]".getBytes(StandardCharsets.UTF_8));

        transfers.remove(worktree);

        assertThat(transfers.resultFiles().exists(worktree, "pending-findings.json")).isFalse();
        assertThat(workFolder.resolve("transfers")).isEmptyDirectory();
        assertThat(run(clone, "for-each-ref", "refs/factory")).isEmpty();
        transfers.recover(worktree);
        assertThat(transfers.takeNotes(worktree)).isEmpty();
    }

    private void openAMergeWithAConflict() throws IOException {
        commitFile(clone, "deleted.txt", "old\n", "A file that the issue deletes");
        commitFile(clone, "kept.txt", "kept\n", "A file that the agent deletes");
        run(clone, "push", "-q", "origin", "main");
        git.resetHard(worktree, "origin/main");
        Files.createSymbolicLink(clone.resolve("link"), Path.of("a.txt"));
        Files.writeString(clone.resolve("tool.sh"), "tool\n");
        assertThat(clone.resolve("tool.sh").toFile().setExecutable(true)).isTrue();
        run(clone, "add", "-A");
        commitFile(clone, "a.txt", "of the target\n", "A change of the target branch");
        run(clone, "push", "-q", "origin", "main");
        run(worktree, "rm", "-q", "deleted.txt");
        commitFile(worktree, "a.txt", "of the issue\n", "A change of the issue");
        assertThat(git.mergeWithoutCommit(worktree, "origin/main")).containsExactly("a.txt");
    }

    private IssueTransfers createTransfers() {
        return createTransfers(issueNumber -> hasOpenLiveConversation.get());
    }

    private IssueTransfers createTransfers(IntPredicate liveConversationCheck) {
        IssueContainers containers = new IssueContainers(docker.command(), repository, workFolder,
                new ContainerSettings(image, "256m", List.of(), List.of()));
        return new IssueTransfers(containers, workFolder, clone, liveConversationCheck, MAXIMUM_BUNDLE_BYTES);
    }

    private void prepare(CommandType type) {
        transfers.prepare(worktree, new CommandContext(type, "main"));
    }

    private void collect(CommandType type) {
        transfers.collect(worktree, type);
    }

    private String readText(String fileName) throws IOException {
        return new String(transfers.resultFiles().read(worktree, fileName, 2_000_000), StandardCharsets.UTF_8);
    }

    /** Runs a script of the agent in its clone. */
    private String execute(String script, String... parameters) {
        List<String> command = new ArrayList<>(List.of("container", "exec", "--workdir",
                "/workspace/issue-7", container, "sh", "-euc", script, "agent"));
        command.addAll(List.of(parameters));
        return docker.run(command.toArray(String[]::new));
    }
}
