package com.meterian.factory.container;

import java.util.ArrayList;
import java.util.List;

/** The folder of a container where the user of the image writes the clone. */
final class ContainerWorkspace {

    private static final String ROOT_USER_ID = "0";
    private static final String SHARED_FOLDER_MODE = "1777";
    private static final String WRITABLE = "writable";
    private static final String CHECK = "if [ -d \"$1\" ] && [ -w \"$1\" ]; then echo writable; fi";

    private final DockerCommand docker;
    private final String containerName;

    ContainerWorkspace(DockerCommand docker, String containerName) {
        this.docker = docker;
        this.containerName = containerName;
    }

    /**
     * Makes the folder in a new container. Only root can make it. The commands run before the code of the agent, and
     * their absolute paths ignore PATH, so root never runs a program of the agent.
     */
    void create() {
        runAsRoot("/bin/mkdir", "-p", "-m", SHARED_FOLDER_MODE, ContainerClone.WORKSPACE);
        // The command mkdir keeps the mode of a folder of the image. Root cannot change a folder of another user.
        if (!isWritable()) {
            runAsRoot("/bin/chmod", SHARED_FOLDER_MODE, ContainerClone.WORKSPACE);
        }
    }

    /** True when the folder exists and the user of the image can write in it. */
    boolean isWritable() {
        return new ContainerShell(docker, containerName).run(CHECK, ContainerClone.WORKSPACE).equals(WRITABLE);
    }

    private void runAsRoot(String... command) {
        List<String> arguments = new ArrayList<>(List.of("container", "exec", "--user", ROOT_USER_ID, containerName));
        arguments.addAll(List.of(command));
        docker.run(arguments);
    }
}
