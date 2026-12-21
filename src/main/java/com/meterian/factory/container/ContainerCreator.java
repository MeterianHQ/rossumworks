package com.meterian.factory.container;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Creates the container of an issue and its network, with the limits that protect the owner. */
final class ContainerCreator {

    /**
     * The version of the definition of the container: the options of the commands of this class. A change of these
     * options needs a new version. The next prepare then replaces each container with the old options.
     */
    static final String DEFINITION_VERSION = "2";

    private static final String MAXIMUM_PROCESSES = "2048";

    private final DockerCommand docker;
    private final ContainerNames names;
    private final Path workFolder;
    private final ContainerSettings settings;

    ContainerCreator(DockerCommand docker, ContainerNames names, Path workFolder, ContainerSettings settings) {
        this.docker = docker;
        this.names = names;
        this.workFolder = workFolder;
        this.settings = settings;
    }

    void create(int issueNumber, String imageId) {
        createNetwork(issueNumber);
        createContainer(issueNumber, imageId);
        new ContainerWorkspace(docker, names.nameIssueContainer(issueNumber)).create();
    }

    /** Connects a container that does not run to a new network with its name. The container keeps its files. */
    void connectToNetwork(int issueNumber) {
        String name = names.nameIssueContainer(issueNumber);
        docker.run(List.of("network", "connect", name, name));
    }

    /** The mode isolated gives the network no address on the host, so a container cannot connect to the host. */
    void createNetwork(int issueNumber) {
        List<String> command = new ArrayList<>(List.of("network", "create", "--internal", "--ipv6=false",
                "--opt", "com.docker.network.bridge.gateway_mode_ipv4=isolated"));
        command.addAll(createOwnerLabels(issueNumber));
        command.add(names.nameIssueContainer(issueNumber));
        docker.run(command);
    }

    private void createContainer(int issueNumber, String imageId) {
        String name = names.nameIssueContainer(issueNumber);
        List<String> command = new ArrayList<>(List.of("container", "run", "--detach", "--pull", "never",
                "--name", name, "--network", name, "--init",
                "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--memory", settings.memory(), "--pids-limit", MAXIMUM_PROCESSES));
        command.addAll(createOwnerLabels(issueNumber));
        command.addAll(List.of("--label", ContainerLabels.SETTINGS_HASH + "=" + settings.computeHash(imageId)));
        command.addAll(ProxyVariables.createFactoryOptions());
        command.addAll(createMounts());
        command.addAll(List.of("--entrypoint", "sleep", imageId, "infinity"));
        docker.run(command);
    }

    private List<String> createOwnerLabels(int issueNumber) {
        return List.of("--label", ContainerLabels.WORK_FOLDER + "=" + workFolder,
                "--label", ContainerLabels.ISSUE + "=" + issueNumber);
    }

    private List<String> createMounts() {
        List<String> mounts = new ArrayList<>(List.of("--mount", ClaudeVolume.toMountOption(names)));
        for (ReadOnlyMount mount : settings.readOnlyMounts()) {
            mounts.addAll(List.of("--mount", mount.toMountOption()));
        }
        return mounts;
    }
}
