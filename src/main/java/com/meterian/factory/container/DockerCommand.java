package com.meterian.factory.container;

import com.meterian.factory.process.ChildEnvironment;
import com.meterian.factory.process.ProcessGroupLauncher;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
        return run(arguments, (outputFile, errorOutput) -> errorOutput.readText());
    }

    /**
     * The same as run, but the message of a failure also has the start of the standard output. It is for a program
     * that writes its answer there and then ends with an exit code that is not 0.
     */
    String runWithOutputInFailure(List<String> arguments) {
        return run(arguments,
                (outputFile, errorOutput) -> readStart(outputFile) + "\n" + errorOutput.readText());
    }

    private String run(List<String> arguments, FailureText failureText) {
        Path outputFile = null;
        try {
            outputFile = Files.createTempFile("factory-docker", ".out");
            Process process = start(arguments, outputFile);
            ErrorOutput errorOutput = ErrorOutput.readFrom(process);
            waitForTheEnd(process, arguments);
            if (process.exitValue() != 0) {
                throw createFailure(arguments, failureText.read(outputFile, errorOutput));
            }
            return Files.readString(outputFile);
        } catch (IOException exception) {
            throw createStartFailure(arguments, exception);
        } finally {
            deleteQuietly(outputFile);
        }
    }

    private static String readStart(Path outputFile) throws IOException {
        try (InputStream output = Files.newInputStream(outputFile)) {
            return new String(output.readNBytes(ErrorOutput.MAXIMUM_BYTES), StandardCharsets.UTF_8);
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
        try {
            Process process = start(createBuilder(arguments).redirectInput(inputFile.toFile()));
            ErrorOutput errorOutput = ErrorOutput.readFrom(process);
            CompletableFuture<Boolean> isComplete = CompletableFuture.supplyAsync(
                    () -> copyOutput(process, outputFile, maximumBytes), task -> Thread.ofVirtual().start(task));
            waitForTheEnd(process, arguments);
            if (!isComplete.join()) {
                return false;
            }
            verifySuccess(process, arguments, errorOutput);
            return true;
        } catch (IOException exception) {
            throw createStartFailure(arguments, exception);
        } catch (CompletionException exception) {
            throw new DockerException("The output of the command " + describe(arguments) + " cannot be written: "
                    + exception.getCause().getMessage());
        }
    }

    /**
     * Builds the process of a long command, for example a session. The caller sets the input and the output, and
     * starts the process. The process leads its own process group: a Ctrl-C in the terminal of the worker thus does
     * not end it before the worker stops the command in the container.
     */
    ProcessBuilder createLongProcess(List<String> arguments) {
        Map<String, String> environment = new HashMap<>(System.getenv());
        ChildEnvironment.removeAnthropicCredentials(environment);
        return ProcessGroupLauncher.createForThisSystem().prepare(createCommand(arguments), environment);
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

    private Process start(List<String> arguments, Path outputFile) throws IOException {
        return start(createBuilder(arguments)
                .redirectInput(EMPTY_INPUT)
                .redirectOutput(outputFile.toFile()));
    }

    private ProcessBuilder createBuilder(List<String> arguments) {
        return new ProcessBuilder(createCommand(arguments));
    }

    /** The program docker with the arguments, for a caller that starts the process. */
    List<String> createCommand(List<String> arguments) {
        List<String> command = new ArrayList<>(List.of(program));
        command.addAll(arguments);
        return command;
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

    private static void verifySuccess(Process process, List<String> arguments, ErrorOutput errorOutput) {
        if (process.exitValue() != 0) {
            throw createFailure(arguments, errorOutput.readText());
        }
    }

    private static DockerException createFailure(List<String> arguments, String text) {
        return new DockerException("The command " + describe(arguments) + " failed: " + CodeText.format(text));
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

    /** Selects the text of a failed command that its message shows. */
    @FunctionalInterface
    private interface FailureText {

        String read(Path outputFile, ErrorOutput errorOutput) throws IOException;
    }
}
