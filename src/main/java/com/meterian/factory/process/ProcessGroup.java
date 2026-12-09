package com.meterian.factory.process;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Ends a process that ProcessGroupLauncher starts, with all processes of its process group: TERM first, then KILL
 * after a grace time. The process makes its group only when it calls setsid. Before that moment, a signal to the
 * group finds no group, so the process and its descendants get KILL directly.
 */
public final class ProcessGroup {

    private static final System.Logger LOGGER = System.getLogger(ProcessGroup.class.getName());
    private static final Duration GRACE = Duration.ofSeconds(2);
    private static final long POLL_MILLISECONDS = 50;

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
        List<ProcessHandle> descendants = process.descendants().toList();
        process.destroyForcibly();
        descendants.forEach(ProcessHandle::destroyForcibly);
        waitForExit(process);
    }

    private static void waitForExit(Process process) {
        try {
            process.waitFor(GRACE.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static void terminateGroup(long groupId) {
        signal("-TERM", groupId);
        waitUntilEmpty(groupId);
        if (isAlive(groupId)) {
            signal("-KILL", groupId);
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
        return signal("-0", groupId);
    }

    private static boolean signal(String signal, long groupId) {
        try {
            ProcessBuilder builder = new ProcessBuilder("kill", signal, "--", "-" + groupId)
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
