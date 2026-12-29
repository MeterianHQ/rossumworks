package com.meterian.factory.container;

import com.meterian.factory.agent.LiveFiles;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.ContinueRequestWatcher;
import com.meterian.factory.environment.LiveFile;
import com.meterian.factory.environment.LiveFolder;
import com.meterian.factory.file.AtomicFileWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The live folder in the container of each issue. The continue requests are in a folder on the host: the board can
 * continue an issue without a container, and the page never waits for Docker. The watcher moves the requests of the
 * live conversations to the host.
 */
final class ContainerLiveFolder implements LiveFolder {

    private static final System.Logger LOGGER = System.getLogger(ContainerLiveFolder.class.getName());
    private static final Path FOLDER = Path.of(ContainerClone.WORKSPACE, "live");
    private static final String PRIVATE_FILE_PERMISSIONS = "rw-------";
    /** The agent can make a program of the image slow, and one thread checks all the issues. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private static final String PRESENT = "present";
    private static final String CHECK = """
            if [ -f "$1" ]; then echo present; fi
            """;
    private static final String CREATE = """
            set -eu
            rm -rf "$1"
            mkdir -m 700 "$1"
            """;
    /** Parameters: the file, and its permissions in the form of chmod. */
    private static final String WRITE = """
            set -eu
            mkdir -p "$(dirname "$1")"
            cat > "$1"
            chmod "$2" "$1"
            """;
    private static final String DELETE = """
            rm -rf "$1"
            """;

    private final DockerCommand docker;
    private final IssueContainers containers;
    private final IssueTransfers transfers;
    private final Path requestFolder;
    private final Map<String, LiveFile> sharedFiles = new ConcurrentHashMap<>();

    ContainerLiveFolder(DockerCommand docker, IssueContainers containers, IssueTransfers transfers, Path workFolder) {
        this.docker = docker;
        this.containers = containers;
        this.transfers = transfers;
        this.requestFolder = workFolder.resolve("continue-requests");
    }

    @Override
    public void prepare() {
        // Each open makes the folder in the container of its issue.
    }

    /** The agent can change the folder, so each open makes it again with the shared files. */
    @Override
    public void prepareIssue(int issueNumber) throws IOException {
        ContainerShell shell = openShell(issueNumber);
        shell.run(CREATE, FOLDER.toString());
        for (LiveFile file : sharedFiles.values()) {
            writeToTheContainer(shell, file);
        }
    }

    @Override
    public Path resolve(String fileName) {
        return FOLDER.resolve(fileName);
    }

    /** The start of the worker has no container, so prepareIssue writes the file. */
    @Override
    public void writeShared(LiveFile file) {
        sharedFiles.put(file.name(), file);
    }

    @Override
    public void write(int issueNumber, LiveFile file) throws IOException {
        writeToTheContainer(openShell(issueNumber), file);
    }

    @Override
    public void writeForTheWorker(LiveFile file) throws IOException {
        AtomicFileWriter.write(requestFolder.resolve(file.name()), file.content(), file.permissions());
    }

    @Override
    public boolean exists(int issueNumber, String fileName) {
        return Files.exists(requestFolder.resolve(fileName));
    }

    /** The lock stops the watcher from a move of a request that this call deletes. */
    @Override
    public synchronized void delete(int issueNumber, String fileName) throws IOException {
        Files.deleteIfExists(requestFolder.resolve(fileName));
        if (transfers.hasFilesToCollect(issueNumber, CommandType.LIVE_CONVERSATION)) {
            deleteFromTheContainer(issueNumber, fileName);
        }
    }

    /** A block must not fail because of a container that does not answer. The next open deletes the folder. */
    private void deleteFromTheContainer(int issueNumber, String fileName) {
        try {
            createRequestShell(issueNumber).run(DELETE, resolve(fileName).toString());
        } catch (DockerException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The live file {0} stays in the container: {1}", fileName,
                    exception.getMessage());
        }
    }

    @Override
    public ContinueRequestWatcher createContinueWatcher(Runnable listener) {
        return new ContainerContinueWatcher(this, listener);
    }

    /**
     * Moves the new continue requests of the live conversations to the host.
     *
     * @return true when there was a new request
     */
    synchronized boolean moveContinueRequestsToTheHost() {
        boolean hasNewRequest = false;
        for (int issueNumber : transfers.findIssuesInLiveConversation()) {
            hasNewRequest |= moveContinueRequestToTheHost(issueNumber);
        }
        return hasNewRequest;
    }

    /** A container that does not run has no new request. A failure for one issue does not stop the others. */
    private boolean moveContinueRequestToTheHost(int issueNumber) {
        String fileName = LiveFiles.continueMarkerName(issueNumber);
        String marker = resolve(fileName).toString();
        try {
            ContainerShell shell = createRequestShell(issueNumber);
            if (!shell.run(CHECK, marker).equals(PRESENT)) {
                return false;
            }
            writeForTheWorker(new LiveFile(fileName, PRESENT.getBytes(StandardCharsets.UTF_8),
                    PRIVATE_FILE_PERMISSIONS));
            shell.run(DELETE, marker);
            return true;
        } catch (IOException | UncheckedIOException exception) {
            LOGGER.log(System.Logger.Level.DEBUG, "The continue request of the issue #{0} is not known: {1}",
                    String.valueOf(issueNumber), exception.getMessage());
            return false;
        }
    }

    private ContainerShell createRequestShell(int issueNumber) {
        return new ContainerShell(docker, containers.nameContainer(issueNumber), REQUEST_TIMEOUT);
    }

    private ContainerShell openShell(int issueNumber) throws IOException {
        return containers.openShell(issueNumber)
                .orElseThrow(() -> new IOException("The issue " + issueNumber + " has no container."));
    }

    private void writeToTheContainer(ContainerShell shell, LiveFile file) throws IOException {
        Path copy = Files.createTempFile("factory-live", ".copy");
        try {
            Files.write(copy, file.content());
            shell.runWithInput(copy, WRITE, resolve(file.name()).toString(), toModeOfChmod(file.permissions()));
        } finally {
            Files.deleteIfExists(copy);
        }
    }

    /** For example, rwxr-x--- becomes u=rwx,g=rx,o= */
    private static String toModeOfChmod(String permissions) {
        return "u=" + permissions.substring(0, 3).replace("-", "")
                + ",g=" + permissions.substring(3, 6).replace("-", "")
                + ",o=" + permissions.substring(6).replace("-", "");
    }
}
