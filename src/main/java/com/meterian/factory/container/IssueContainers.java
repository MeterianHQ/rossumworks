package com.meterian.factory.container;

import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The life of the containers of the issues: one container and one network for each issue. */
public final class IssueContainers {

    private final DockerCommand docker;
    private final ContainerNames names;
    private final Path workFolder;
    private final ContainerSettings settings;
    private final ContainerFinder finder;
    private final ContainerCreator creator;
    private final ContainerImage image;
    private final IssueNetworks networks;

    public IssueContainers(DockerCommand docker, RepositoryName repository, Path workFolder,
            ContainerSettings settings) {
        this.docker = docker;
        this.names = new ContainerNames(repository);
        this.workFolder = workFolder.toAbsolutePath().normalize();
        this.settings = settings;
        this.finder = new ContainerFinder(docker);
        this.creator = new ContainerCreator(docker, names, this.workFolder, settings);
        this.image = new ContainerImage(docker, settings.image());
        this.networks = new IssueNetworks(docker, names, this.workFolder, settings.allowedHosts());
    }

    /** Starts a new proxy with the current allowed hosts, also for the containers that exist. */
    void startProxy() {
        networks.startProxy();
    }

    /** Connects the proxy to a network that is not of an issue, for example the network of the checks at start. */
    void connectProxyTo(String networkName) {
        networks.connectProxyToOtherNetwork(networkName);
    }

    /** This does nothing when the proxy is not in the network, or does not exist. */
    void disconnectProxyFrom(String networkName) {
        networks.disconnectProxyFrom(networkName);
    }

    /** Reads the ID of the image, and checks that the image is on this machine. */
    String readImageId() {
        return image.readId();
    }

    /**
     * Gives the issue a container that runs, has the current settings, has no process of an earlier action, and has
     * a connection to the proxy. A container with an open live conversation keeps its processes and its settings. A
     * replaced container loses its files, so the caller collects the work of the agent first.
     */
    void prepare(int issueNumber, boolean isConversationOpen) {
        prepareContainer(issueNumber, isConversationOpen);
        networks.connectProxy(nameContainer(issueNumber));
    }

    private void prepareContainer(int issueNumber, boolean isConversationOpen) {
        Optional<ExistingContainer> container = findOwnContainer(issueNumber);
        if (container.isPresent() && isConversationOpen) {
            start(issueNumber);
            return;
        }
        String imageId = image.readId();
        boolean hasCurrentSettings = container.isPresent()
                && container.get().settingsHash().equals(settings.computeHash(imageId));
        if (hasCurrentSettings) {
            restart(issueNumber);
        }
        if (!hasCurrentSettings || !hasWritableWorkspace(container.get())) {
            replace(issueNumber, imageId);
        }
    }

    /** A stop of the worker during the creation leaves a container without a writable workspace, thus without files. */
    private boolean hasWritableWorkspace(ExistingContainer container) {
        return new ContainerWorkspace(docker, container.name()).isWritable();
    }

    /** Gives a shell in the container of the issue, and starts a container that does not run. Empty without one. */
    Optional<ContainerShell> openShell(int issueNumber) {
        Optional<ExistingContainer> container = findOwnContainer(issueNumber);
        container.ifPresent(found -> start(issueNumber));
        return container.map(found -> new ContainerShell(docker, found.name()));
    }

    /** False for a container that does not exist. A Docker that does not answer throws an exception. */
    boolean isRunning(int issueNumber) {
        return findOwnContainer(issueNumber).map(ExistingContainer::isRunning).orElse(false);
    }

    String nameContainer(int issueNumber) {
        return names.nameIssueContainer(issueNumber);
    }

    /** True when the system ended a process because of the memory limit, since the last start of the container. */
    boolean hasReachedTheMemoryLimit(int issueNumber) {
        return findOwnContainer(issueNumber)
                .map(container -> finder.hasReachedTheMemoryLimit(container.name())).orElse(false);
    }

    /** Ends each process in the container of the issue, when it exists. The files stay. */
    void endProcesses(int issueNumber) {
        findOwnContainer(issueNumber).ifPresent(container -> restart(issueNumber));
    }

    /** Removes the container and the network of the issue, when they exist. The volume of claude stays. */
    public void remove(int issueNumber) {
        Optional<ExistingContainer> ownContainer = findOwnContainer(issueNumber);
        networks.verifyWorkFolder(nameContainer(issueNumber));
        ownContainer.ifPresent(container -> removeContainer(container.name()));
        networks.remove(nameContainer(issueNumber));
    }

    /**
     * Removes each container and each network of the work folder whose issue has no worktree. A failure does not stop
     * the removal of the others.
     *
     * @throws DockerException at the end, with the message of each failure
     */
    public void removeWithoutWorktree() {
        WorkspaceLayout layout = new WorkspaceLayout(workFolder);
        List<String> failures = new ArrayList<>();
        finder.findIssueNumbers(workFolder).forEach((name, issueNumber) -> {
            if (!Files.isDirectory(layout.worktree(issueNumber))) {
                try {
                    removeContainer(name);
                    networks.remove(name);
                } catch (DockerException exception) {
                    failures.add(name + ": " + exception.getMessage());
                }
            }
        });
        if (!failures.isEmpty()) {
            throw new DockerException("The worker cannot remove all the containers without a worktree. "
                    + String.join(" ", failures));
        }
    }

    private Optional<ExistingContainer> findOwnContainer(int issueNumber) {
        Optional<ExistingContainer> container = finder.findContainer(names.nameIssueContainer(issueNumber));
        container.ifPresent(found -> found.verifyWorkFolder(workFolder));
        return container;
    }

    /** The check of the image comes first, so that a wrong image does not remove the old container. */
    private void replace(int issueNumber, String imageId) {
        image.verifyUserIsNotRoot(imageId);
        remove(issueNumber);
        creator.create(issueNumber, imageId);
    }

    /** This does nothing when the container runs. */
    private void start(int issueNumber) {
        runWithNetwork(issueNumber, List.of("container", "start", nameContainer(issueNumber)));
    }

    /** This also starts a container that does not run. */
    private void restart(int issueNumber) {
        runWithNetwork(issueNumber, List.of("container", "restart", "-t", "0", nameContainer(issueNumber)));
    }

    /**
     * The owner can delete the network of a stopped container, for example with docker network prune. Such a
     * container cannot start, but it can have work of the agent. Thus it gets a new network and stays.
     */
    private void runWithNetwork(int issueNumber, List<String> startCommand) {
        try {
            docker.run(startCommand);
        } catch (DockerException exception) {
            if (finder.hasItsNetwork(nameContainer(issueNumber))) {
                throw exception;
            }
            networks.remove(nameContainer(issueNumber));
            creator.createNetwork(issueNumber);
            creator.connectToNetwork(issueNumber);
            docker.run(startCommand);
        }
    }

    /** The option --volumes removes only the volumes without a name, thus not the volume of claude. */
    private void removeContainer(String name) {
        docker.run(List.of("container", "rm", "--force", "--volumes", name));
    }
}
