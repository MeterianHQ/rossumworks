package com.meterian.factory.container;

import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.nio.file.Files;
import java.nio.file.Path;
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

    public IssueContainers(DockerCommand docker, RepositoryName repository, Path workFolder,
            ContainerSettings settings) {
        this.docker = docker;
        this.names = new ContainerNames(repository);
        this.workFolder = workFolder.toAbsolutePath().normalize();
        this.settings = settings;
        this.finder = new ContainerFinder(docker);
        this.creator = new ContainerCreator(docker, names, this.workFolder, settings);
        this.image = new ContainerImage(docker, settings.image());
    }

    /**
     * Gives the issue a container that runs, has the current settings, and has no process of an earlier action.
     * A container with an open live conversation keeps its processes and its settings. A replaced container loses
     * its files, so the caller collects the work of the agent first.
     */
    void prepare(int issueNumber, boolean isConversationOpen) {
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
        findOwnContainer(issueNumber).ifPresent(container -> removeContainer(container.name()));
        removeNetwork(names.nameIssueContainer(issueNumber));
    }

    /** Removes each container and each network of the work folder whose issue has no worktree. */
    public void removeWithoutWorktree() {
        WorkspaceLayout layout = new WorkspaceLayout(workFolder);
        finder.findIssueNumbers(workFolder).forEach((name, issueNumber) -> {
            if (!Files.isDirectory(layout.worktree(issueNumber))) {
                removeContainer(name);
                removeNetwork(name);
            }
        });
    }

    /** Two factories of one repository on one machine give the same name, so the label tells the owner. */
    private Optional<ExistingContainer> findOwnContainer(int issueNumber) {
        Optional<ExistingContainer> container = finder.findContainer(names.nameIssueContainer(issueNumber));
        container.ifPresent(this::verifyWorkFolder);
        return container;
    }

    private void verifyWorkFolder(ExistingContainer container) {
        if (!container.workFolder().equals(workFolder.toString())) {
            throw new DockerException("The container " + container.name() + " belongs to the work folder "
                    + container.workFolder() + ".");
        }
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
            removeNetwork(nameContainer(issueNumber));
            creator.createNetwork(issueNumber);
            creator.connectToNetwork(issueNumber);
            docker.run(startCommand);
        }
    }

    /** The option --volumes removes only the volumes without a name, thus not the volume of claude. */
    private void removeContainer(String name) {
        docker.run(List.of("container", "rm", "--force", "--volumes", name));
    }

    private void removeNetwork(String name) {
        docker.run(List.of("network", "rm", "--force", name));
    }
}
