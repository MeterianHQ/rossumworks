package com.meterian.factory.build;

import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandInput;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.IssueCommand;
import com.meterian.factory.environment.IssueEnvironment;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Runs a build command in a worktree, in its own process group. A stop ends the group. */
public final class BuildRunner {

    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);
    private static final String OUTPUT_NOT_ENDED = "The build output did not end.";

    private final IssueEnvironment environment;
    private final RunningBuilds runningBuilds;

    public BuildRunner(IssueEnvironment environment) {
        this.environment = environment;
        this.runningBuilds = new RunningBuilds(environment);
    }

    /** Ends the build that runs in the worktree, for example on a block of the issue. */
    public void stopBuild(Path worktree) {
        runningBuilds.stop(worktree);
    }

    /** Ends all builds and starts no new build, for example when the factory stops. */
    public void stopAllBuilds() {
        runningBuilds.stopAll();
    }

    /** @param targetBranch the target branch of the issue, without the prefix origin/ */
    public BuildOutcome run(Path worktree, String targetBranch, BuildSettings settings) {
        if (runningBuilds.refusesNewBuilds()) {
            return BuildOutcome.createStopped();
        }
        environment.prepare(worktree, new CommandContext(CommandType.BUILD, targetBranch));
        try {
            return runInEnvironment(worktree, settings);
        } finally {
            environment.collect(worktree, CommandType.BUILD);
        }
    }

    private BuildOutcome runInEnvironment(Path worktree, BuildSettings settings) {
        Process process;
        try {
            process = startProcess(worktree, settings);
        } catch (IOException exception) {
            return new BuildOutcome(false, "The build did not start: " + exception.getMessage());
        }
        if (!runningBuilds.register(worktree, process)) {
            endProcessGroup(worktree, process);
            return BuildOutcome.createStopped();
        }
        try {
            BuildOutcome outcome = collectOutcome(worktree, process);
            return runningBuilds.wasStopped(worktree) ? BuildOutcome.createStopped() : outcome;
        } finally {
            runningBuilds.unregister(worktree);
            endProcessGroup(worktree, process);
        }
    }

    private BuildOutcome collectOutcome(Path worktree, Process process) {
        OutputTail tail = new OutputTail();
        CompletableFuture<Void> reading = CompletableFuture.runAsync(() -> readOutput(process, tail),
                runnable -> Thread.ofVirtual().start(runnable));
        try {
            int exitCode = process.waitFor();
            endProcessGroup(worktree, process);
            reading.get(READ_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            return BuildOutcome.createExited(exitCode, tail.text());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new BuildOutcome(false, "The build was interrupted.");
        } catch (TimeoutException exception) {
            return new BuildOutcome(false, tail.text() + "\n" + OUTPUT_NOT_ENDED);
        } catch (ExecutionException exception) {
            return new BuildOutcome(false, "The build output cannot be read: " + exception.getCause());
        }
    }

    private void endProcessGroup(Path worktree, Process process) {
        boolean wasInterrupted = Thread.interrupted();
        environment.stop(worktree, process);
        if (wasInterrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private Process startProcess(Path worktree, BuildSettings settings) throws IOException {
        ProcessBuilder builder = environment.createProcess(new IssueCommand(worktree,
                List.of("sh", "-c", settings.command()), settings.environment(), CommandInput.NONE));
        builder.redirectErrorStream(true);
        return builder.start();
    }

    private void readOutput(Process process, OutputTail tail) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            tail.readAll(reader);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
