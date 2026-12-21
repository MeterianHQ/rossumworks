package com.meterian.factory.setup;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.configuration.ConfigurationException;
import com.meterian.factory.configuration.ConfigurationLoader;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.configuration.ProviderName;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.configuration.WebSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DefaultConfigurationTest {

    private static final RepositoryName REPOSITORY = new RepositoryName("octocat", "hello-world");

    @TempDir
    Path temporaryDirectory;

    @Test
    void usesTheDefaultWorkFolderOfTheRepository() {
        Path home = Path.of("/home/user");

        FactoryConfiguration configuration = DefaultConfiguration.forRepository(REPOSITORY, home);

        Path workFolder = Path.of("/home/user/.rossumworks/octocat-hello-world");
        assertThat(configuration.repository()).isEqualTo(REPOSITORY);
        assertThat(configuration.workDirectory()).isEqualTo(workFolder);
        assertThat(configuration.gatekeeperDirectory()).isEqualTo(workFolder.resolve("gatekeeper.git"));
        assertThat(configuration.liveDirectory()).isEqualTo(workFolder.resolve("live"));
    }

    @Test
    void servesThePageOnAFreePortWithoutPassword() {
        FactoryConfiguration configuration = DefaultConfiguration.forRepository(REPOSITORY, Path.of("/home/user"));

        assertThat(configuration.web())
                .contains(new WebSettings("127.0.0.1", WebSettings.FREE_PORT, Optional.empty()));
    }

    @Test
    void usesTheSubscription() {
        FactoryConfiguration configuration = DefaultConfiguration.forRepository(REPOSITORY, Path.of("/home/user"));

        assertThat(configuration.claude().provider()).isEqualTo(ProviderName.SUBSCRIPTION);
    }

    @Test
    void hasTheValuesOfAFileWithOnlyTheRequiredKeys() throws IOException, ConfigurationException {
        FactoryConfiguration defaults = DefaultConfiguration.forRepository(REPOSITORY, temporaryDirectory);
        Path file = Files.writeString(temporaryDirectory.resolve("worker.yaml"),
                "repository: octocat/hello-world\n"
                        + "work-directory: " + defaults.workDirectory() + "\n"
                        + "gatekeeper-directory: " + defaults.gatekeeperDirectory() + "\n");

        FactoryConfiguration loaded = ConfigurationLoader.load(file);

        assertThat(loaded).usingRecursiveComparison().ignoringFields("web").isEqualTo(defaults);
        assertThat(loaded.web()).isEmpty();
    }

    @Test
    void takesOnlyAssignedIssues() {
        FactoryConfiguration configuration = DefaultConfiguration.forRepository(REPOSITORY, Path.of("/home/user"));

        assertThat(configuration.onlyAssignedIssues()).isTrue();
    }
}
