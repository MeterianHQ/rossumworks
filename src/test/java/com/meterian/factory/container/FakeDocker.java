package com.meterian.factory.container;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** A fake docker program in a folder. It records each command, and gives the answers of the test. */
public final class FakeDocker {

    private static final Path SCRIPT = Path.of("src/test/resources/fake-docker.sh");
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final Path folder;
    private final Path program;

    public FakeDocker(Path folder) throws IOException {
        this.folder = folder;
        this.program = Files.copy(SCRIPT, folder.resolve("docker"));
        program.toFile().setExecutable(true);
    }

    public DockerCommand command() {
        return new DockerCommand(program.toString(), TIMEOUT);
    }

    /** @param command the two words of the command, for example "image inspect" */
    public void answer(String command, String output) throws IOException {
        Files.writeString(folder.resolve(fileName(command) + ".output"), output);
    }

    public void fail(String command, String error) throws IOException {
        Files.writeString(folder.resolve(fileName(command) + ".error"), error);
    }

    public List<String> commands() throws IOException {
        Path file = folder.resolve("commands.txt");
        return Files.exists(file) ? Files.readAllLines(file) : List.of();
    }

    private static String fileName(String command) {
        return command.replace(' ', '-');
    }
}
