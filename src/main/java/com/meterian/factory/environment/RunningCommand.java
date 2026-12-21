package com.meterian.factory.environment;

import java.nio.file.Path;

/**
 * One command of an issue, from the prepare of its environment to the collect of its files. The command stops only
 * one time. A thread that comes during the stop waits for its end, so the collect never reads files that change.
 */
public final class RunningCommand implements AutoCloseable {

    private final IssueEnvironment environment;
    private final Path worktree;
    private final CommandType type;
    private Process process;
    private boolean ended;
    private volatile boolean stopRequested;

    public RunningCommand(IssueEnvironment environment, Path worktree, CommandType type) {
        this.environment = environment;
        this.worktree = worktree;
        this.type = type;
    }

    /** Takes the started process. A stop that came before the start ends it at once. */
    public synchronized void attach(Process startedProcess) {
        process = startedProcess;
        startedProcess.onExit().thenRun(this::end);
        if (stopRequested) {
            end();
        }
    }

    public synchronized Process process() {
        return process;
    }

    /** The request is visible before the end of the process, so the reader of the output sees the reason. */
    public void requestStop() {
        stopRequested = true;
        end();
    }

    public boolean isStopRequested() {
        return stopRequested;
    }

    /** Ends the process and the processes that it started. After a stop that failed, the next call tries again. */
    public synchronized void end() {
        if (process == null || ended) {
            return;
        }
        runWithoutInterrupt(() -> environment.stop(worktree, process));
        ended = true;
    }

    /**
     * Ends the command, and then brings its files to the worktree. When the stop fails, the files stay in the
     * environment, and the next recover brings them.
     */
    @Override
    public void close() {
        end();
        runWithoutInterrupt(() -> environment.collect(worktree, type));
    }

    /** An interrupt of the thread must not leave a process or lose the files. The thread gets it back after the step. */
    private static void runWithoutInterrupt(Runnable step) {
        boolean wasInterrupted = Thread.interrupted();
        try {
            step.run();
        } finally {
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
