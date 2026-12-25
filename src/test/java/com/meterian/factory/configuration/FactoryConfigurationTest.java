package com.meterian.factory.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.git.CommitIdentity;
import com.meterian.factory.git.CommitSigning;
import com.meterian.factory.git.SigningFormat;
import com.meterian.factory.setup.DefaultConfiguration;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.web.login.PasswordHash;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FactoryConfigurationTest {

    private static final FeatureTarget FEATURE = new FeatureTarget(170, "feature/isolation");
    private static final FactoryConfiguration DEFAULTS =
            DefaultConfiguration.forRepository(new RepositoryName("octocat", "hello-world"), Path.of("/home/user"));

    private static FactoryConfiguration withPage(Path workDirectory, Optional<WebSettings> web) {
        return new FactoryConfiguration(DEFAULTS.repository(), workDirectory, DEFAULTS.gatekeeperDirectory(),
                DEFAULTS.liveDirectory(), DEFAULTS.limits(), DEFAULTS.buildEnvironment(), DEFAULTS.isolationMode(),
                DEFAULTS.claude(), web, DEFAULTS.terminalCommand(), DEFAULTS.onlyAssignedIssues());
    }

    @Test
    void givesAFeatureItsOwnFoldersAndAFreePort() {
        PasswordHash hash = PasswordHash.create("a long password for the test".toCharArray(), 100_000);
        FactoryConfiguration configuration = withPage(DEFAULTS.workDirectory(),
                Optional.of(new WebSettings("127.0.0.1", 8090, Optional.of(hash))));

        FactoryConfiguration forFeature = configuration.forFeature(FEATURE);

        Path workDirectory = Path.of("/home/user/.rossumworks/octocat-hello-world-feature-170");
        assertThat(forFeature.feature()).contains(FEATURE);
        assertThat(forFeature.workDirectory()).isEqualTo(workDirectory);
        assertThat(forFeature.gatekeeperDirectory()).isEqualTo(workDirectory.resolve("gatekeeper.git"));
        assertThat(forFeature.liveDirectory()).isEqualTo(workDirectory.resolve("live"));
        assertThat(forFeature.web().orElseThrow().port()).isEqualTo(WebSettings.FREE_PORT);
        assertThat(forFeature.web().orElseThrow().passwordHash())
                .isEqualTo(configuration.web().orElseThrow().passwordHash());
        assertThat(forFeature.limits()).isEqualTo(configuration.limits());
    }

    @Test
    void aFeatureKeepsTheIdentityAndTheSigningKeyOfTheCommits() {
        CommitIdentity identity = new CommitIdentity("Ada Lovelace", "ada@example.com",
                Optional.of(new CommitSigning(SigningFormat.SSH, "/home/ada/.ssh/id_ed25519.pub")));
        FactoryConfiguration configuration = new FactoryConfiguration(DEFAULTS.repository(), DEFAULTS.workDirectory(),
                DEFAULTS.gatekeeperDirectory(), DEFAULTS.liveDirectory(), DEFAULTS.limits(),
                DEFAULTS.buildEnvironment(), DEFAULTS.isolationMode(), DEFAULTS.claude(), DEFAULTS.web(),
                DEFAULTS.terminalCommand(), DEFAULTS.onlyAssignedIssues(), Optional.empty(), identity);

        assertThat(configuration.forFeature(FEATURE).commitIdentity()).isEqualTo(identity);
    }

    @Test
    void aFeatureWithoutAPageStaysWithoutAPage() {
        FactoryConfiguration configuration = withPage(DEFAULTS.workDirectory(), Optional.empty());

        assertThat(configuration.forFeature(FEATURE).web()).isEmpty();
    }

    @Test
    void putsTheSuffixOnTheNormalFormOfTheWorkFolder() {
        FactoryConfiguration configuration = withPage(Path.of("work/."), Optional.empty());

        assertThat(configuration.forFeature(FEATURE).workDirectory())
                .isEqualTo(Path.of("work-feature-170").toAbsolutePath());
    }

    @Test
    void hasNoFeatureWithoutTheOptions() {
        assertThat(DEFAULTS.feature()).isEmpty();
    }
}
