package com.meterian.factory.container;

import com.meterian.factory.process.ChildEnvironment;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/** Runs docker commands on the machine of the worker. Each command has a time limit. */
public final class DockerCommand {

    private static final String DOCKER_PROGRAM = "docker";
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);
    private static final File EMPTY_INPUT = new File("/dev/null");
    private static final int WORDS_OF_THE_NAME = 2;
    private static final int COPY_BUFFER_BYTES = 64 * 1024;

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
            throw createStartFailure(arguments, exception);
        } finally {
            deleteQuietly(outputFile);
            deleteQuietly(errorFile);
        }
    }

    /** The same docker with a longer time limit, for a command that copies large files. */
    DockerCommand withTimeout(Duration newTimeout) {
        return new DockerCommand(program, newTimeout);
    }

    /**
     * Runs the command with an input file and writes its standard output to a file. The command ends when its output
     * is larger than the maximum, so that a container cannot fill the disk of the host.
     *
     * @return false when the output is larger than the maximum; the output file is then not complete
     * @throws DockerException when the command fails, with the message of Docker
     */
    boolean writeOutput(List<String> arguments, Path inputFile, Path outputFile, long maximumBytes) {
        Path errorFile = null;
        try {
            errorFile = Files.createTempFile("factory-docker", ".err");
            Process process = start(createBuilder(arguments, errorFile).redirectInput(inputFile.toFile()));
            CompletableFuture<Boolean> isComplete = CompletableFuture.supplyAsync(
                    () -> copyOutput(process, outputFile, maximumBytes), task -> Thread.ofVirtual().start(task));
            waitForTheEnd(process, arguments);
            if (!isComplete.join()) {
                return false;
            }
            verifySuccess(process, arguments, errorFile);
            return true;
        } catch (IOException exception) {
            throw createStartFailure(arguments, exception);
        } catch (CompletionException exception) {
            throw new DockerException("The output of the command " + describe(arguments) + " cannot be written: "
                    + exception.getCause().getMessage());
        } finally {
            deleteQuietly(errorFile);
        }
    }

    private static boolean copyOutput(Process process, Path outputFile, long maximumBytes) {
        try (InputStream source = process.getInputStream(); OutputStream target = Files.newOutputStream(outputFile)) {
            byte[] buffer = new byte[COPY_BUFFER_BYTES];
            long copiedBytes = 0;
            int readBytes;
            while ((readBytes = source.read(buffer)) >= 0) {
                copiedBytes += readBytes;
                if (copiedBytes > maximumBytes) {
                    process.destroyForcibly();
                    return false;
                }
                target.write(buffer, 0, readBytes);
            }
            return true;
        } catch (IOException exception) {
            process.destroyForcibly();
            throw new UncheckedIOException(exception);
        }
    }

    private Process start(List<String> arguments, Path outputFile, Path errorFile) throws IOException {
        return start(createBuilder(arguments, errorFile)
                .redirectInput(EMPTY_INPUT)
                .redirectOutput(outputFile.toFile()));
    }

    private ProcessBuilder createBuilder(List<String> arguments, Path errorFile) {
        List<String> command = new ArrayList<>(List.of(program));
        command.addAll(arguments);
        return new ProcessBuilder(command).redirectError(errorFile.toFile());
    }

    private static Process start(ProcessBuilder builder) throws IOException {
        ChildEnvironment.removeAnthropicCredentials(builder.environment());
        return builder.start();
    }

    private static DockerException createStartFailure(List<String> arguments, IOException exception) {
        return new DockerException("The command " + describe(arguments)
                + " cannot run. Make sure that Docker is installed.", exception);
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
