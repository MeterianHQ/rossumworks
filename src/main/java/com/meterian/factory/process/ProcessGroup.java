package com.meterian.factory.process;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Ends a process that ProcessGroupLauncher starts, with all processes of its process group: TERM first, then KILL
 * after a grace time. The process makes its group only when it calls setsid. Before that moment, a signal to the
 * group finds no group, so the process and its descendants get KILL directly.
 */
public final class ProcessGroup {

    private static final System.Logger LOGGER = System.getLogger(ProcessGroup.class.getName());
    private static final Duration GRACE = Duration.ofSeconds(2);
    private static final long POLL_MILLISECONDS = 50;
    private static final int MAXIMUM_STOP_ROUNDS = 100;

    private ProcessGroup() {
    }

    public static void terminate(Process process) {
        long groupId = process.pid();
        if (!isAlive(groupId) && process.isAlive()) {
            killProcessWithoutGroup(process);
        }
        terminateGroup(groupId);
    }

    /** After KILL, the process cannot make its group. terminateGroup ends a group that it made before the KILL. */
    private static void killProcessWithoutGroup(Process process) {
        List<ProcessHandle> stoppedProcesses = stopWithDescendants(process.toHandle());
        stoppedProcesses.forEach(ProcessHandle::destroyForcibly);
        waitForExit(process);
    }

    /**
     * Sends STOP to the process and to its descendants. A stopped process cannot start a child, so the list is
     * complete when a new read finds no new descendant. A KILL also ends a stopped process. The limit of rounds
     * prevents an endless loop when the STOP fails.
     */
    private static List<ProcessHandle> stopWithDescendants(ProcessHandle process) {
        Set<ProcessHandle> stoppedProcesses = new LinkedHashSet<>();
        List<ProcessHandle> newProcesses = List.of(process);
        for (int round = 0; round < MAXIMUM_STOP_ROUNDS && !newProcesses.isEmpty(); round++) {
            stop(newProcesses);
            stoppedProcesses.addAll(newProcesses);
            newProcesses = process.descendants().filter(Predicate.not(stoppedProcesses::contains)).toList();
        }
        stoppedProcesses.addAll(newProcesses);
        return List.copyOf(stoppedProcesses);
    }

    private static void stop(List<ProcessHandle> processes) {
        List<String> processIds = processes.stream().map(process -> Long.toString(process.pid())).toList();
        signal("-STOP", processIds);
    }

    private static void waitForExit(Process process) {
        try {
            process.waitFor(GRACE.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static void terminateGroup(long groupId) {
        signalGroup("-TERM", groupId);
        waitUntilEmpty(groupId);
        if (isAlive(groupId)) {
            signalGroup("-KILL", groupId);
        }
    }

    private static void waitUntilEmpty(long groupId) {
        long deadline = System.nanoTime() + GRACE.toNanos();
        while (isAlive(groupId) && System.nanoTime() < deadline) {
            try {
                Thread.sleep(POLL_MILLISECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static boolean isAlive(long groupId) {
        return signalGroup("-0", groupId);
    }

    private static boolean signalGroup(String signal, long groupId) {
        return signal(signal, List.of("-" + groupId));
    }

    /** A target is a process ID, or a minus sign and the ID of a process group. */
    private static boolean signal(String signal, List<String> targets) {
        try {
            List<String> command = new ArrayList<>(List.of("kill", signal, "--"));
            command.addAll(targets);
            ProcessBuilder builder = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD);
            ChildEnvironment.removeAnthropicCredentials(builder.environment());
            Process signaller = builder.start();
            return signaller.waitFor() == 0;
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The signal to the process group failed.", exception);
            return false;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
