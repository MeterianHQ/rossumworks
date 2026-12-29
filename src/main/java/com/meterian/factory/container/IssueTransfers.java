package com.meterian.factory.container;

import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.git.GitException;
import com.meterian.factory.git.WorktreeTransfer;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;

/**
 * Copies the files of an issue between its worktree and its container. It has the life-cycle steps of the
 * IssueEnvironment that need a transfer. The agent never writes a file on the host: its files come as a git bundle.
 */
public final class IssueTransfers {

    static final String LOST_WORK_NOTE = "The container of the issue is gone, so the last work in it is lost."
            + " The factory continues with the files of the worktree.";
    static final String SCRATCH_FOLDER_NOTE =
            "The agent added the folder .factory-work to git. The factory removed it from the change.";

    private static final long MAXIMUM_BUNDLE_BYTES = 500_000_000;
    private static final long BYTES_OF_A_MEGABYTE = 1_000_000;

    private final IssueContainers containers;
    private final WorktreeTransfer worktreeTransfer;
    private final IntPredicate hasOpenLiveConversation;
    private final long maximumBundleBytes;
    private final Path transferFolder;
    private final TransferMarkers markers;
    private final ContainerResultFiles resultFiles;
    private final Map<Integer, List<String>> notes = new ConcurrentHashMap<>();

    /**
     * @param clone                   the repository of the worktrees
     * @param hasOpenLiveConversation tells if the issue with this number has an open live conversation
     */
    public IssueTransfers(IssueContainers containers, Path workFolder, Path clone,
            IntPredicate hasOpenLiveConversation) {
        this(containers, workFolder, clone, hasOpenLiveConversation, MAXIMUM_BUNDLE_BYTES);
    }

    /** Uses another maximum size of a bundle from the container, for the tests. */
    IssueTransfers(IssueContainers containers, Path workFolder, Path clone, IntPredicate hasOpenLiveConversation,
            long maximumBundleBytes) {
        this.containers = containers;
        this.worktreeTransfer = new WorktreeTransfer(clone);
        this.hasOpenLiveConversation = hasOpenLiveConversation;
        this.maximumBundleBytes = maximumBundleBytes;
        this.transferFolder = workFolder.resolve("transfers");
        this.markers = new TransferMarkers(transferFolder);
        this.resultFiles = new ContainerResultFiles(containers, new HostResultFolder(workFolder));
    }

    public ResultFiles resultFiles() {
        return resultFiles;
    }

    /**
     * Brings the files of an interrupted coding session or of a closed live conversation. The close of an open live
     * conversation brings its files later. A build, a review, and the risk check must not change the files, and the
     * worker runs them again. Thus their files stay in the container, and the next prepare replaces them.
     */
    public void recover(Path worktree) {
        recover(worktree, hasOpenLiveConversation.test(WorkspaceLayout.issueNumberOf(worktree)));
    }

    private void recover(Path worktree, boolean isConversationOpen) {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        Optional<CommandType> interrupted = markers.read(issueNumber);
        if (interrupted.isEmpty()) {
            return;
        }
        boolean hasWorkToKeep = switch (interrupted.get()) {
            case CODING_SESSION, LIVE_CONVERSATION -> Files.isDirectory(worktree);
            case BUILD, CHECK_SESSION -> false;
        };
        if (!hasWorkToKeep) {
            markers.delete(issueNumber);
        } else if (interrupted.get() != CommandType.LIVE_CONVERSATION || !isConversationOpen) {
            // After a crash of the worker, the command can still run and change the files.
            containers.endProcesses(issueNumber);
            bringFilesToTheHost(issueNumber, worktree);
        }
    }

    /**
     * Gives the issue a container that runs, with the files of the worktree. The transfer marker comes last, so that
     * the recovery never reads a clone that is not complete. An open live conversation keeps its files. A live
     * conversation can end after the last recover, so this first brings its files to the worktree.
     */
    public void prepare(Path worktree, CommandContext context) {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        // The conversation can end at each moment, so all the steps use one answer.
        boolean isConversationOpen = hasOpenLiveConversation.test(issueNumber);
        if (isConversationOpen) {
            containers.prepare(issueNumber, true);
            return;
        }
        recover(worktree, false);
        containers.prepare(issueNumber, false);
        ContainerShell shell = containers.openShell(issueNumber).orElseThrow(
                () -> new DockerException("The container of the issue " + issueNumber + " is gone."));
        sendFilesToTheContainer(issueNumber, worktree, context, shell);
        resultFiles.copyMissingFilesToTheContainer(issueNumber, shell);
        markers.write(issueNumber, context.type());
    }

    /** Without the transfer marker of this command, the files are already on the host, so this does nothing. */
    public void collect(Path worktree, CommandType type) {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        if (hasFilesToCollect(issueNumber, type)) {
            bringFilesToTheHost(issueNumber, worktree);
        }
    }

    /** True when the container has files of a command of this type that are not on the host. */
    boolean hasFilesToCollect(int issueNumber, CommandType type) {
        return markers.read(issueNumber).equals(Optional.of(type));
    }

    /** The issues whose live conversation is open, or whose files are not on the host after its end. */
    Set<Integer> findIssuesInLiveConversation() {
        return markers.findIssues(CommandType.LIVE_CONVERSATION);
    }

    /** Removes the container and all that the host keeps for it. The marker goes first: the work is not necessary. */
    public void remove(Path worktree) {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        markers.delete(issueNumber);
        containers.remove(issueNumber);
        resultFiles.deleteFromTheHost(issueNumber);
        worktreeTransfer.deleteReferences(issueNumber);
    }

    /** Gives the notes for the owner since the last call. */
    public List<String> takeNotes(Path worktree) {
        return Optional.ofNullable(notes.remove(WorkspaceLayout.issueNumberOf(worktree))).orElse(List.of());
    }

    private void sendFilesToTheContainer(int issueNumber, Path worktree, CommandContext context,
            ContainerShell shell) {
        ContainerClone clone = new ContainerClone(shell, issueNumber);
        Optional<String> knownCommit = worktreeTransfer.findSnapshotCommit(issueNumber).filter(clone::hasSnapshot);
        WorktreeTransfer.Snapshot snapshot = worktreeTransfer.createSnapshot(issueNumber, worktree,
                context.targetBranch(), context.reviewsApprovedTree(), knownCommit);
        Path bundle = locateBundle(issueNumber, "to-container");
        try {
            worktreeTransfer.writeBundle(issueNumber, bundle, knownCommit);
            clone.receive(bundle, snapshot, context.targetBranch());
        } finally {
            deleteBundle(bundle);
        }
    }

    private void bringFilesToTheHost(int issueNumber, Path worktree) {
        Optional<ContainerShell> shell = containers.openShell(issueNumber);
        if (shell.isPresent()) {
            importFilesOrExplain(issueNumber, worktree, shell.get());
            resultFiles.copyToTheHost(issueNumber, shell.get());
        } else {
            addNote(issueNumber, LOST_WORK_NOTE);
        }
        markers.delete(issueNumber);
    }

    /** The error text of git can contain a file name of the agent, so the message shows it as code. */
    private void importFilesOrExplain(int issueNumber, Path worktree, ContainerShell shell) {
        try {
            importFiles(issueNumber, worktree, shell);
        } catch (GitException exception) {
            throw new DockerException("Git cannot bring the files of the container to the host: "
                    + CodeText.format(exception.getMessage()), new IOException(exception));
        }
    }

    private void importFiles(int issueNumber, Path worktree, ContainerShell shell) {
        String snapshotCommit = worktreeTransfer.findSnapshotCommit(issueNumber).orElseThrow(
                () -> new DockerException("The snapshot of the issue " + issueNumber + " is missing."));
        Path bundle = locateBundle(issueNumber, "from-container");
        try {
            if (!new ContainerClone(shell, issueNumber).send(bundle, snapshotCommit, maximumBundleBytes)) {
                throw new DockerException(describeLargeFiles(issueNumber, shell.containerName()));
            }
            if (!worktreeTransfer.importBundle(issueNumber, bundle, maximumBundleBytes)) {
                throw new DockerException(describeLargeFiles(issueNumber, shell.containerName()));
            }
        } finally {
            deleteBundle(bundle);
        }
        if (worktreeTransfer.writeResultToWorktree(issueNumber, worktree)) {
            addNote(issueNumber, SCRATCH_FOLDER_NOTE);
        }
    }

    private String describeLargeFiles(int issueNumber, String containerName) {
        return "The changed files in the container are larger than " + maximumBundleBytes / BYTES_OF_A_MEGABYTE
                + " MB. Open a shell in the container with this command: docker exec -it -w "
                + ContainerClone.locate(issueNumber) + " " + containerName
                + " bash. Delete the large files, and then use Continue.";
    }

    void addNote(int issueNumber, String note) {
        notes.merge(issueNumber, List.of(note), IssueTransfers::join);
    }

    private static List<String> join(List<String> first, List<String> second) {
        List<String> all = new ArrayList<>(first);
        all.addAll(second);
        return List.copyOf(all);
    }

    /** The name is always the same, so a stop of the worker leaves one file or less for each direction. */
    private Path locateBundle(int issueNumber, String direction) {
        try {
            Files.createDirectories(transferFolder);
            return transferFolder.resolve("issue-" + issueNumber + "." + direction + ".bundle");
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot make the folder " + transferFolder, exception);
        }
    }

    private static void deleteBundle(Path bundle) {
        try {
            Files.deleteIfExists(bundle);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot delete the bundle " + bundle, exception);
        }
    }
}
