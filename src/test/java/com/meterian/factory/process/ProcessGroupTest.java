package com.meterian.factory.process;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessGroupTest {

    private static final String PATH = System.getenv("PATH");
    private static final String DELAY_BEFORE_SETSID = "sleep 0.5; exec \"$@\"";
    private static final long TIME_AFTER_THE_DELAY_MILLISECONDS = 1500;
    private static final Duration EXIT_TIMEOUT = Duration.ofSeconds(5);
    private static final ProcessGroupLauncher LAUNCHER = ProcessGroupLauncher.createForThisSystem();

    @TempDir
    Path directory;

    @Test
    void endsAProcessThatDoesNotHaveItsGroupYet() throws Exception {
        Path started = directory.resolve("started");
        ProcessBuilder builder = LAUNCHER.prepare(List.of("sh", "-c", "touch " + started + "; sleep 30"),
                Map.of("PATH", PATH));
        addDelayBeforeSetsid(builder);
        Process process = start(builder);

        ProcessGroup.terminate(process);

        assertThat(process.isAlive()).isFalse();
        Thread.sleep(TIME_AFTER_THE_DELAY_MILLISECONDS);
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

        assertThat(child.onExit()).succeedsWithin(EXIT_TIMEOUT);
    }

    private static void addDelayBeforeSetsid(ProcessBuilder builder) {
        List<String> command = new ArrayList<>(List.of("sh", "-c", DELAY_BEFORE_SETSID, "sh"));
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
}
