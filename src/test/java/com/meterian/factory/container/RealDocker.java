package com.meterian.factory.container;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;
import java.util.List;

/**
 * The real Docker of the integration tests. A machine without Docker skips these tests, but the variable
 * FACTORY_DOCKER_TESTS=required makes Docker necessary.
 */
final class RealDocker {

    private static final Duration TIMEOUT = Duration.ofMinutes(5);
    private static final String TEST_RESOURCES = "src/test/resources";
    private static final String DOCKERFILE = TEST_RESOURCES + "/container/Dockerfile";

    private final DockerCommand command = new DockerCommand("docker", TIMEOUT);

    static RealDocker requireOrSkip() {
        RealDocker docker = new RealDocker();
        if (!"required".equals(System.getenv("FACTORY_DOCKER_TESTS"))) {
            assumeTrue(docker.isAvailable(), "Docker is not available");
        }
        return docker;
    }

    DockerCommand command() {
        return command;
    }

    String run(String... arguments) {
        return command.run(List.of(arguments)).strip();
    }

    /** Gives the ID and not a name, so that two builds on one machine do not change the image of each other. */
    String buildImage(String stage) {
        return run("image", "build", "--quiet", "--target", stage, "--file", DOCKERFILE, TEST_RESOURCES);
    }

    private boolean isAvailable() {
        try {
            run("container", "ls");
            return true;
        } catch (DockerException exception) {
            return false;
        }
    }
}
