package com.meterian.factory.git;

import com.meterian.factory.workflow.ScratchFolder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The git commands of a transfer on the host. They read and write only the worktree of the worker, and they get the
 * files of the agent only as a git bundle. A bundle has no hook and no git setting.
 */
public final class WorktreeTransfer {

    /**
     * The commits of one transfer.
     *
     * @param commit       the commit with all the files of the worktree
     * @param headCommit   the commit of HEAD in the worktree
     * @param targetCommit the commit of the target branch
     */
    public record Snapshot(String commit, String headCommit, String targetCommit) {
    }

    /** The reference of the snapshot in a bundle that comes from the container. */
    public static final String RESULT_REFERENCE = "refs/factory/result";

    private static final String MISSING_REFERENCE = "";
    private static final Set<String> BUNDLE_SIGNATURES = Set.of("# v2 git bundle\n", "# v3 git bundle\n");
    private static final int SIGNATURE_BYTES = 16;

    private final ProcessGit git = ProcessGit.createWithoutSymbolicLinks();
    private final Path clone;

    /** @param clone the repository of the worktrees */
    public WorktreeTransfer(Path clone) {
        this.clone = clone.toAbsolutePath();
    }

    /** The reference of the snapshot in a bundle that goes to the container. */
    public static String nameSnapshotReference(int issueNumber) {
        return "refs/factory/issue-" + issueNumber + "-snapshot";
    }

    private static String nameResultReference(int issueNumber) {
        return "refs/factory/issue-" + issueNumber + "-result";
    }

    /** The commit of the last snapshot of the issue. */
    public Optional<String> findSnapshotCommit(int issueNumber) {
        String commit = git.run(clone, "for-each-ref", "--format=%(objectname)", nameSnapshotReference(issueNumber));
        return Optional.of(commit.trim()).filter(text -> !text.equals(MISSING_REFERENCE));
    }

    /**
     * Makes the snapshot of the worktree. HEAD, the target branch, and the reviews approved tree are parents of the
     * snapshot, so one reference in the bundle brings all of them.
     *
     * @param targetBranch        the target branch of the issue, without the prefix origin/
     * @param reviewsApprovedTree a tree that is not in the clone is not in the snapshot
     * @param knownCommit         the earlier snapshot that the container has. As a parent, it tells git which files
     *                            the container has.
     */
    public Snapshot createSnapshot(int issueNumber, Path worktree, String targetBranch,
            Optional<String> reviewsApprovedTree, Optional<String> knownCommit) {
        String headCommit = git.headCommit(worktree);
        String targetCommit = git.commitOf(worktree, "refs/remotes/origin/" + targetBranch);
        Set<String> parents = new LinkedHashSet<>(List.of(headCommit));
        parents.add(targetCommit);
        knownCommit.ifPresent(parents::add);
        reviewsApprovedTree.filter(tree -> git.succeeds(worktree, "cat-file", "-e", tree + "^{tree}"))
                .ifPresent(tree -> parents.add(commitTree(worktree, tree, Set.of(), "The reviews approved tree")));
        // The random text gives a new commit each time: git refuses a bundle without a new commit.
        String commit = commitTree(worktree, writeTreeOfAllFiles(worktree), parents, "Transfer " + UUID.randomUUID());
        CloneLock.run(clone, () -> {
            git.run(clone, "update-ref", nameSnapshotReference(issueNumber), commit);
        });
        return new Snapshot(commit, headCommit, targetCommit);
    }

    /** @param knownCommit the parent snapshot that the container has, so that the bundle has only the newer files */
    public void writeBundle(int issueNumber, Path bundle, Optional<String> knownCommit) {
        List<String> arguments = new ArrayList<>(List.of("bundle", "create", "--quiet",
                bundle.toAbsolutePath().toString(), nameSnapshotReference(issueNumber)));
        knownCommit.ifPresent(commit -> arguments.add("^" + commit));
        git.run(clone, arguments.toArray(String[]::new));
    }

    /**
     * Checks each object of the bundle, and refuses for example a tree with a folder .git. Git 2.34 does not check
     * the objects of a bundle, but it checks the objects of a repository. Thus the bundle first goes to a separate
     * repository, and a refused object never comes to the clone.
     *
     * @param maximumNewBytes a small bundle can contain very large files. This is the maximum number of bytes that
     *                        the files can have more than the files of the snapshot.
     * @return false when the files are larger than the maximum; the clone then does not get them
     */
    public boolean importBundle(int issueNumber, Path bundle, long maximumNewBytes) {
        verifySignature(bundle);
        Path quarantine = bundle.resolveSibling(bundle.getFileName() + ".quarantine").toAbsolutePath();
        deleteFolder(quarantine);
        try {
            createQuarantine(quarantine, issueNumber);
            fetchResult(quarantine, bundle, RESULT_REFERENCE);
            if (!isWithinTheMaximum(quarantine, issueNumber, maximumNewBytes)) {
                return false;
            }
            CloneLock.run(clone, () -> fetchResult(clone, quarantine, nameResultReference(issueNumber)));
            return true;
        } finally {
            deleteFolder(quarantine);
        }
    }

    private boolean isWithinTheMaximum(Path quarantine, int issueNumber, long maximumNewBytes) {
        long snapshotBytes = git.sumFileSizes(quarantine, nameSnapshotReference(issueNumber), Long.MAX_VALUE);
        long maximumBytes = snapshotBytes + maximumNewBytes;
        return git.sumFileSizes(quarantine, RESULT_REFERENCE, maximumBytes) <= maximumBytes;
    }

    /**
     * Refuses a file that is not a bundle. Git uses such a file as the path of a repository. The text gitdir: in the
     * file can name a repository that the agent made in the worktree.
     */
    private static void verifySignature(Path bundle) {
        try (InputStream content = Files.newInputStream(bundle)) {
            String signature = new String(content.readNBytes(SIGNATURE_BYTES), StandardCharsets.ISO_8859_1);
            if (!BUNDLE_SIGNATURES.contains(signature)) {
                throw new GitException("The file from the container is not a git bundle.");
            }
        } catch (IOException exception) {
            throw new GitException("The bundle " + bundle + " cannot be read", exception);
        }
    }

    /** The quarantine reads the objects of the clone, because the bundle has only the newer objects. */
    private void createQuarantine(Path quarantine, int issueNumber) {
        git.run(clone, "init", "--quiet", "--bare", quarantine.toString());
        Path objects = clone.resolve(git.run(clone, "rev-parse", "--git-path", "objects").trim());
        try {
            Files.writeString(quarantine.resolve("objects/info/alternates"), objects + "\n");
        } catch (IOException exception) {
            throw new GitException("The repository " + quarantine + " cannot be written", exception);
        }
        String snapshotReference = nameSnapshotReference(issueNumber);
        git.run(quarantine, "update-ref", snapshotReference, git.commitOf(clone, snapshotReference));
    }

    /** The automatic maintenance of git can run after the fetch, when the worker deletes the quarantine. */
    private void fetchResult(Path repository, Path source, String targetReference) {
        ProcessGit fetchGit = git.withSetting("fetch.fsckObjects=true")
                .withSetting("maintenance.auto=false").withSetting("gc.auto=0");
        fetchGit.run(repository, "fetch", "--quiet", "--no-tags",
                "--no-write-fetch-head", "--no-recurse-submodules", source.toAbsolutePath().toString(),
                "+" + RESULT_REFERENCE + ":" + targetReference);
    }

    private static void deleteFolder(Path folder) {
        if (Files.notExists(folder)) {
            return;
        }
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        } catch (IOException exception) {
            throw new GitException("The folder " + folder + " cannot be deleted", exception);
        }
    }

    /**
     * Writes the files of the imported snapshot to the worktree. The changes are not committed, and an open merge
     * stays open.
     *
     * @return true when the agent added the scratch folder to git; the worktree does not get this folder
     */
    public boolean writeResultToWorktree(int issueNumber, Path worktree) {
        String result = nameResultReference(issueNumber);
        boolean hasScratchFolder = !git.run(worktree, "ls-tree", "--name-only", result, "--", ScratchFolder.NAME)
                .isBlank();
        String tree = hasScratchFolder
                ? writeTreeWithoutScratchFolder(worktree, result)
                : git.treeHashOf(worktree, result);
        // The index gets each file of the worktree first, so that read-tree also deletes a file that is not committed.
        git.run(worktree, "add", "-A");
        git.run(worktree, "read-tree", "-u", "--reset", tree);
        return hasScratchFolder;
    }

    /** Deletes the references of an issue that is done or that starts again. A missing reference is not a failure. */
    public void deleteReferences(int issueNumber) {
        CloneLock.run(clone, () -> {
            String references = git.run(clone, "for-each-ref", "--format=%(refname)",
                    nameSnapshotReference(issueNumber), nameResultReference(issueNumber));
            references.lines().forEach(reference -> git.run(clone, "update-ref", "-d", reference));
        });
    }

    /** The copy of the index knows the tracked files, also a tracked file that git ignores. */
    private String writeTreeOfAllFiles(Path worktree) {
        Path index = worktree.resolve(git.run(worktree, "rev-parse", "--git-path", "index").trim());
        return useTemporaryIndex(temporaryIndex -> {
            copyIfPresent(index, temporaryIndex);
            ProcessGit indexGit = git.withIndexFile(temporaryIndex);
            indexGit.run(worktree, "add", "-A");
            return indexGit.run(worktree, "write-tree").trim();
        });
    }

    private String writeTreeWithoutScratchFolder(Path worktree, String commit) {
        return useTemporaryIndex(temporaryIndex -> {
            ProcessGit indexGit = git.withIndexFile(temporaryIndex);
            indexGit.run(worktree, "read-tree", commit);
            indexGit.run(worktree, "rm", "-r", "-f", "--quiet", "--cached", "--", ScratchFolder.NAME);
            return indexGit.run(worktree, "write-tree").trim();
        });
    }

    private String commitTree(Path worktree, String tree, Set<String> parents, String message) {
        List<String> arguments = new ArrayList<>(List.of("commit-tree", tree, "-m", message));
        parents.forEach(parent -> arguments.addAll(List.of("-p", parent)));
        return git.run(worktree, ProcessGit.withIdentity(arguments.toArray(String[]::new))).trim();
    }

    private static String useTemporaryIndex(Function<Path, String> action) {
        try {
            Path folder = Files.createTempDirectory("factory-index");
            Path index = folder.resolve("index");
            try {
                return action.apply(index);
            } finally {
                Files.deleteIfExists(index);
                Files.deleteIfExists(folder.resolve("index.lock"));
                Files.deleteIfExists(folder);
            }
        } catch (IOException exception) {
            throw new GitException("The temporary index of git cannot be used", exception);
        }
    }

    /** Git compares the time of the index with the time of each file, so the copy keeps the time. */
    private static void copyIfPresent(Path source, Path target) {
        try {
            if (Files.exists(source)) {
                Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
            }
        } catch (IOException exception) {
            throw new GitException("The index " + source + " cannot be copied", exception);
        }
    }
}
