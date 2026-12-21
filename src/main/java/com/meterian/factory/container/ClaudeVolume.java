package com.meterian.factory.container;

import com.meterian.factory.provider.ApiKeyFiles;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The volume where claude keeps its login and its sessions. All the containers of a factory share it. Without the
 * container of an issue, the worker uses a container without a network that goes away after one script.
 */
final class ClaudeVolume {

    /** The folder of the volume in each container. */
    static final String FOLDER = "/claude";

    private static final Path EMPTY_FILE = Path.of("/dev/null");
    private static final Path CREDENTIALS_FOLDER = Path.of(FOLDER, ApiKeyFiles.FOLDER_NAME);
    private static final String PRESENT = "present";
    private static final String CHECK = """
            if [ -f "$1" ] && [ ! -L "$1" ]; then echo present; fi
            """;
    /** The move replaces the old file in one step. A link or a file of the agent in place of the folder goes away. */
    private static final String WRITE = """
            set -eu
            umask 077
            folder=$(dirname "$1")
            if [ -L "$folder" ] || [ ! -d "$folder" ]; then rm -rf "$folder"; mkdir "$folder"; fi
            chmod 700 "$folder"
            rm -rf "$1.new"
            cat > "$1.new"
            chmod "$2" "$1.new"
            mv -f "$1.new" "$1"
            """;
    private static final String DELETE = """
            rm -rf "$1"
            """;

    private final DockerCommand docker;
    private final ContainerNames names;
    private final String image;

    ClaudeVolume(DockerCommand docker, ContainerNames names, String image) {
        this.docker = docker;
        this.names = names;
        this.image = image;
    }

    /** The value of the option --mount. */
    static String toMountOption(ContainerNames names) {
        return "type=volume,source=" + names.nameClaudeVolume() + ",target=" + FOLDER;
    }

    /** True only for a regular file. A symbolic link counts as a missing file. */
    boolean hasFile(Path file) {
        return docker.run(createCommand(CHECK, file.toString())).strip().equals(PRESENT);
    }

    /**
     * Writes the files that give the API key to claude, with the paths of the container.
     *
     * @return the path of the settings file in each container
     */
    Path writeApiKeyFiles(String apiKey) {
        try {
            Path helper = CREDENTIALS_FOLDER.resolve(ApiKeyFiles.HELPER_FILE_NAME);
            Path settings = CREDENTIALS_FOLDER.resolve(ApiKeyFiles.SETTINGS_FILE_NAME);
            writeFile(helper, ApiKeyFiles.createHelper(apiKey), "700");
            writeFile(settings, ApiKeyFiles.createSettings(helper, CREDENTIALS_FOLDER), "600");
            return settings;
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot write the API key files to the volume of claude", exception);
        }
    }

    /** Deletes the files of an earlier start in API key mode. Missing files are not a failure. */
    void deleteApiKeyFiles() {
        docker.run(createCommand(DELETE, CREDENTIALS_FOLDER.toString()));
    }

    /** The content goes through the standard input, so that no list of processes shows the key. */
    private void writeFile(Path file, byte[] content, String mode) throws IOException {
        Path copy = Files.createTempFile("factory-credential", ".copy");
        try {
            Files.write(copy, content);
            docker.writeOutput(createCommand(WRITE, file.toString(), mode), copy, EMPTY_FILE, 0);
        } finally {
            Files.deleteIfExists(copy);
        }
    }

    private List<String> createCommand(String script, String... parameters) {
        List<String> command = new ArrayList<>(List.of("container", "run", "--rm", "--interactive",
                "--pull", "never", "--network", "none", "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--mount", toMountOption(names)));
        command.addAll(ProxyVariables.createEmptyOptions());
        command.addAll(List.of("--entrypoint", "sh", image, "-c", script, "factory"));
        command.addAll(List.of(parameters));
        return command;
    }
}
