package com.meterian.factory.container;

import java.util.ArrayList;
import java.util.List;

/** Reads and checks the image of the owner. It never downloads an image. */
final class ContainerImage {

    private static final String ROOT_USER_ID = "0";

    private final DockerCommand docker;
    private final String name;

    ContainerImage(DockerCommand docker, String name) {
        this.docker = docker;
        this.name = name;
    }

    String readId() {
        try {
            return docker.run(List.of("image", "inspect", "--format", "{{.Id}}", name)).strip();
        } catch (DockerException exception) {
            throw new DockerException("The worker cannot read the image " + name + ". Build it on this machine: the"
                    + " worker does not download it. " + exception.getMessage(), exception.getCause());
        }
    }

    /** Asks the image for the number of its user: a user with another name can also have the rights of root. */
    void verifyUserIsNotRoot(String imageId) {
        List<String> command = new ArrayList<>(List.of("container", "run", "--rm", "--pull", "never",
                "--network", "none", "--cap-drop", "ALL", "--security-opt", "no-new-privileges"));
        command.addAll(ProxyVariables.createEmptyOptions());
        command.addAll(List.of("--entrypoint", "id", imageId, "-u"));
        String userId = docker.run(command);
        if (userId.strip().equals(ROOT_USER_ID)) {
            throw new DockerException("The image " + name + " runs as root. Set a user that is not root with USER in"
                    + " its Dockerfile.");
        }
    }
}
