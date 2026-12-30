package com.meterian.factory.configuration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.container.ReadOnlyMount;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReadOnlyMountRulesTest {

    @TempDir
    Path folder;

    private Path home;
    private Path workFolder;
    private ReadOnlyMountRules rules;

    @BeforeEach
    void createFolders() throws IOException {
        home = Files.createDirectories(folder.resolve("home/owner"));
        Files.createDirectories(home.resolve(".ssh/keys"));
        Files.createDirectories(home.resolve(".config/gh"));
        Files.createDirectories(home.resolve("projects/tools"));
        workFolder = Files.createDirectories(folder.resolve("factory/work"));
        Files.createDirectories(folder.resolve("agent/socket-folder"));
        rules = new ReadOnlyMountRules(home, List.of(workFolder, folder.resolve("factory/gatekeeper.git")),
                Map.of("SSH_AUTH_SOCK", folder.resolve("agent/socket-folder/agent.1").toString()));
    }

    @Test
    void acceptsAFolderOfToolsInTheHome() {
        assertThatCode(() -> rules.verify(mount(home.resolve("projects/tools"), "/opt/tools")))
                .doesNotThrowAnyException();
    }

    @Test
    void refusesTheRootFolderTheHomeAndAFolderAboveTheHome() {
        for (Path refused : List.of(Path.of("/"), home, home.getParent())) {
            assertThatThrownBy(() -> rules.verify(mount(refused, "/opt/tools")))
                    .isInstanceOf(ConfigurationException.class)
                    .hasMessageContaining("is the home folder or a folder above it");
        }
    }

    @Test
    void refusesAFolderInTheSecretsOfTheOwner() {
        for (Path refused : List.of(home.resolve(".ssh"), home.resolve(".ssh/keys"), home.resolve(".config/gh"))) {
            assertThatThrownBy(() -> rules.verify(mount(refused, "/opt/tools")))
                    .isInstanceOf(ConfigurationException.class)
                    .hasMessageContaining("is or contains");
        }
    }

    @Test
    void refusesALinkToASecretFolder() throws IOException {
        Path link = Files.createSymbolicLink(home.resolve("projects/keys"), home.resolve(".ssh"));

        assertThatThrownBy(() -> rules.verify(mount(link, "/opt/keys")))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("is or contains");
    }

    @Test
    void refusesTheWorkFolderAFolderInItAndAFolderThatContainsIt() {
        for (Path refused : List.of(workFolder, workFolder.resolve("repository"), folder.resolve("factory"))) {
            assertThatThrownBy(() -> rules.verify(mount(createFolder(refused), "/opt/work")))
                    .isInstanceOf(ConfigurationException.class)
                    .hasMessageContaining("is or contains");
        }
    }

    @Test
    void refusesAFolderWithTheSocketOfTheSshAgent() {
        assertThatThrownBy(() -> rules.verify(mount(folder.resolve("agent"), "/opt/agent")))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("is or contains");
    }

    // On macOS, the temporary folder is below the link /var, and the socket file can be absent.
    @Test
    void refusesAFolderWithTheSocketOfTheSshAgentBehindALinkWhenTheSocketIsAbsent() throws IOException {
        Path link = Files.createSymbolicLink(folder.resolve("linked"), folder);
        ReadOnlyMountRules linkedRules = new ReadOnlyMountRules(home, List.of(workFolder),
                Map.of("SSH_AUTH_SOCK", link.resolve("agent/socket-folder/agent.2").toString()));

        assertThatThrownBy(() -> linkedRules.verify(mount(folder.resolve("agent"), "/opt/agent")))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("is or contains");
    }

    @Test
    void refusesAPathThatIsNotAFolder() throws IOException {
        Path file = Files.writeString(home.resolve("projects/notes.txt"), "notes");

        assertThatThrownBy(() -> rules.verify(mount(file, "/opt/notes")))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("is not a folder");
    }

    @Test
    void refusesAContainerFolderOfTheWorker() {
        for (String refused : List.of("/claude", "/workspace/issue-1", "/tmp", "/", "opt/tools")) {
            assertThatThrownBy(() -> rules.verify(mount(home.resolve("projects/tools"), refused)))
                    .isInstanceOf(ConfigurationException.class)
                    .hasMessageContaining("The container folder " + refused);
        }
    }

    private static ReadOnlyMount mount(Path hostFolder, String containerFolder) {
        return new ReadOnlyMount(hostFolder, containerFolder);
    }

    private static Path createFolder(Path path) {
        try {
            return Files.createDirectories(path);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
