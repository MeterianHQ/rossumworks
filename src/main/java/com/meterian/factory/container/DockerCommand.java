package com.meterian.factory.container;

import com.meterian.factory.process.ChildEnvironment;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Runs docker commands on the machine of the worker. Each command has a time limit. */
public final class DockerCommand {

    private static final String DOCKER_PROGRAM = "docker";
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);
    private static final File EMPTY_INPUT = new File("/dev/null");
    private static final int WORDS_OF_THE_NAME = 2;

    private final String program;
    private final Duration timeout;

    public DockerCommand() {
        this(DOCKER_PROGRAM, DEFAULT_TIMEOUT);
    }

    /** Uses another docker program or another time limit, for the tests. */
    DockerCommand(String program, Duration timeout) {
        this.program = program;
        this.timeout = timeout;
    }

    /**
     * Runs the command to its end and returns its standard output.
     *
     * @param arguments the two words of the command, for example container and restart, and then its options
     * @throws DockerException when the command fails, with the message of Docker
     */
    String run(List<String> arguments) {
        Path outputFile = null;
        Path errorFile = null;
        try {
            outputFile = Files.createTempFile("factory-docker", ".out");
            errorFile = Files.createTempFile("factory-docker", ".err");
            Process process = start(arguments, outputFile, errorFile);
            waitForTheEnd(process, arguments);
            verifySuccess(process, arguments, errorFile);
            return Files.readString(outputFile);
        } catch (IOException exception) {
            throw new DockerException("The command " + describe(arguments)
                    + " cannot run. Make sure that Docker is installed.", exception);
        } finally {
            deleteQuietly(outputFile);
            deleteQuietly(errorFile);
        }
    }

    private Process start(List<String> arguments, Path outputFile, Path errorFile) throws IOException {
        List<String> command = new ArrayList<>(List.of(program));
        command.addAll(arguments);
        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectInput(EMPTY_INPUT)
                .redirectOutput(outputFile.toFile())
                .redirectError(errorFile.toFile());
        ChildEnvironment.removeAnthropicCredentials(builder.environment());
        return builder.start();
    }

    private void waitForTheEnd(Process process, List<String> arguments) {
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new DockerException("The command " + describe(arguments) + " did not end in "
                        + timeout.toSeconds() + " seconds.");
            }
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new DockerException("The command " + describe(arguments) + " was interrupted.",
                    new InterruptedIOException(exception.getMessage()));
        }
    }

    private static void verifySuccess(Process process, List<String> arguments, Path errorFile) throws IOException {
        if (process.exitValue() != 0) {
            throw new DockerException("The command " + describe(arguments) + " failed: "
                    + Files.readString(errorFile).strip());
        }
    }

    /** Names only the command: the options contain paths of the machine, and a note can show the message. */
    private static String describe(List<String> arguments) {
        return "docker " + String.join(" ", arguments.subList(0, WORDS_OF_THE_NAME));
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
