package com.meterian.factory.git;

import static com.meterian.factory.testing.TemporaryRepository.commitFile;
import static com.meterian.factory.testing.TemporaryRepository.createBare;
import static com.meterian.factory.testing.TemporaryRepository.createClone;
import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The agent of these tests is a second repository on the machine, which gets and gives only bundles. */
class WorktreeTransferTest {

    private static final int ISSUE = 7;
    private static final String AGENT_SNAPSHOT = "refs/factory/snapshot";
    private static final long MAXIMUM_NEW_BYTES = 100_000;

    @TempDir
    Path directory;

    private Path clone;
    private Path worktree;
    private Path agent;
    private Path bundle;
    private WorktreeTransfer transfer;

    @BeforeEach
    void createRepositories() throws IOException {
        clone = createClone(createBare(directory.resolve("origin.git")), directory.resolve("repository"));
        worktree = directory.resolve("issue-7");
        ProcessGit git = ProcessGit.createWithoutSymbolicLinks();
        git.addWorktree(clone, worktree, "factory/issue-7", "origin/main");
        git.excludeFactoryFolder(worktree);
        agent = Files.createDirectory(directory.resolve("agent"));
        run(agent, "init", "-q");
        run(agent, "config", "user.name", "Agent");
        run(agent, "config", "user.email", "agent@example.com");
        bundle = directory.resolve("transfer.bundle");
        transfer = new WorktreeTransfer(clone);
    }

    @Test
    void theSnapshotHasTheUncommittedFilesAndKeepsTheWorktreeAsItIs() throws IOException {
        Files.writeString(worktree.resolve("a.txt"), "changed\n");
        Files.writeString(worktree.resolve("new.txt"), "new\n");
        writeFile(worktree, ".factory-work/question.md", "Which greeting?");
        String statusBefore = run(worktree, "status", "--porcelain");

        WorktreeTransfer.Snapshot snapshot = sendToTheAgent(Optional.empty(), Optional.empty());

        assertThat(run(agent, "show", snapshot.commit() + ":a.txt")).isEqualTo("changed");
        assertThat(run(agent, "ls-tree", "-r", "--name-only", snapshot.commit())).isEqualTo("a.txt\nnew.txt");
        assertThat(snapshot.headCommit()).isEqualTo(run(worktree, "rev-parse", "HEAD"));
        assertThat(run(worktree, "status", "--porcelain")).isEqualTo(statusBefore);
    }

    /** The size and the time of the file do not show the change, but git reads a file with the time of the index. */
    @Test
    void theSnapshotHasAChangeInTheSecondOfTheIndex() throws IOException {
        FileTime time = FileTime.from(Instant.ofEpochSecond(1_700_000_000));
        Path file = worktree.resolve("version.txt");
        run(clone, "config", "core.trustctime", "false");
        Files.setLastModifiedTime(Files.writeString(file, "1.2\n"), time);
        run(worktree, "add", "version.txt");
        Files.setLastModifiedTime(Files.writeString(file, "1.3\n"), time);
        Files.setLastModifiedTime(worktree.resolve(run(worktree, "rev-parse", "--git-path", "index")), time);

        WorktreeTransfer.Snapshot snapshot = sendToTheAgent(Optional.empty(), Optional.empty());

        assertThat(run(agent, "show", snapshot.commit() + ":version.txt")).isEqualTo("1.3");
    }

    @Test
    void theBundleHasTheTargetBranchAndTheReviewsApprovedTree() {
        commitFile(worktree, "approved.txt", "approved\n", "An approved change");
        String approvedTree = run(worktree, "rev-parse", "HEAD^{tree}");
        run(worktree, "reset", "-q", "--hard", "HEAD~1");
        commitFile(clone, "target.txt", "target\n", "A change of the target branch");
        run(clone, "push", "-q", "origin", "main");

        WorktreeTransfer.Snapshot snapshot = sendToTheAgent(Optional.of(approvedTree), Optional.empty());

        assertThat(snapshot.targetCommit()).isEqualTo(run(clone, "rev-parse", "origin/main"));
        assertThat(run(agent, "show", snapshot.targetCommit() + ":target.txt")).isEqualTo("target");
        assertThat(run(agent, "ls-tree", "--name-only", approvedTree)).contains("approved.txt");
    }

    /** The record can come from another machine, so the tree can be missing here. */
    @Test
    void aMissingReviewsApprovedTreeIsNoFailure() {
        WorktreeTransfer.Snapshot snapshot = sendToTheAgent(Optional.of("1".repeat(40)), Optional.empty());

        assertThat(run(agent, "cat-file", "-t", snapshot.commit())).isEqualTo("commit");
    }

    @Test
    void theNextBundleHasOnlyTheNewCommits() throws IOException {
        Files.write(worktree.resolve("large.bin"), randomBytes(200_000));
        WorktreeTransfer.Snapshot first = sendToTheAgent(Optional.empty(), Optional.empty());

        WorktreeTransfer.Snapshot second = sendToTheAgent(Optional.empty(), Optional.of(first.commit()));

        assertThat(Files.size(bundle)).isLessThan(10_000);
        assertThat(run(agent, "ls-tree", "--name-only", second.commit())).contains("large.bin");
        assertThat(transfer.findSnapshotCommit(ISSUE)).contains(second.commit());
    }

    @Test
    void theFilesOfTheAgentArriveAsAnUncommittedChange() throws IOException {
        String headCommit = run(worktree, "rev-parse", "HEAD");
        Files.writeString(worktree.resolve("untracked.txt"), "of an earlier session\n");
        sendAndCheckOut();
        Files.delete(agent.resolve("untracked.txt"));
        commitFile(agent, "a.txt", "of the agent\n", "A commit of the agent");
        receiveFromTheAgent();

        assertThat(transfer.writeResultToWorktree(ISSUE, worktree)).isFalse();

        assertThat(worktree.resolve("a.txt")).hasContent("of the agent\n");
        assertThat(worktree.resolve("untracked.txt")).doesNotExist();
        assertThat(run(worktree, "rev-parse", "HEAD")).isEqualTo(headCommit);
        assertThat(run(worktree, "status", "--porcelain")).isEqualTo("M  a.txt");
    }

    @Test
    void aSymbolicLinkOfTheAgentIsATextFileOnTheHostAndALinkInTheCommit() throws IOException {
        sendAndCheckOut();
        Files.createSymbolicLink(agent.resolve("link"), Path.of("a.txt"));
        receiveFromTheAgent();

        transfer.writeResultToWorktree(ISSUE, worktree);
        ProcessGit.createWithoutSymbolicLinks().commitAll(worktree, "A link");

        assertThat(Files.isRegularFile(worktree.resolve("link"), LinkOption.NOFOLLOW_LINKS)).isTrue();
        assertThat(worktree.resolve("link")).hasContent("a.txt");
        assertThat(run(worktree, "ls-tree", "HEAD", "link")).startsWith("120000 blob");
    }

    @Test
    void theScratchFolderOfTheAgentGoesAwayAndTheOtherFilesArrive() throws IOException {
        sendAndCheckOut();
        writeFile(agent, ".factory-work/description.md", "The change");
        Files.writeString(agent.resolve("work.txt"), "work\n");
        receiveFromTheAgent();

        assertThat(transfer.writeResultToWorktree(ISSUE, worktree)).isTrue();

        assertThat(worktree.resolve(".factory-work")).doesNotExist();
        assertThat(worktree.resolve("work.txt")).hasContent("work\n");
    }

    /** A folder .git of the agent in the worktree could give a setting to the git commands of the worker. */
    @Test
    void aBundleWithAFolderNamedDotGitIsRefused() throws IOException {
        sendAndCheckOut();
        String treeWithSettings = run(agent, "rev-parse", "HEAD^{tree}");
        Path treeFile = Files.writeString(directory.resolve("tree.txt"), "040000 tree " + treeWithSettings + "\t.git\n");
        String hostileTree = runWithInput(agent, treeFile, "mktree");
        writeBundleOfTheAgent(run(agent, "commit-tree", hostileTree, "-p", AGENT_SNAPSHOT, "-m", "Hostile"));

        assertThatThrownBy(() -> transfer.importBundle(ISSUE, bundle, MAXIMUM_NEW_BYTES)).isInstanceOf(GitException.class)
                .hasMessageContaining("hasDotgit");
        assertThat(ProcessGit.createWithoutSymbolicLinks().succeeds(clone, "cat-file", "-e", hostileTree)).isFalse();
        assertThat(directory.resolve("transfer.bundle.quarantine")).doesNotExist();
    }

    /** Git follows the text gitdir: of a file to a repository, and the agent can write such a repository. */
    @Test
    void aFileThatIsNotABundleIsRefused() throws IOException {
        sendAndCheckOut();
        run(agent, "update-ref", WorktreeTransfer.RESULT_REFERENCE, "HEAD");
        Files.writeString(bundle, "gitdir: " + agent.resolve(".git"));

        assertThatThrownBy(() -> transfer.importBundle(ISSUE, bundle, MAXIMUM_NEW_BYTES)).isInstanceOf(GitException.class)
                .hasMessage("The file from the container is not a git bundle.");
        assertThat(run(clone, "for-each-ref", "refs/factory/issue-7-result")).isEmpty();
    }

    @Test
    void aSmallBundleWithALargeFileDoesNotComeToTheClone() throws IOException {
        sendAndCheckOut();
        Files.write(agent.resolve("zeros.bin"), new byte[(int) MAXIMUM_NEW_BYTES]);
        writeBundleOfTheAgent(commitAllOfTheAgent());

        assertThat(Files.size(bundle)).isLessThan(10_000);
        assertThat(transfer.importBundle(ISSUE, bundle, MAXIMUM_NEW_BYTES)).isFalse();
        verifyNothingCameToTheClone();
    }

    @Test
    void theFilesOfTheSnapshotDoNotCountForTheMaximum() throws IOException {
        Files.write(worktree.resolve("large.bin"), randomBytes(2 * (int) MAXIMUM_NEW_BYTES));
        sendAndCheckOut();
        Files.writeString(agent.resolve("work.txt"), "work\n");
        writeBundleOfTheAgent(commitAllOfTheAgent());

        assertThat(transfer.importBundle(ISSUE, bundle, MAXIMUM_NEW_BYTES)).isTrue();
    }

    /** Ten levels with ten equal folders in each folder are some small objects, but git reads ten billion folders. */
    @Test
    void aTreeWithTooManyEmptyFoldersIsRefusedFast() throws IOException {
        sendAndCheckOut();
        String tree = runWithInput(agent, Files.createFile(directory.resolve("empty.txt")), "mktree");
        for (int level = 0; level < 10; level++) {
            tree = createTreeWithTenEqualFolders(tree);
        }
        writeBundleOfTheAgent(run(agent, "commit-tree", tree, "-p", AGENT_SNAPSHOT, "-m", "Many folders"));

        assertTimeoutPreemptively(Duration.ofSeconds(30), () ->
                assertThat(transfer.importBundle(ISSUE, bundle, MAXIMUM_NEW_BYTES)).isFalse());
        verifyNothingCameToTheClone();
    }

    private String createTreeWithTenEqualFolders(String folder) throws IOException {
        StringBuilder entries = new StringBuilder();
        for (int number = 0; number < 10; number++) {
            entries.append("040000 tree ").append(folder).append("\tfolder-").append(number).append('\n');
        }
        return runWithInput(agent, Files.writeString(directory.resolve("tree.txt"), entries), "mktree");
    }

    private void verifyNothingCameToTheClone() {
        String result = run(agent, "rev-parse", WorktreeTransfer.RESULT_REFERENCE);
        assertThat(run(clone, "for-each-ref", "refs/factory/issue-7-result")).isEmpty();
        assertThat(ProcessGit.createWithoutSymbolicLinks().succeeds(clone, "cat-file", "-e", result)).isFalse();
        assertThat(directory.resolve("transfer.bundle.quarantine")).doesNotExist();
    }

    @Test
    void deleteReferencesRemovesTheReferencesOfTheIssueOnly() throws IOException {
        sendAndCheckOut();
        receiveFromTheAgent();
        run(clone, "update-ref", "refs/factory/issue-70-snapshot", "HEAD");

        transfer.deleteReferences(ISSUE);
        transfer.deleteReferences(ISSUE);

        assertThat(run(clone, "for-each-ref", "--format=%(refname)", "refs/factory"))
                .isEqualTo("refs/factory/issue-70-snapshot");
    }

    private WorktreeTransfer.Snapshot sendToTheAgent(Optional<String> approvedTree, Optional<String> knownCommit) {
        WorktreeTransfer.Snapshot snapshot = transfer.createSnapshot(ISSUE, worktree, "main", approvedTree,
                knownCommit);
        transfer.writeBundle(ISSUE, bundle, knownCommit);
        run(agent, "fetch", "-q", bundle.toString(), "+refs/factory/issue-7-snapshot:" + AGENT_SNAPSHOT);
        return snapshot;
    }

    private void sendAndCheckOut() {
        sendToTheAgent(Optional.empty(), Optional.empty());
        run(agent, "checkout", "-q", "--detach", AGENT_SNAPSHOT);
    }

    private void receiveFromTheAgent() {
        writeBundleOfTheAgent(commitAllOfTheAgent());
        assertThat(transfer.importBundle(ISSUE, bundle, MAXIMUM_NEW_BYTES)).isTrue();
    }

    private String commitAllOfTheAgent() {
        run(agent, "add", "-A");
        return run(agent, "commit-tree", run(agent, "write-tree"), "-p", AGENT_SNAPSHOT, "-m", "Result");
    }

    private void writeBundleOfTheAgent(String commit) {
        run(agent, "update-ref", WorktreeTransfer.RESULT_REFERENCE, commit);
        run(agent, "bundle", "create", bundle.toString(), WorktreeTransfer.RESULT_REFERENCE, "^" + AGENT_SNAPSHOT);
    }

    private static String runWithInput(Path repository, Path input, String command) throws IOException {
        Process process = new ProcessBuilder("git", command).directory(repository.toFile())
                .redirectInput(input.toFile()).start();
        return new String(process.getInputStream().readAllBytes()).strip();
    }

    private static void writeFile(Path root, String name, String content) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static byte[] randomBytes(int count) {
        byte[] bytes = new byte[count];
        new java.util.Random(1).nextBytes(bytes);
        return bytes;
    }
}
