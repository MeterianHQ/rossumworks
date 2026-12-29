package com.meterian.factory.container;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The checks of the isolation mode container at the start of the worker, and the start of the proxy. A check that
 * fails stops the start with a message for the owner: the worker never falls back to the mode same-user.
 */
final class ContainerStart {

    private static final System.Logger LOGGER = System.getLogger(ContainerStart.class.getName());
    private static final String LINUX = "linux";
    private static final String MOUNT_TABLE = "/proc/self/mountinfo";

    private final DockerCommand docker;
    private final IssueContainers containers;
    private final ContainerNames names;
    private final Path workFolder;
    private final ContainerSettings settings;
    private final StartNetwork startNetwork;
    private final String systemName;

    /** @param systemName the name of the system of the worker, as the property os.name gives it */
    ContainerStart(DockerCommand docker, IssueContainers containers, ContainerNames names, Path workFolder,
            ContainerSettings settings, HostInterfaces hostInterfaces, String systemName) {
        this.docker = docker;
        this.containers = containers;
        this.names = names;
        this.workFolder = workFolder;
        this.settings = settings;
        this.startNetwork = new StartNetwork(docker, hostInterfaces, names, workFolder);
        this.systemName = systemName;
    }

    /**
     * Makes the checks and starts the proxy.
     *
     * @param claudeCommand claude.command of worker.yaml: the command of claude in the image
     * @return the container of the usage session, which has the checked image
     * @throws DockerException with a message for the owner
     */
    UsageSessionContainer run(String claudeCommand) {
        verifyLinux();
        verifyServer();
        String imageId = containers.readImageId();
        new ImageRequirements(docker, settings.image()).verify(imageId, claudeCommand);
        verifyReadOnlyMounts(imageId);
        startTheProxyWithTheStartNetwork();
        removeContainersWithoutWorktree();
        return new UsageSessionContainer(docker, names, names.nameUsageContainer(workFolder), startNetwork.name(),
                imageId, claudeCommand);
    }

    /** The tests of the network filter ran only on Linux. On macOS, a container can possibly connect to the Mac. */
    private void verifyLinux() {
        if (!systemName.toLowerCase(Locale.ROOT).startsWith(LINUX)) {
            throw new DockerException("The isolation mode container works only on Linux in this version. This system"
                    + " is " + systemName + ". Set isolation.mode to same-user in worker.yaml.");
        }
    }

    private void verifyServer() {
        String version;
        try {
            version = docker.run(List.of("version", "--format", "{{.Server.Version}}")).strip();
        } catch (DockerException exception) {
            throw new DockerException("Docker does not answer. Start Docker, and give the user of the worker access"
                    + " to it. " + exception.getMessage(), exception.getCause());
        }
        if (version.isEmpty()) {
            throw new DockerException("Docker does not answer. Start Docker, and give the user of the worker access"
                    + " to it.");
        }
    }

    /** The bridge of the network exists only with a container in the network, so the proxy starts first. */
    private void startTheProxyWithTheStartNetwork() {
        containers.disconnectProxyFrom(startNetwork.name());
        startNetwork.replace();
        containers.startProxy();
        containers.connectProxyTo(startNetwork.name());
        startNetwork.verifyIsolation();
    }

    /**
     * Docker 25 and Linux 5.12 make a mount read-only with all the mounts below it. An older Docker refuses the
     * option, and the mount table proves the effect on the others.
     */
    private void verifyReadOnlyMounts(String imageId) {
        if (settings.readOnlyMounts().isEmpty()) {
            return;
        }
        MountTable table = MountTable.parse(readMountTable(imageId));
        for (ReadOnlyMount mount : settings.readOnlyMounts()) {
            Optional<String> writable = table.findWritableMount(mount.containerFolder());
            if (writable.isPresent()) {
                throw new DockerException("The read-only mount of " + mount.hostFolder() + " at "
                        + mount.containerFolder() + " has a writable folder in the container: " + writable.get()
                        + ". The isolation mode container needs Docker 25 or later and Linux 5.12 or later.");
            }
        }
    }

    private String readMountTable(String imageId) {
        List<String> command = new ArrayList<>(List.of("container", "run", "--rm", "--pull", "never",
                "--network", "none", "--cap-drop", "ALL", "--security-opt", "no-new-privileges"));
        command.addAll(ProxyVariables.createEmptyOptions());
        for (ReadOnlyMount mount : settings.readOnlyMounts()) {
            command.addAll(List.of("--mount", mount.toMountOption()));
        }
        command.addAll(List.of("--entrypoint", "cat", imageId, MOUNT_TABLE));
        try {
            return docker.run(command);
        } catch (DockerException exception) {
            throw new DockerException("Docker cannot make the folders of isolation.read-only-mounts read-only with"
                    + " all the folders below them. The isolation mode container needs Docker 25 or later and Linux"
                    + " 5.12 or later. " + exception.getMessage(), exception.getCause());
        }
    }

    /** A container without a worktree has no work to keep. A failure does not stop the start. */
    private void removeContainersWithoutWorktree() {
        try {
            containers.removeWithoutWorktree();
        } catch (DockerException exception) {
            LOGGER.log(System.Logger.Level.WARNING, exception.getMessage());
        }
    }
}
