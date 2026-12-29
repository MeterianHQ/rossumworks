package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.usage.UsageProbe;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs the checks at start in a real Docker, on the network interfaces of this machine. */
class ContainerStartDockerTest {

    private static RealDocker docker;

    @TempDir
    Path directory;

    private final RepositoryName repository = new RepositoryName("Tests", UUID.randomUUID().toString());
    private final ContainerNames names = new ContainerNames(repository);
    private Path workFolder;

    @BeforeAll
    static void findDocker() {
        docker = RealDocker.requireOrSkip();
    }

    @BeforeEach
    void createWorkFolder() throws IOException {
        workFolder = Files.createDirectory(directory.resolve("work")).toAbsolutePath();
    }

    @AfterEach
    void removeEverything() {
        docker.run("container", "rm", "--force", names.nameProxyContainer(workFolder));
        docker.run("network", "rm", "--force", names.nameStartNetwork(workFolder));
        docker.run("volume", "rm", "--force", names.nameClaudeVolume());
    }

    /** The check proves that this Docker applies the gateway mode isolated: the bridge has no IPv4 address. */
    @Test
    void aReadyImagePassesTheChecksAndThisDockerAppliesTheGatewayMode() {
        String image = docker.buildImage("normal-user");

        createEnvironment(image, List.of()).start();

        assertThat(docker.run("container", "inspect", "--format", "{{json .NetworkSettings.Networks}}",
                names.nameProxyContainer(workFolder))).contains(names.nameStartNetwork(workFolder));
    }

    @Test
    void anImageThatRunsAsRootWithoutClaudeIsRefused() {
        String image = docker.buildImage("root-user");

        assertThatThrownBy(() -> createEnvironment(image, List.of()).start())
                .hasMessageContaining("these programs: claude.")
                .hasMessageContaining("It runs as root.")
                .hasMessageContaining("It has no folder /claude.");
    }

    @Test
    void aWorkspaceOfAThirdUserIsRefused() {
        String image = docker.buildImage("other-user-workspace");

        assertThatThrownBy(() -> createEnvironment(image, List.of()).start())
                .hasMessageContaining("The folder /workspace belongs to a user");
    }

    @Test
    void aWorkspaceOfRootIsAccepted() {
        String image = docker.buildImage("root-workspace");

        createEnvironment(image, List.of()).start();
    }

    /** The mount table of the container proves that Docker made the mount read-only. */
    @Test
    void thisDockerAcceptsARecursiveReadOnlyMount() throws IOException {
        String image = docker.buildImage("normal-user");
        Path tools = Files.createDirectory(directory.resolve("tools"));

        createEnvironment(image, List.of(new ReadOnlyMount(tools, "/opt/tools"))).start();
    }

    /** The fake claude gets no stream in this container, as a claude without login gives no usage. */
    @Test
    void theUsageSessionRunsInAContainerThatGoesAway() {
        String image = docker.buildImage("normal-user");
        UsageSessionContainer usageSession = createEnvironment(image, List.of()).start();

        UsageProbe probe = new UsageProbe(usageSession, Clock.systemUTC(), Duration.ofSeconds(60));

        Optional<List<UsageWindow>> windows = probe.readUsageWindowsOfAWorkingSession();

        assertThat(windows).isEmpty();
        assertThat(docker.run("container", "ls", "--all", "--quiet", "--filter",
                "name=" + names.nameUsageContainer(workFolder))).isEmpty();
    }

    private ContainerEnvironment createEnvironment(String image, List<ReadOnlyMount> mounts) {
        ContainerSettings settings = new ContainerSettings(image, "256m", mounts, List.of());
        return new ContainerEnvironment(docker.command(), repository, workFolder, directory.resolve("clone"),
                settings, issueNumber -> false);
    }
}
