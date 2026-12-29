package com.meterian.factory;

import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.configuration.ConfigurationLoader;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.container.ContainerEnvironment;
import com.meterian.factory.container.ContainerSettings;
import com.meterian.factory.container.FakeContainerEnvironments;
import com.meterian.factory.container.FakeDocker;
import com.meterian.factory.provider.ApiKeyProvider;
import com.meterian.factory.provider.SubscriptionProvider;
import com.meterian.factory.testing.TemporaryRepository;
import com.meterian.factory.usage.UsageTracker;
import com.meterian.factory.workflow.WorkspaceLayout;
import com.meterian.factory.workflow.WorktreeModes;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IsolationStartTest {

    private static final String RULE = "* -text -eol -working-tree-encoding -filter -ident";
    private static final String LOGGED_IN = "{\"loggedIn\": true, \"authMethod\": \"claude.ai\"}\n";
    private static final String INIT_WITHOUT_API_KEY =
            "{\"type\":\"system\",\"subtype\":\"init\",\"apiKeySource\":\"none\"}";
    private static final String USAGE_STREAM = INIT_WITHOUT_API_KEY + "\n"
            + "{\"type\":\"rate_limit_event\",\"rate_limit_info\":{\"unifiedWindows\":{\"seven_day\":"
            + "{\"utilization\":0.48,\"resetsAt\":1793815200,\"status\":\"allowed\"}}}}\n"
            + "{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":false,\"result\":\"OK\"}\n";

    @TempDir
    Path directory;

    private Path workFolder;
    private Path clone;

    @BeforeEach
    void createClone() throws Exception {
        workFolder = Files.createDirectory(directory.resolve("work"));
        clone = TemporaryRepository.createClone(TemporaryRepository.createBare(directory.resolve("origin.git")),
                workFolder.resolve("repository"));
    }

    @Test
    void aWorktreeOfTheOtherModeStopsTheStartWithItsIssue() throws Exception {
        Path worktree = new WorkspaceLayout(workFolder).worktree(7);
        run(clone, "worktree", "add", "-q", "-b", WorkspaceLayout.branch(7), worktree.toString());
        WorktreeModes.write(worktree, IsolationMode.CONTAINER);

        assertThatThrownBy(() -> IsolationStart.verifyWorktreesOfTheMode(load("same-user")))
                .isInstanceOf(StartupException.class)
                .hasMessageContaining("#7")
                .hasMessageContaining("another isolation mode than same-user")
                .hasMessageContaining("git worktree remove");
        IsolationStart.verifyWorktreesOfTheMode(load("container"));
    }

    @Test
    void theModeContainerTurnsOffTheAttributesAndTheModeSameUserRestoresThem() throws Exception {
        Path attributes = clone.resolve(".git/info/attributes");

        IsolationStart.prepareWorktreeAttributes(load("container"));
        String withContainers = Files.readString(attributes);
        IsolationStart.prepareWorktreeAttributes(load("same-user"));

        assertThat(withContainers).contains(RULE);
        assertThat(Files.readString(attributes)).doesNotContain(RULE);
    }

    @Test
    void theApiKeyGoesIntoTheVolumeOfClaudeWithoutACheckOfTheLogin() throws Exception {
        FakeDocker docker = createReadyDocker("");
        UsageTracker usage = new UsageTracker(0.90, Clock.systemUTC());

        IsolationStart.startContainers(createContainers(docker), loadForContainers("anthropic-api-key"),
                new ApiKeyProvider(ContainerEnvironment.API_KEY_SETTINGS_FILE, BigDecimal.TEN),
                Map.of("ANTHROPIC_API_KEY", " sk-ant-test \n"), usage);

        assertThat(docker.commands())
                .contains(" factory /claude/credentials/api-key-helper.sh 700",
                        " factory /claude/credentials/api-key-settings.json 600")
                .doesNotContain(" factory /claude/credentials")
                .noneMatch(command -> command.endsWith("auth status"));
    }

    @Test
    void theSubscriptionWithALoginDeletesTheKeyFilesAndRecordsTheUsage() throws Exception {
        FakeDocker docker = createReadyDocker(LOGGED_IN + USAGE_STREAM);
        UsageTracker usage = new UsageTracker(0.90, Clock.systemUTC());

        IsolationStart.startContainers(createContainers(docker), loadForContainers("subscription"),
                new SubscriptionProvider(), Map.of(), usage);

        assertThat(docker.commands()).contains(" factory /claude/credentials")
                .noneMatch(command -> command.contains("api-key-helper.sh"))
                .anyMatch(command -> command.endsWith("auth status"));
        assertThat(usage.windows()).extracting(UsageWindow::name).containsExactly("seven_day");
    }

    @Test
    void theSubscriptionWithoutALoginStopsTheStartWithTheLoginCommand() throws Exception {
        FakeDocker docker = createReadyDocker("{\"loggedIn\": false}\n");

        assertThatThrownBy(() -> IsolationStart.startContainers(createContainers(docker),
                loadForContainers("subscription"), new SubscriptionProvider(), Map.of(),
                new UsageTracker(0.90, Clock.systemUTC())))
                .isInstanceOf(StartupException.class)
                .hasMessageContaining("has no login")
                .hasMessageContaining("{\"loggedIn\": false}")
                .hasMessageContaining("'docker' 'run' '-it' '--rm'")
                .hasMessageContaining("'--entrypoint' 'claude' 'factory-maven:1'");
    }

    /** At the usage limit, the login is valid and the session fails: the worker starts, as in the mode same-user. */
    @Test
    void aFailedUsageSessionWithALoginDoesNotStopTheStart() throws Exception {
        FakeDocker docker = createReadyDocker(LOGGED_IN + INIT_WITHOUT_API_KEY + "\n"
                + "{\"type\":\"result\",\"subtype\":\"error_during_execution\",\"is_error\":true}\n");
        UsageTracker usage = new UsageTracker(0.90, Clock.systemUTC());

        IsolationStart.startContainers(createContainers(docker), loadForContainers("subscription"),
                new SubscriptionProvider(), Map.of(), usage);

        assertThat(usage.windows()).isEmpty();
    }

    private FakeDocker createReadyDocker(String answerOfTheContainers) throws Exception {
        FakeDocker docker = new FakeDocker(Files.createDirectory(directory.resolve("docker")));
        docker.answer("version --format", "28.1.1\n");
        docker.answer("image inspect", "sha256:1\n");
        docker.answer("network inspect", "0123456789abcdef0123456789abcdef\n");
        docker.answer("container run", "user 1000\n" + answerOfTheContainers);
        return docker;
    }

    private ContainerEnvironment createContainers(FakeDocker docker) {
        return FakeContainerEnvironments.createOnLinux(docker, new RepositoryName("octocat", "hello-world"),
                workFolder, new ContainerSettings("factory-maven:1", "6g", List.of(), List.of()));
    }

    private FactoryConfiguration loadForContainers(String provider) throws Exception {
        Path file = directory.resolve("worker.yaml");
        Files.writeString(file, """
                repository: octocat/hello-world
                work-directory: %s
                gatekeeper-directory: /work/gatekeeper.git
                claude:
                  provider: %s
                limits:
                  daily-budget-usd: 10
                isolation:
                  mode: container
                  image: factory-maven:1
                """.formatted(workFolder, provider));
        return ConfigurationLoader.load(file);
    }

    private FactoryConfiguration load(String mode) throws Exception {
        Path file = directory.resolve("worker.yaml");
        String image = mode.equals("container") ? "\n  image: factory-maven:1" : "";
        Files.writeString(file, """
                repository: octocat/hello-world
                work-directory: %s
                gatekeeper-directory: /work/gatekeeper.git
                isolation:
                  mode: %s%s
                """.formatted(workFolder, mode, image));
        return ConfigurationLoader.load(file);
    }
}
