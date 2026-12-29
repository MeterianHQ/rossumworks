package com.meterian.factory.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.container.AllowedHost;
import com.meterian.factory.container.ContainerSettings;
import com.meterian.factory.container.ReadOnlyMount;
import com.meterian.factory.state.FeatureTarget;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContainerConfigurationTest {

    @TempDir
    Path folder;

    private Path home;
    private Path tools;

    @BeforeEach
    void createFolders() throws IOException {
        home = Files.createDirectories(folder.resolve("home"));
        tools = Files.createDirectories(folder.resolve("opt/tools"));
    }

    @Test
    void acceptsTheModeContainerWithAllItsKeys() throws Exception {
        FactoryConfiguration configuration = load("""
                isolation:
                  mode: container
                  image: my-project-factory:1
                  memory: 8g
                  allowed-hosts: [repo.maven.apache.org]
                  read-only-mounts:
                    - { host: %s, container: /opt/tools }
                """.formatted(tools));

        assertThat(configuration.isolationMode()).isEqualTo(IsolationMode.CONTAINER);
        assertThat(configuration.containerSettings()).contains(new ContainerSettings("my-project-factory:1", "8g",
                List.of(new ReadOnlyMount(tools, "/opt/tools")), List.of(new AllowedHost("repo.maven.apache.org"))));
    }

    /** The kernel writes the clean path in its mount table, so the check at start compares the clean path. */
    @Test
    void theContainerFolderOfAMountHasItsCleanForm() throws Exception {
        FactoryConfiguration configuration = load("""
                isolation:
                  mode: container
                  image: my-project-factory:1
                  read-only-mounts:
                    - { host: %s/, container: /opt/tools/ }
                    - { host: %s, container: /opt//x/../more-tools }
                """.formatted(tools, tools));

        assertThat(configuration.containerSettings().orElseThrow().readOnlyMounts())
                .extracting(ReadOnlyMount::containerFolder)
                .containsExactly("/opt/tools", "/opt/more-tools");
    }

    /** A feature factory has its own work folder and gatekeeper, next to the work folder of worker.yaml. */
    @Test
    void aFeatureFactoryRefusesAMountOfItsOwnWorkFolder() throws Exception {
        Path featureWorkFolder = Files.createDirectories(folder.resolve("work-feature-5"));
        FactoryConfiguration configuration = load("""
                isolation:
                  mode: container
                  image: my-project-factory:1
                  read-only-mounts:
                    - { host: %s, container: /opt/feature }
                """.formatted(featureWorkFolder));
        ConfigurationLoader.verifyReadOnlyMounts(configuration, home, Map.of());

        FactoryConfiguration feature = configuration.forFeature(new FeatureTarget(5, "feature/five"));

        assertThatThrownBy(() -> ConfigurationLoader.verifyReadOnlyMounts(feature, home, Map.of()))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("is or contains");
    }

    @Test
    void theModeContainerHasDefaultsForTheMemoryTheHostsAndTheMounts() throws Exception {
        FactoryConfiguration configuration = load("""
                isolation:
                  mode: container
                  image: my-project-factory:1
                """);

        assertThat(configuration.containerSettings())
                .contains(new ContainerSettings("my-project-factory:1", "6g", List.of(), List.of()));
    }

    @Test
    void theModeSameUserHasNoContainerSettings() throws Exception {
        FactoryConfiguration configuration = load("""
                isolation:
                  mode: same-user
                """);

        assertThat(configuration.isolationMode()).isEqualTo(IsolationMode.SAME_USER);
        assertThat(configuration.containerSettings()).isEmpty();
    }

    @Test
    void theModeContainerNeedsAnImage() {
        assertThatThrownBy(() -> load("""
                isolation:
                  mode: container
                """))
                .isInstanceOf(ConfigurationException.class)
                .hasMessage("Configuration key isolation.image is missing.");
    }

    @Test
    void theModeSameUserRefusesTheKeysOfTheContainers() {
        assertThatThrownBy(() -> load("""
                isolation:
                  image: my-project-factory:1
                  memory: 8g
                """))
                .isInstanceOf(ConfigurationException.class)
                .hasMessage("The isolation.mode same-user does not use the keys isolation.image, isolation.memory."
                        + " Remove them, or set isolation.mode to container.");
    }

    @Test
    void theModeContainerRefusesAnUnknownKey() {
        assertThatThrownBy(() -> load("""
                isolation:
                  mode: container
                  image: my-project-factory:1
                  allowed-host: [repo.maven.apache.org]
                """))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageStartingWith("Unknown keys isolation.allowed-host.");
    }

    @Test
    void refusesAMemoryWithoutAUnit() {
        assertThatThrownBy(() -> load("""
                isolation:
                  mode: container
                  image: my-project-factory:1
                  memory: "6000"
                """))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("isolation.memory must be a number with the unit k, m, or g");
    }

    @Test
    void refusesAnAllowedHostThatIsAnAddress() {
        assertThatThrownBy(() -> load("""
                isolation:
                  mode: container
                  image: my-project-factory:1
                  allowed-hosts: [172.17.0.1]
                """))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("isolation.allowed-hosts")
                .hasMessageContaining("is an IP address");
    }

    @Test
    void refusesAMountOfTheWorkFolder() {
        assertThatThrownBy(() -> load("""
                isolation:
                  mode: container
                  image: my-project-factory:1
                  read-only-mounts:
                    - { host: %s, container: /opt/work }
                """.formatted(folder.resolve("work"))))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("isolation.read-only-mounts");
    }

    @Test
    void theReportShowsEachKeyOfTheContainers() throws Exception {
        Path file = write("""
                isolation:
                  mode: container
                  image: my-project-factory:1
                  read-only-mounts:
                    - { host: %s, container: /opt/tools }
                """.formatted(tools));
        FactoryConfiguration configuration = ConfigurationLoader.load(file, home, Map.of());
        Set<String> keysFromFile = ConfigurationLoader.listKeyPaths(file);

        assertThat(ConfigurationReport.describe(configuration, keysFromFile)).contains(
                "  isolation.mode: container (worker.yaml)",
                "  isolation.image: my-project-factory:1 (worker.yaml)",
                "  isolation.memory: 6g (default)",
                "  isolation.allowed-hosts: none (default)",
                "  isolation.read-only-mounts: " + tools + " at /opt/tools (worker.yaml)");
    }

    private FactoryConfiguration load(String isolation) throws ConfigurationException, IOException {
        return ConfigurationLoader.load(write(isolation), home, Map.of());
    }

    private Path write(String isolation) throws IOException {
        Files.createDirectories(folder.resolve("work"));
        String requiredKeys = """
                repository: octocat/hello-world
                work-directory: %s
                gatekeeper-directory: %s
                """.formatted(folder.resolve("work"), folder.resolve("gatekeeper.git"));
        Path file = folder.resolve("worker.yaml");
        Files.writeString(file, requiredKeys + isolation);
        return file;
    }
}
