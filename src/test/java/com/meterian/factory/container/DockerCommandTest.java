package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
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
                .hasMessage("The command docker container run failed: Cannot connect to the Docker daemon.");
    }

    @Test
    void aMissingProgramGivesAMessage() {
        DockerCommand command = new DockerCommand(directory.resolve("missing").toString(), Duration.ofSeconds(5));

        assertThatThrownBy(() -> command.run(List.of("container", "ls")))
                .isInstanceOf(DockerException.class)
                .hasMessage("The command docker container ls cannot run. Make sure that Docker is installed.");
    }

    @Test
    void aCommandThatDoesNotEndStopsAtTheTimeout() {
        DockerCommand command = new DockerCommand("sleep", Duration.ofMillis(200));

        assertThatThrownBy(() -> command.run(List.of("30", "30")))
                .isInstanceOf(DockerException.class)
                .hasMessageContaining("did not end in");
    }
}
