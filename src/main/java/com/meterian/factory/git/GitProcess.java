package com.meterian.factory.git;

import com.meterian.factory.process.ChildEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** Runs one git process in an isolated environment. A process with a timeout ends at the timeout. */
final class GitProcess {

    private static final Map<String, String> ISOLATION = Map.of(
            "GIT_CONFIG_GLOBAL", "/dev/null",
            "GIT_CONFIG_NOSYSTEM", "1",
            "GIT_TERMINAL_PROMPT", "0",
            "GIT_SSH_COMMAND", "ssh -o BatchMode=yes -o ConnectTimeout=30 -o ServerAliveInterval=15"
                    + " -o ServerAliveCountMax=4");
    private static final List<String> REDIRECTING_VARIABLES = List.of(
            "GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_ASKPASS", "SSH_ASKPASS");

    /** The output holds the bytes of the standard output as git wrote them. */
    record Result(int exitCode, byte[] output, String errorOutput) {

        String outputText() {
            return new String(output, StandardCharsets.UTF_8);
        }
    }

    private final Map<String, String> extraEnvironment;
    private final List<String> settings;
    private final Optional<Path> indexFile;

    /** The isolation entries always win over the extra entries. */
    GitProcess(Map<String, String> extraEnvironment) {
        this(extraEnvironment, List.of(), Optional.empty());
    }

    private GitProcess(Map<String, String> extraEnvironment, List<String> settings, Optional<Path> indexFile) {
        this.extraEnvironment = Map.copyOf(extraEnvironment);
        this.settings = List.copyOf(settings);
        this.indexFile = indexFile;
    }

    /** @param setting a git setting for each command, for example core.symlinks=false */
    GitProcess withSetting(String setting) {
        List<String> newSettings = new ArrayList<>(settings);
        newSettings.addAll(List.of("-c", setting));
        return new GitProcess(extraEnvironment, newSettings, indexFile);
    }

    /** Uses this file in place of the index of the worktree. */
    GitProcess withIndexFile(Path newIndexFile) {
        return new GitProcess(extraEnvironment, settings, Optional.of(newIndexFile));
    }

    /** The process gets no input: its standard input is closed at the start. */
    Result execute(Path directory, Optional<Duration> timeout, List<String> arguments) {
        Path outputFile = null;
        Path errorFile = null;
        try {
            outputFile = Files.createTempFile("factory-git", ".out");
            errorFile = Files.createTempFile("factory-git", ".err");
            Process process = start(directory, arguments, outputFile, errorFile);
            process.getOutputStream().close();
            int exitCode = waitForExit(process, timeout, arguments);
            return new Result(exitCode, Files.readAllBytes(outputFile), Files.readString(errorFile));
        } catch (IOException exception) {
            throw new GitException("git " + String.join(" ", arguments) + " cannot run", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new GitException("git " + String.join(" ", arguments) + " was interrupted", exception);
        } finally {
            deleteQuietly(outputFile);
            deleteQuietly(errorFile);
        }
    }

    /** Reads the output of git during its run. */
    interface OutputReader<T> {

        /** The reader can return before the end of the output. Git then ends at once. */
        T read(InputStream output) throws IOException;
    }

    /** Gives the output directly to the reader, so that an output without an end cannot fill the disk. */
    <T> T readOutput(Path directory, List<String> arguments, OutputReader<T> reader) {
        Process process = null;
        try {
            process = createBuilder(directory, arguments).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            process.getOutputStream().close();
            InputStream output = process.getInputStream();
            T result = reader.read(output);
            boolean isAtTheEnd = output.read() < 0;
            if (isAtTheEnd && process.waitFor() != 0) {
                throw new GitException("git " + String.join(" ", arguments) + " failed with exit code "
                        + process.exitValue());
            }
            return result;
        } catch (IOException exception) {
            throw new GitException("git " + String.join(" ", arguments) + " cannot run", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new GitException("git " + String.join(" ", arguments) + " was interrupted", exception);
        } finally {
            if (process != null) {
                process.destroyForcibly();
            }
        }
    }

    private Process start(Path directory, List<String> arguments, Path outputFile, Path errorFile)
            throws IOException {
        return createBuilder(directory, arguments)
                .redirectOutput(outputFile.toFile())
                .redirectError(errorFile.toFile())
                .start();
    }

    private ProcessBuilder createBuilder(Path directory, List<String> arguments) {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(settings);
        command.addAll(arguments);
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile());
        Map<String, String> environment = builder.environment();
        environment.putAll(extraEnvironment);
        ChildEnvironment.removeAnthropicCredentials(environment);
        environment.keySet().removeAll(REDIRECTING_VARIABLES);
        indexFile.ifPresent(file -> environment.put("GIT_INDEX_FILE", file.toString()));
        environment.putAll(ISOLATION);
        return builder;
    }

    private static int waitForExit(Process process, Optional<Duration> timeout, List<String> arguments)
            throws InterruptedException {
        if (timeout.isEmpty()) {
            return process.waitFor();
        }
        if (process.waitFor(timeout.get().toMillis(), TimeUnit.MILLISECONDS)) {
            return process.exitValue();
        }
        endWithDescendants(process);
        throw new GitException("git " + arguments.getFirst() + " did not end in " + describe(timeout.get()) + ".");
    }

    /** Git does not lead a process group, so the descendants (ssh, a hook) end one by one, then git. */
    private static void endWithDescendants(Process process) throws InterruptedException {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        process.waitFor();
    }

    private static String describe(Duration duration) {
        boolean inMinutes = duration.toSeconds() % 60 == 0;
        long amount = inMinutes ? duration.toMinutes() : duration.toSeconds();
        String unit = inMinutes ? "minute" : "second";
        return amount + " " + unit + (amount == 1 ? "" : "s");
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
