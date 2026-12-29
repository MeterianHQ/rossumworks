package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.configuration.RepositoryName;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks the checks at start with a fake docker and fake network interfaces. */
class ContainerStartTest {

    private static final RepositoryName REPOSITORY = new RepositoryName("octocat", "hello");
    private static final String NETWORK_ID = "0123456789abcdef0123456789abcdef";
    private static final String BRIDGE = "br-0123456789ab";
    private static final String READY_IMAGE = "user 1000\n";
    private static final String CLAUDE = "claude";
    private static final ContainerSettings SETTINGS =
            new ContainerSettings("factory-maven:1", "6g", List.of(), List.of());

    @TempDir
    Path directory;

    private FakeDocker docker;
    private Path workFolder;
    private String startNetwork;
    private Optional<List<InetAddress>> bridgeAddresses;

    @BeforeEach
    void createFakeDocker() throws IOException {
        docker = new FakeDocker(Files.createDirectory(directory.resolve("docker-folder")));
        docker.answer("version --format", "28.1.1\n");
        docker.answer("image inspect", "sha256:1\n");
        docker.answer("container run", READY_IMAGE);
        docker.answer("network inspect", NETWORK_ID + "\n");
        workFolder = Files.createDirectory(directory.resolve("work"));
        startNetwork = new ContainerNames(REPOSITORY).nameStartNetwork(workFolder.toAbsolutePath());
        bridgeAddresses = Optional.of(List.of(InetAddress.getByName("fe80::1")));
    }

    @Test
    void aReadyImageStartsTheProxyInTheStartNetwork() throws Exception {
        UsageSessionContainer usageSession = createEnvironment(SETTINGS, "Linux").start(CLAUDE);

        assertThat(docker.commands())
                .contains("network create --internal --ipv6=false --opt "
                        + ContainerCreator.GATEWAY_MODE_OPTION + " --label rossumworks.work-folder="
                        + workFolder.toAbsolutePath() + " " + startNetwork)
                .anyMatch(command -> command.startsWith("network connect")
                        && command.contains(" " + startNetwork + " "));
        assertThat(usageSession.describeLoginCommand("factory-maven:1"))
                .startsWith("'docker' 'run' '-it' '--rm' '--pull' 'never' '--network' '" + startNetwork + "'")
                .endsWith("'--entrypoint' 'claude' 'factory-maven:1'");
    }

    @Test
    void anotherSystemThanLinuxStopsTheStart() {
        assertThatThrownBy(() -> createEnvironment(SETTINGS, "Mac OS X").start(CLAUDE))
                .isInstanceOf(DockerException.class)
                .hasMessageContaining("only on Linux")
                .hasMessageContaining("Mac OS X");
    }

    @Test
    void aDockerThatDoesNotAnswerStopsTheStart() throws Exception {
        docker.fail("version --format", "Cannot connect to the Docker daemon");

        assertThatThrownBy(() -> createEnvironment(SETTINGS, "Linux").start(CLAUDE))
                .hasMessageContaining("Docker does not answer");
    }

    @Test
    void theMessageNamesEachRequirementThatTheImageDoesNotMeet() throws Exception {
        docker.answer("container run", "missing tmux\nmissing /bin/chmod\nuser 0\nclaude-folder other-owner\n"
                + "workspace other-owner\n");

        assertThatThrownBy(() -> createEnvironment(SETTINGS, "Linux").start(CLAUDE))
                .hasMessageContaining("The image factory-maven:1 is not ready")
                .hasMessageContaining("these programs: tmux, /bin/chmod.")
                .hasMessageContaining("It runs as root.")
                .hasMessageContaining("does not own the folder /claude")
                .hasMessageContaining("The folder /workspace belongs to a user");
    }

    @Test
    void theCheckOfTheImageAsksForTheProgramsOfTheTransfers() throws Exception {
        createEnvironment(SETTINGS, "Linux").start(CLAUDE);

        assertThat(docker.commands()).anyMatch(command -> command.endsWith(
                "mktemp find grep head tail dirname cp cat rm mv chmod mkdir /bin/mkdir /bin/chmod"));
    }

    /** The sessions in the containers run claude.command, so the checks and the login use it too. */
    @Test
    void theChecksAndTheLoginUseTheCommandOfClaudeOfTheConfiguration() throws Exception {
        UsageSessionContainer usageSession = createEnvironment(SETTINGS, "Linux").start("/opt/claude/bin/claude");
        usageSession.findMissingLogin();

        assertThat(docker.commands())
                .anyMatch(command -> command.startsWith(" factory /opt/claude/bin/claude bash sh git tmux"))
                .anyMatch(command -> command.startsWith("container run --rm --name ")
                        && command.endsWith("--entrypoint /opt/claude/bin/claude sha256:1 auth status"));
        assertThat(usageSession.describeLoginCommand("factory-maven:1"))
                .endsWith("'--entrypoint' '/opt/claude/bin/claude' 'factory-maven:1'");
    }

    @Test
    void anAnswerOfClaudeWithoutALoginIsAMissingLogin() throws Exception {
        UsageSessionContainer usageSession = createEnvironment(SETTINGS, "Linux").start(CLAUDE);
        docker.answer("container run", "{\"loggedIn\": false}\n");

        assertThat(usageSession.findMissingLogin()).contains("{\"loggedIn\": false}");
    }

    @Test
    void aFailedLoginStatusIsAMissingLoginWithItsReason() throws Exception {
        UsageSessionContainer usageSession = createEnvironment(SETTINGS, "Linux").start(CLAUDE);
        docker.fail("container run", "Not logged in");

        assertThat(usageSession.findMissingLogin()).hasValueSatisfying(
                reason -> assertThat(reason).contains("Not logged in"));
    }

    /** Without a login, claude writes its answer on the standard output and ends with the exit code 1. */
    @Test
    void aFailedLoginStatusGivesTheAnswerOfClaude() throws Exception {
        UsageSessionContainer usageSession = createEnvironment(SETTINGS, "Linux").start(CLAUDE);
        docker.answer("container run", "{\n  \"loggedIn\": false,\n  \"authMethod\": \"none\"\n}\n");
        docker.fail("container run", "");

        assertThat(usageSession.findMissingLogin()).contains("The command docker container run failed: "
                + "` { \"loggedIn\": false, \"authMethod\": \"none\" } `");
    }

    @Test
    void anAnswerOfClaudeWithALoginIsNoMissingLogin() throws Exception {
        UsageSessionContainer usageSession = createEnvironment(SETTINGS, "Linux").start(CLAUDE);
        docker.answer("container run", "{\"loggedIn\": true, \"authMethod\": \"claude.ai\"}\n");

        assertThat(usageSession.findMissingLogin()).isEmpty();
    }

    /** The container of the login belongs to the owner, so the worker only names it. */
    @Test
    void aContainerInTheStartNetworkStopsTheStartWithItsName() throws Exception {
        docker.fail("network rm", "network has active endpoints");
        docker.answer("network inspect", "modest_hodgkin\n\n");

        assertThatThrownBy(() -> createEnvironment(SETTINGS, "Linux").start(CLAUDE))
                .isInstanceOf(DockerException.class)
                .hasMessage("The worker cannot replace the start network " + startNetwork + ", because a container is"
                        + " still in it: modest_hodgkin. When it is the container of the login of claude, close claude"
                        + " in it. Then start the worker again.");
        assertThat(docker.commands()).noneMatch(command -> command.contains("modest_hodgkin"));
    }

    /** The proxy leaves the network before the worker reads the names, so the message cannot name the proxy. */
    @Test
    void theProxyLeavesTheStartNetworkBeforeTheWorkerReadsItsContainers() throws Exception {
        String proxy = new ContainerNames(REPOSITORY).nameProxyContainer(workFolder.toAbsolutePath());
        docker.answer("container ls", String.join("\t", proxy, workFolder.toAbsolutePath().toString(), "", "running",
                "bridge," + startNetwork) + "\n");
        docker.fail("network rm", "network has active endpoints");
        docker.answer("network inspect", "modest_hodgkin\n");

        assertThatThrownBy(() -> createEnvironment(SETTINGS, "Linux").start(CLAUDE))
                .hasMessageContaining("modest_hodgkin");

        assertThat(docker.commands().stream().filter(command -> command.startsWith("network ")))
                .satisfiesExactly(
                        command -> assertThat(command)
                                .isEqualTo("network disconnect --force " + startNetwork + " " + proxy),
                        command -> assertThat(command).isEqualTo("network rm --force " + startNetwork),
                        command -> assertThat(command).startsWith("network inspect ").contains(".Containers"));
    }

    @Test
    void aStartNetworkWithoutContainersKeepsTheMessageOfDocker() throws Exception {
        docker.fail("network rm", "permission denied");
        docker.answer("network inspect", "\n");

        assertThatThrownBy(() -> createEnvironment(SETTINGS, "Linux").start(CLAUDE))
                .hasMessage("The command docker network rm failed: ` permission denied `");
    }

    @Test
    void aStartNetworkThatTheWorkerCannotReadKeepsTheFirstMessageOfDocker() throws Exception {
        docker.fail("network rm", "permission denied");
        docker.fail("network inspect", "the inspection failed");

        assertThatThrownBy(() -> createEnvironment(SETTINGS, "Linux").start(CLAUDE))
                .hasMessage("The command docker network rm failed: ` permission denied `");
    }

    /** An old Docker accepts the gateway mode isolated, and the bridge keeps its IPv4 address. */
    @Test
    void aBridgeWithAnIpv4AddressStopsTheStart() throws Exception {
        bridgeAddresses = Optional.of(List.of(InetAddress.getByName("172.18.0.1")));

        assertThatThrownBy(() -> createEnvironment(SETTINGS, "Linux").start(CLAUDE))
                .hasMessageContaining(BRIDGE)
                .hasMessageContaining("172.18.0.1")
                .hasMessageContaining("Update Docker to version 28 or later");
    }

    @Test
    void aMissingBridgeStopsTheStart() {
        bridgeAddresses = Optional.empty();

        assertThatThrownBy(() -> createEnvironment(SETTINGS, "Linux").start(CLAUDE))
                .hasMessageContaining("cannot find the bridge " + BRIDGE)
                .hasMessageContaining("not Docker Desktop");
    }

    /** Without recursive read-only mounts, the mount below the folder stays writable. */
    @Test
    void aWritableMountBelowAReadOnlyMountStopsTheStart() throws Exception {
        docker.answer("container run", READY_IMAGE
                + "641 609 259:2 /opt/tools /opt/tools ro,relatime - ext4 /dev/nvme0n1p2 rw\n"
                + "642 641 0:60 / /opt/tools/cache rw,nosuid,nodev - tmpfs tmpfs rw\n");
        ContainerSettings settings = new ContainerSettings("factory-maven:1", "6g",
                List.of(new ReadOnlyMount(Path.of("/opt/tools"), "/opt/tools")), List.of());

        assertThatThrownBy(() -> createEnvironment(settings, "Linux").start(CLAUDE))
                .hasMessageContaining("/opt/tools/cache")
                .hasMessageContaining("Docker 25 or later and Linux 5.12 or later");
    }

    @Test
    void aReadOnlyMountWithoutWritableMountsBelowItIsAccepted() throws Exception {
        docker.answer("container run", READY_IMAGE
                + "641 609 259:2 /opt/tools /opt/tools ro,relatime - ext4 /dev/nvme0n1p2 rw\n");
        ContainerSettings settings = new ContainerSettings("factory-maven:1", "6g",
                List.of(new ReadOnlyMount(Path.of("/opt/tools"), "/opt/tools")), List.of());

        createEnvironment(settings, "Linux").start(CLAUDE);

        assertThat(docker.commands()).anyMatch(command -> command.contains("bind-recursive=readonly")
                && command.endsWith("/proc/self/mountinfo"));
    }

    private ContainerEnvironment createEnvironment(ContainerSettings settings, String systemName) {
        HostInterfaces hostInterfaces = name -> name.equals(BRIDGE) ? bridgeAddresses : Optional.empty();
        return new ContainerEnvironment(docker.command(), REPOSITORY, workFolder,
                directory.resolve("clone"), settings, issueNumber -> false, hostInterfaces, systemName);
    }
}
