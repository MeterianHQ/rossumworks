package com.meterian.factory.process;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessGroupTest {

    private static final String PATH = System.getenv("PATH");
    private static final String WAIT_FOR_RELEASE_BEFORE_SETSID =
            "touch \"$0.ready\"; until [ -e \"$0\" ]; do sleep 0.05; done; exec \"$@\"";
    private static final Duration CONDITION_TIMEOUT = Duration.ofSeconds(10);
    private static final long POLL_MILLISECONDS = 20;
    private static final ProcessGroupLauncher LAUNCHER = ProcessGroupLauncher.createForThisSystem();

    private final String marker = String.format("30.%06d",
            Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000));

    @TempDir
    Path directory;

    @AfterEach
    void killTheProcessesOfTheMarker() {
        findProcessesOfTheMarker().forEach(ProcessHandle::destroyForcibly);
    }

    @Test
    void endsAProcessThatDoesNotHaveItsGroupYet() throws Exception {
        Path started = directory.resolve("started");
        Path release = directory.resolve("release");
        ProcessBuilder builder = LAUNCHER.prepare(List.of("sh", "-c", "touch " + started + "; sleep 30"),
                Map.of("PATH", PATH));
        addWaitForReleaseBeforeSetsid(builder, release);
        Process process = start(builder);
        assertThat(waitUntil(() -> Files.exists(Path.of(release + ".ready")))).isTrue();

        ProcessGroup.terminate(process);

        assertThat(process.isAlive()).isFalse();
        Files.createFile(release);
        assertThat(started).doesNotExist();
    }

    @Test
    void endsAChildThatOutlivesTheLeaderOfTheGroup() throws Exception {
        Path childIdFile = directory.resolve("child.pid");
        String command = "sleep 30 & echo $! > " + childIdFile + ".partial; mv " + childIdFile + ".partial "
                + childIdFile + "; exit 0";
        Process process = start(LAUNCHER.prepare(List.of("sh", "-c", command), Map.of("PATH", PATH)));
        process.waitFor();
        ProcessHandle child = findChild(childIdFile);

        ProcessGroup.terminate(process);

        assertThat(child.onExit()).succeedsWithin(CONDITION_TIMEOUT);
    }

    @Test
    void endsAChildThatStartsWhileTheProcessWithoutGroupGetsTheKill() throws Exception {
        String command = "while :; do sleep " + marker + " & sleep 0.01; done";
        Process process = start(new ProcessBuilder("sh", "-c", command));
        assertThat(waitUntil(() -> findProcessesOfTheMarker().size() > 1)).isTrue();

        ProcessGroup.terminate(process);

        assertThat(process.isAlive()).isFalse();
        assertThat(waitUntil(() -> findProcessesOfTheMarker().isEmpty())).isTrue();
    }

    private static void addWaitForReleaseBeforeSetsid(ProcessBuilder builder, Path release) {
        List<String> command = new ArrayList<>(List.of("sh", "-c", WAIT_FOR_RELEASE_BEFORE_SETSID,
                release.toString()));
        command.addAll(builder.command());
        builder.command(command);
    }

    private static Process start(ProcessBuilder builder) throws IOException {
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
        return builder.start();
    }

    private static ProcessHandle findChild(Path childIdFile) throws IOException {
        long childId = Long.parseLong(Files.readString(childIdFile).strip());
        Optional<ProcessHandle> child = ProcessHandle.of(childId);
        assertThat(child).isPresent();
        return child.get();
    }

    /** The loop of the shell and each of its children have the marker in their arguments. */
    private List<ProcessHandle> findProcessesOfTheMarker() {
        return ProcessHandle.allProcesses()
                .filter(ProcessHandle::isAlive)
                .filter(process -> process.info().arguments().stream()
                        .flatMap(Arrays::stream)
                        .anyMatch(argument -> argument.contains(marker)))
                .toList();
    }

    private static boolean waitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + CONDITION_TIMEOUT.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                return false;
            }
            Thread.sleep(POLL_MILLISECONDS);
        }
        return true;
    }
}
