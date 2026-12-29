package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DockerCommandTest {

    @TempDir
    Path directory;

    @Test
    void runGivesTheOutputOfDocker() throws Exception {
        FakeDocker docker = new FakeDocker(directory);
        docker.answer("image inspect", "sha256:1\n");

        String output = docker.command().run(List.of("image", "inspect", "my-image:1"));

        assertThat(output).isEqualTo("sha256:1\n");
        assertThat(docker.commands()).containsExactly("image inspect my-image:1");
    }

    /** An UncheckedIOException moves the issue to the block state. */
    @Test
    void aFailureGivesTheMessageOfDockerWithoutTheOptions() throws Exception {
        FakeDocker docker = new FakeDocker(directory);
        docker.fail("container run", "Cannot connect to the Docker daemon.\n");

        assertThatThrownBy(() -> docker.command().run(List.of("container", "run", "--detach")))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("The command docker container run failed: ` Cannot connect to the Docker daemon. `");
    }

    /** The standard output can come from the agent, and a note can show the message. */
    @Test
    void aFailureOfRunDoesNotShowTheStandardOutput() throws Exception {
        FakeDocker docker = new FakeDocker(directory);
        docker.answer("container run", "the answer\n");
        docker.fail("container run", "the error\n");

        assertThatThrownBy(() -> docker.command().run(List.of("container", "run")))
                .hasMessage("The command docker container run failed: ` the error `");
    }

    @Test
    void runWithOutputInFailureShowsTheStandardOutputAndTheErrorOutput() throws Exception {
        FakeDocker docker = new FakeDocker(directory);
        docker.answer("container run", "the answer\n");
        docker.fail("container run", "the error\n");

        assertThatThrownBy(() -> docker.command().runWithOutputInFailure(List.of("container", "run")))
                .isInstanceOf(DockerException.class)
                .hasMessage("The command docker container run failed: ` the answer the error `");
    }

    @Test
    void runWithOutputInFailureShowsOnlyTheStartOfALargeOutput() throws Exception {
        FakeDocker docker = new FakeDocker(directory);
        docker.answer("container exec", "a".repeat(10_000_000));
        docker.fail("container exec", "");

        assertThatThrownBy(() -> docker.command().runWithOutputInFailure(List.of("container", "exec")))
                .satisfies(DockerCommandTest::verifyShortMessage);
    }

    @Test
    void aMissingProgramGivesAMessage() {
        DockerCommand command = new DockerCommand(directory.resolve("missing").toString(), Duration.ofSeconds(5));

        assertThatThrownBy(() -> command.run(List.of("container", "ls")))
                .isInstanceOf(DockerException.class)
                .hasMessage("The command docker container ls cannot run. Make sure that Docker is installed.");
    }

    /** The program cat stands in for docker: it writes its input to its output. */
    @Test
    void writeOutputSendsTheInputFileAndWritesTheOutputFile() throws Exception {
        Path input = Files.write(directory.resolve("input"), new byte[] {0, -1, 10});
        Path output = directory.resolve("output");

        boolean isComplete = new DockerCommand("cat", Duration.ofSeconds(5))
                .writeOutput(List.of("-", "-"), input, output, 3);

        assertThat(isComplete).isTrue();
        assertThat(output).hasBinaryContent(new byte[] {0, -1, 10});
    }

    @Test
    void writeOutputStopsACommandWithALargeOutput() throws Exception {
        Path output = directory.resolve("output");

        boolean isComplete = new DockerCommand("cat", Duration.ofSeconds(5))
                .writeOutput(List.of("/dev/zero", "/dev/zero"), Path.of("/dev/null"), output, 1000);

        assertThat(isComplete).isFalse();
        assertThat(Files.size(output)).isLessThanOrEqualTo(1000);
    }

    @Test
    void writeOutputGivesTheMessageOfAFailure() throws Exception {
        FakeDocker docker = new FakeDocker(directory);
        docker.fail("container exec", "No such container\n");

        assertThatThrownBy(() -> docker.command().writeOutput(List.of("container", "exec", "name"),
                Path.of("/dev/null"), directory.resolve("output"), 1000))
                .isInstanceOf(DockerException.class)
                .hasMessage("The command docker container exec failed: ` No such container `");
    }

    /** The error output can come from the agent. The byte 0xFF is never a part of a UTF-8 text. */
    @Test
    void aLargeErrorOutputGivesAShortMessage() throws Exception {
        FakeDocker docker = new FakeDocker(directory);
        byte[] errorOutput = new byte[10_000_000];
        Arrays.fill(errorOutput, (byte) 0xFF);
        Files.write(directory.resolve("container-exec.error"), errorOutput);
        List<String> arguments = List.of("container", "exec", "name");

        assertThatThrownBy(() -> docker.command().writeOutput(arguments, Path.of("/dev/null"),
                directory.resolve("output"), 1000)).satisfies(DockerCommandTest::verifyShortMessage);
        assertThatThrownBy(() -> docker.command().run(arguments)).satisfies(DockerCommandTest::verifyShortMessage);
    }

    private static void verifyShortMessage(Throwable failure) {
        assertThat(failure).isInstanceOf(DockerException.class);
        assertThat(failure.getMessage()).startsWith("The command docker container exec failed: ")
                .hasSizeLessThan(5000);
    }

    @Test
    void aCommandThatDoesNotEndStopsAtTheTimeout() {
        DockerCommand command = new DockerCommand("sleep", Duration.ofMillis(200));

        assertThatThrownBy(() -> command.run(List.of("30", "30")))
                .isInstanceOf(DockerException.class)
                .hasMessageContaining("did not end in");
    }
}
