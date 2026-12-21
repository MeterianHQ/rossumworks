package com.meterian.factory.container;

import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The result files of the isolation mode container. They are in the container of the issue. The pending findings are
 * only on the host, because only the worker reads them. The question and the description also have a copy on the
 * host, so that a container that is gone does not lose them.
 */
final class ContainerResultFiles implements ResultFiles {

    private static final String HOST_ONLY_FILE = "pending-findings.json";
    private static final List<String> COPIED_FILES = List.of("question.md", "description.md");

    private final IssueContainers containers;
    private final HostResultFolder hostFolder;

    ContainerResultFiles(IssueContainers containers, HostResultFolder hostFolder) {
        this.containers = containers;
        this.hostFolder = hostFolder;
    }

    @Override
    public boolean exists(Path worktree, String fileName) {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        return isInTheContainer(issueNumber, fileName) || hostFolder.exists(issueNumber, fileName);
    }

    @Override
    public byte[] read(Path worktree, String fileName, int maximumBytes) throws IOException {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        byte[] content = readAll(issueNumber, fileName);
        return content.length <= maximumBytes ? content : Arrays.copyOf(content, maximumBytes);
    }

    private byte[] readAll(int issueNumber, String fileName) throws IOException {
        Optional<ContainerScratchFolder> scratchFolder = findScratchFolder(issueNumber, fileName);
        if (scratchFolder.isPresent() && scratchFolder.get().exists(fileName)) {
            return scratchFolder.get().read(fileName);
        }
        if (hostFolder.exists(issueNumber, fileName)) {
            return hostFolder.read(issueNumber, fileName);
        }
        throw new NoSuchFileException(fileName);
    }

    @Override
    public void write(Path worktree, String fileName, byte[] content) throws IOException {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        if (fileName.equals(HOST_ONLY_FILE)) {
            hostFolder.write(issueNumber, fileName, content);
            return;
        }
        findScratchFolder(issueNumber, fileName)
                .orElseThrow(() -> new IOException("The issue " + issueNumber + " has no container."))
                .write(fileName, content);
    }

    @Override
    public void delete(Path worktree, String fileName) throws IOException {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        hostFolder.delete(issueNumber, fileName);
        findScratchFolder(issueNumber, fileName).ifPresent(scratchFolder -> scratchFolder.delete(fileName));
    }

    /** Makes the copies on the host the same as the files in the container. A file of more than 1 MB gets no copy. */
    void copyToTheHost(int issueNumber, ContainerShell shell) {
        ContainerScratchFolder scratchFolder = new ContainerScratchFolder(shell, issueNumber);
        for (String fileName : COPIED_FILES) {
            try {
                hostFolder.delete(issueNumber, fileName);
                if (scratchFolder.exists(fileName)) {
                    copyToTheHost(issueNumber, scratchFolder, fileName);
                }
            } catch (IOException exception) {
                throw new UncheckedIOException("Cannot copy the result file " + fileName + " to the host", exception);
            }
        }
    }

    private void copyToTheHost(int issueNumber, ContainerScratchFolder scratchFolder, String fileName)
            throws IOException {
        Optional<byte[]> content = scratchFolder.readWithinTheMaximum(fileName);
        if (content.isPresent()) {
            hostFolder.write(issueNumber, fileName, content.get());
        }
    }

    /** Gives a new container the files that the earlier container had. */
    void copyMissingFilesToTheContainer(int issueNumber, ContainerShell shell) {
        ContainerScratchFolder scratchFolder = new ContainerScratchFolder(shell, issueNumber);
        for (String fileName : COPIED_FILES) {
            try {
                if (hostFolder.exists(issueNumber, fileName) && !scratchFolder.exists(fileName)) {
                    scratchFolder.write(fileName, hostFolder.read(issueNumber, fileName));
                }
            } catch (IOException exception) {
                throw new UncheckedIOException("Cannot copy the result file " + fileName + " to the container",
                        exception);
            }
        }
    }

    /** Deletes all the files of the host. The files in the container go away with the container. */
    void deleteFromTheHost(int issueNumber) {
        try {
            hostFolder.delete(issueNumber, HOST_ONLY_FILE);
            for (String fileName : COPIED_FILES) {
                hostFolder.delete(issueNumber, fileName);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot delete the result files of the issue " + issueNumber, exception);
        }
    }

    private boolean isInTheContainer(int issueNumber, String fileName) {
        return findScratchFolder(issueNumber, fileName).filter(folder -> folder.exists(fileName)).isPresent();
    }

    /** Empty when the container does not exist, or when the file is never in the container. */
    private Optional<ContainerScratchFolder> findScratchFolder(int issueNumber, String fileName) {
        if (fileName.equals(HOST_ONLY_FILE)) {
            return Optional.empty();
        }
        return containers.openShell(issueNumber).map(shell -> new ContainerScratchFolder(shell, issueNumber));
    }
}
