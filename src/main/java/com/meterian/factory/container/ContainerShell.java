package com.meterian.factory.container;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the scripts of the worker in a container that runs. A script gets its values as parameters, so a value is
 * never a part of the script. The output of a script comes from the container, so it always has a maximum size.
 */
final class ContainerShell {

    private static final Duration TIMEOUT = Duration.ofMinutes(10);
    private static final Path EMPTY_INPUT = Path.of("/dev/null");
    private static final long MAXIMUM_TEXT_BYTES = 100_000;
    private static final String ROOT_USER_ID = "0";
    private static final String SCRIPT_NAME = "factory";

    private final DockerCommand docker;
    private final String containerName;

    ContainerShell(DockerCommand docker, String containerName) {
        this.docker = docker.withTimeout(TIMEOUT);
        this.containerName = containerName;
    }

    String containerName() {
        return containerName;
    }

    /** Runs the script and returns its short output, without the white space at its end. */
    String run(String script, String... parameters) {
        return runWithInput(EMPTY_INPUT, script, parameters);
    }

    /** Runs the script with the content of the file as its standard input. */
    String runWithInput(Path inputFile, String script, String... parameters) {
        Path outputFile = null;
        try {
            outputFile = Files.createTempFile("factory-container", ".out");
            if (!docker.writeOutput(createCommand(script, parameters), inputFile, outputFile, MAXIMUM_TEXT_BYTES)) {
                throw new DockerException("The output of a script in the container " + containerName
                        + " is too large.");
            }
            return new String(Files.readAllBytes(outputFile), StandardCharsets.UTF_8).stripTrailing();
        } catch (IOException exception) {
            throw new DockerException("The output of a script in the container " + containerName
                    + " cannot be read.", exception);
        } finally {
            deleteQuietly(outputFile);
        }
    }

    /**
     * Runs the script and writes its standard output to the file.
     *
     * @return false when the output is larger than the maximum; the file is then not complete
     */
    boolean writeOutput(Path outputFile, long maximumBytes, String script, String... parameters) {
        return docker.writeOutput(createCommand(script, parameters), EMPTY_INPUT, outputFile, maximumBytes);
    }

    /** Makes a folder where the user of the image can write. Only root can make a folder in the root folder. */
    void createSharedFolder(String folder) {
        docker.run(List.of("container", "exec", "--user", ROOT_USER_ID, containerName,
                "mkdir", "-p", "-m", "1777", folder));
    }

    private List<String> createCommand(String script, String... parameters) {
        List<String> command = new ArrayList<>(List.of("container", "exec", "--interactive", containerName,
                "sh", "-c", script, SCRIPT_NAME));
        command.addAll(List.of(parameters));
        return command;
    }

    private static void deleteQuietly(Path file) {
        try {
            if (file != null) {
                Files.deleteIfExists(file);
            }
        } catch (IOException ignored) {
            // The file is in the temporary folder.
        }
    }
}
