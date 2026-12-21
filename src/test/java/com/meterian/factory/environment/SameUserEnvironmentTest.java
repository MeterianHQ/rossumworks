package com.meterian.factory.environment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SameUserEnvironmentTest {

    @TempDir
    Path directory;

    @Test
    void aCommandRunsInTheWorktree() throws Exception {
        Path worktree = Files.createDirectories(directory.resolve("issue-7"));

        String output = runToTheEnd(shellCommand(worktree, "pwd", Map.of(), CommandInput.NONE));

        assertThat(output.strip()).isEqualTo(worktree.toRealPath().toString());
    }

    @Test
    void aVariableOfTheCommandReplacesAVariableOfTheWorker() throws Exception {
        String output = runToTheEnd(shellCommand(directory, "echo \"$KEPT $REPLACED\"",
                Map.of("REPLACED", "command"), CommandInput.NONE));

        assertThat(output.strip()).isEqualTo("worker command");
    }

    @Test
    void aCommandGetsNoCredentialVariable() throws Exception {
        String output = runToTheEnd(shellCommand(directory, "echo \"[$GH_TOKEN$ANTHROPIC_API_KEY]\"",
                Map.of("ANTHROPIC_API_KEY", "secret"), CommandInput.NONE));

        assertThat(output.strip()).isEqualTo("[]");
    }

    @Test
    void aCommandWithoutInputReadsTheEndOfTheInputAtOnce() throws Exception {
        String output = runToTheEnd(shellCommand(directory, "cat; echo ended", Map.of(), CommandInput.NONE));

        assertThat(output.strip()).isEqualTo("ended");
    }

    @Test
    void aCommandReadsTheInputThatTheWorkerWrites() throws Exception {
        Process process = createEnvironment()
                .createProcess(shellCommand(directory, "cat", Map.of(), CommandInput.FROM_WORKER)).start();
        try (OutputStream input = process.getOutputStream()) {
            input.write("the prompt".getBytes(StandardCharsets.UTF_8));
        }

        assertThat(readOutput(process)).isEqualTo("the prompt");
    }

    @Test
    void stopEndsTheCommandAndItsBackgroundProcess() throws Exception {
        IssueEnvironment environment = createEnvironment();
        Process process = environment.createProcess(shellCommand(directory, "sleep 60 & echo $! > child.pid; wait",
                Map.of(), CommandInput.NONE)).start();
        ProcessHandle child = ProcessHandle.of(waitForTheChildProcessId()).orElseThrow();

        environment.stop(directory, process);

        assertThat(process.waitFor(5, TimeUnit.SECONDS)).isTrue();
        child.onExit().get(5, TimeUnit.SECONDS);
    }

    @Test
    void theLifeCycleStepsKeepTheWorktreeAsItIs() throws IOException {
        Path file = Files.writeString(directory.resolve("file.txt"), "content");
        IssueEnvironment environment = createEnvironment();

        environment.recover(directory);
        environment.prepare(directory, new CommandContext(CommandType.BUILD, "main"));
        environment.collect(directory, CommandType.BUILD);
        environment.remove(directory);
        assertThat(environment.takeNotes(directory)).isEmpty();

        try (Stream<Path> files = Files.list(directory)) {
            assertThat(files).containsExactly(file);
        }
        assertThat(file).hasContent("content");
    }

    private IssueEnvironment createEnvironment() {
        return new SameUserEnvironment(directory.resolve("claude-home"), directory.resolve("live"),
                Map.of("PATH", System.getenv("PATH"), "KEPT", "worker", "REPLACED", "worker", "GH_TOKEN", "secret"));
    }

    private static IssueCommand shellCommand(Path worktree, String script, Map<String, String> variables,
            CommandInput input) {
        return new IssueCommand(CommandType.BUILD, worktree, List.of("sh", "-c", script), variables, input);
    }

    private String runToTheEnd(IssueCommand command) throws Exception {
        return readOutput(createEnvironment().createProcess(command).start());
    }

    private static String readOutput(Process process) throws Exception {
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
        return output;
    }

    private long waitForTheChildProcessId() throws Exception {
        Path file = directory.resolve("child.pid");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!Files.exists(file) || Files.readString(file).isBlank()) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            Thread.sleep(20);
        }
        return Long.parseLong(Files.readString(file).strip());
    }
}
