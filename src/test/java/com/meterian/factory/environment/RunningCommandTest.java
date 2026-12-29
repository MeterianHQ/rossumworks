package com.meterian.factory.environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.testing.RecordingEnvironment;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunningCommandTest {

    @TempDir
    Path worktree;

    /** A stop of the worker and a block send the stop again, so a stop that failed must not count as done. */
    @Test
    void theSecondTryOfAStopThatFailedEndsTheProcess() throws Exception {
        RecordingEnvironment environment =
                new RecordingEnvironment(RecordingEnvironment.createSameUser(worktree, System.getenv()));
        environment.failTheNextStop();
        Process process = environment.createProcess(new IssueCommand(CommandType.BUILD, worktree,
                List.of("sleep", "60"), Map.of(), CommandInput.NONE)).start();
        RunningCommand command = new RunningCommand(environment, worktree, CommandType.BUILD);
        command.attach(process);

        assertThatThrownBy(command::requestStop).isInstanceOf(UncheckedIOException.class);
        assertThat(process.isAlive()).isTrue();

        command.requestStop();

        assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(environment.steps()).endsWith("failed-stop " + worktree.getFileName(),
                "stop " + worktree.getFileName());
    }
}
