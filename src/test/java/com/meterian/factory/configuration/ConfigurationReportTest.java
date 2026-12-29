package com.meterian.factory.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.git.CommitIdentity;
import com.meterian.factory.git.CommitSigning;
import com.meterian.factory.git.SigningFormat;
import com.meterian.factory.setup.DefaultConfiguration;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.web.login.PasswordHash;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ConfigurationReportTest {

    private static final RepositoryName REPOSITORY = new RepositoryName("octocat", "hello-world");
    private static final FactoryConfiguration DEFAULTS =
            DefaultConfiguration.forRepository(REPOSITORY, Path.of("/home/user"));

    @Test
    void marksEachValueOfTheDefaultModeAsDefault() {
        List<String> lines = ConfigurationReport.describe(DEFAULTS, Set.of());

        assertThat(lines.getFirst()).isEqualTo("The configuration of the worker:");
        assertThat(lines).contains("  repository: octocat/hello-world (origin remote)",
                "  work-directory: /home/user/.rossumworks/octocat-hello-world (default)",
                "  claude.provider: subscription (default)",
                "  limits.parallel-issues: 2 (default)",
                "  limits.poll-interval: 60s (default)",
                "  build.environment: none (default)",
                "  web: 127.0.0.1, a free port, no password (default)");
        assertThat(lines.subList(2, lines.size())).allMatch(line -> line.endsWith("(default)"));
    }

    @Test
    void marksTheValuesOfTheFile() {
        List<String> lines = ConfigurationReport.describe(DEFAULTS,
                Set.of("repository", "limits", "limits.parallel-issues"));

        assertThat(lines).contains("  repository: octocat/hello-world (worker.yaml)",
                "  limits.parallel-issues: 2 (worker.yaml)",
                "  limits.poll-interval: 60s (default)");
    }

    @Test
    void neverShowsASecret() {
        PasswordHash hash = PasswordHash.create("a long password for the test".toCharArray(), 100_000);
        FactoryConfiguration configuration = new FactoryConfiguration(REPOSITORY, DEFAULTS.workDirectory(),
                DEFAULTS.gatekeeperDirectory(), DEFAULTS.liveDirectory(), DEFAULTS.limits(),
                Map.of("JAVA_HOME", "/secret/path"), DEFAULTS.isolationMode(), DEFAULTS.claude(),
                Optional.of(new WebSettings("127.0.0.1", 8090, Optional.of(hash))), DEFAULTS.terminalCommand(),
                DEFAULTS.onlyAssignedIssues());

        String text = String.join("\n", ConfigurationReport.describe(configuration, Set.of("web", "web.password-hash", "build", "build.environment")));

        assertThat(text).contains("  web: 127.0.0.1, port 8090, password (worker.yaml)")
                .contains("  build.environment: JAVA_HOME (worker.yaml)")
                .doesNotContain(hash.format())
                .doesNotContain("/secret/path");
    }

    @Test
    void tellsWhenThereIsNoPage() {
        assertThat(ConfigurationReport.describe(withoutWeb(DEFAULTS), Set.of())).contains("  web: no web page (default)");
    }

    @Test
    void showsTheKeyOnlyAssignedIssues() {
        assertThat(ConfigurationReport.describe(DEFAULTS, Set.of()))
                .contains("  only-assigned-issues: true (default)");
        assertThat(ConfigurationReport.describe(DEFAULTS, Set.of("only-assigned-issues")))
                .contains("  only-assigned-issues: true (worker.yaml)");
    }

    @Test
    void showsTheIdentityOfTheFactoryWithoutASignature() {
        assertThat(ConfigurationReport.describe(DEFAULTS, Set.of()))
                .contains("  commits: rossumworks <rossumworks@users.noreply.github.com>, not signed (default)");
    }

    @Test
    void showsTheIdentityAndTheSigningKeyOfTheFile() {
        FactoryConfiguration configuration = withCommitIdentity(DEFAULTS, new CommitIdentity("Ada Lovelace",
                "ada@example.com", Optional.of(new CommitSigning(SigningFormat.SSH, "/home/ada/.ssh/id_ed25519.pub"))));

        assertThat(ConfigurationReport.describe(configuration, Set.of("commits")))
                .contains("  commits: Ada Lovelace <ada@example.com>, signed with the ssh key "
                        + "/home/ada/.ssh/id_ed25519.pub (worker.yaml)");
    }

    @Test
    void showsTheSigningProgramOfTheFile() {
        FactoryConfiguration configuration = withCommitIdentity(DEFAULTS, new CommitIdentity("Ada Lovelace",
                "ada@example.com", Optional.of(new CommitSigning(SigningFormat.SSH, "/home/ada/.ssh/id_ed25519.pub",
                        Optional.of("/opt/1Password/op-ssh-sign")))));

        assertThat(ConfigurationReport.describe(configuration, Set.of("commits")))
                .contains("  commits: Ada Lovelace <ada@example.com>, signed with the ssh key "
                        + "/home/ada/.ssh/id_ed25519.pub and the program /opt/1Password/op-ssh-sign (worker.yaml)");
    }

    @Test
    void showsTheFeatureAndTheSourceOfTheChangedValues() {
        FactoryConfiguration configuration = DEFAULTS.forFeature(new FeatureTarget(170, "feature/isolation"));

        List<String> lines = ConfigurationReport.describe(configuration,
                Set.of("work-directory", "gatekeeper-directory", "live-directory", "web"));

        String workDirectory = "/home/user/.rossumworks/octocat-hello-world-feature-170";
        assertThat(lines).contains("  feature: #170 (--feature)",
                "  feature-branch: feature/isolation (--feature-branch)",
                "  work-directory: " + workDirectory + " (--feature)",
                "  gatekeeper-directory: " + workDirectory + "/gatekeeper.git (--feature)",
                "  live-directory: " + workDirectory + "/live (--feature)",
                "  web: 127.0.0.1, a free port, no password (--feature)");
    }

    @Test
    void aFeatureDoesNotChangeAMissingWebPage() {
        FactoryConfiguration configuration = withoutWeb(DEFAULTS)
                .forFeature(new FeatureTarget(170, "feature/isolation"));

        assertThat(ConfigurationReport.describe(configuration, Set.of())).contains("  web: no web page (default)");
    }

    private static FactoryConfiguration withoutWeb(FactoryConfiguration configuration) {
        return new FactoryConfiguration(configuration.repository(), configuration.workDirectory(),
                configuration.gatekeeperDirectory(), configuration.liveDirectory(), configuration.limits(),
                configuration.buildEnvironment(), configuration.isolationMode(), configuration.claude(),
                Optional.empty(), configuration.terminalCommand(), configuration.onlyAssignedIssues());
    }

    @Test
    void showsNoFeatureWithoutAFeature() {
        assertThat(ConfigurationReport.describe(DEFAULTS, Set.of())).noneMatch(line -> line.contains("feature"));
    }

    private static FactoryConfiguration withCommitIdentity(FactoryConfiguration configuration,
                                                           CommitIdentity identity) {
        return new FactoryConfiguration(configuration.repository(), configuration.workDirectory(),
                configuration.gatekeeperDirectory(), configuration.liveDirectory(), configuration.limits(),
                configuration.buildEnvironment(), configuration.isolationMode(), configuration.claude(),
                configuration.web(), configuration.terminalCommand(), configuration.onlyAssignedIssues(),
                configuration.feature(), identity);
    }
}
