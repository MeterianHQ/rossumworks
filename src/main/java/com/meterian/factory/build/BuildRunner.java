package com.meterian.factory.build;

import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandInput;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.IssueCommand;
import com.meterian.factory.environment.IssueEnvironment;
import com.meterian.factory.environment.RunningCommand;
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
    private final RunningBuilds runningBuilds = new RunningBuilds();

    public BuildRunner(IssueEnvironment environment) {
        this.environment = environment;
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
        RunningCommand build = new RunningCommand(environment, worktree, CommandType.BUILD);
        // The registration comes first and ends last, so that a stop during the prepare or the collect is not lost.
        if (!runningBuilds.register(worktree, build)) {
            return BuildOutcome.createStopped();
        }
        try {
            BuildOutcome outcome = runInEnvironment(build, worktree, targetBranch, settings);
            return build.isStopRequested() ? BuildOutcome.createStopped() : outcome;
        } finally {
            runningBuilds.unregister(worktree);
        }
    }

    /**
     * The close ends the build and collects its files. Java keeps the first exception when the close also fails. A
     * prepare that fails starts no collect.
     */
    private BuildOutcome runInEnvironment(RunningCommand build, Path worktree, String targetBranch,
            BuildSettings settings) {
        environment.prepare(worktree, new CommandContext(CommandType.BUILD, targetBranch));
        try (build) {
            if (build.isStopRequested()) {
                return BuildOutcome.createStopped();
            }
            build.attach(startProcess(worktree, settings));
            return collectOutcome(build);
        } catch (IOException exception) {
            return new BuildOutcome(false, "The build did not start: " + exception.getMessage());
        }
    }

    private BuildOutcome collectOutcome(RunningCommand build) {
        Process process = build.process();
        OutputTail tail = new OutputTail();
        CompletableFuture<Void> reading = CompletableFuture.runAsync(() -> readOutput(process, tail),
                runnable -> Thread.ofVirtual().start(runnable));
        try {
            int exitCode = process.waitFor();
            build.end();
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

    private Process startProcess(Path worktree, BuildSettings settings) throws IOException {
        ProcessBuilder builder = environment.createProcess(new IssueCommand(CommandType.BUILD, worktree,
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
