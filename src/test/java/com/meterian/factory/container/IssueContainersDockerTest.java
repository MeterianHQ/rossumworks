package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meterian.factory.configuration.RepositoryName;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs the containers of the issues in a real Docker. */
class IssueContainersDockerTest {

    private static final long MEMORY_BYTES = 256L * 1024 * 1024;

    private static RealDocker docker;
    private static String image;

    @TempDir
    Path directory;

    private final RepositoryName repository = new RepositoryName("Tests", UUID.randomUUID().toString());
    private final String namePrefix = "rossumworks-tests-" + repository.name();
    private final String container = namePrefix + "-issue-7";
    private String proxy;
    private Path workFolder;
    private Path tools;
    private IssueContainers containers;

    @BeforeAll
    static void buildImage() {
        docker = RealDocker.requireOrSkip();
        image = docker.buildImage("normal-user");
    }

    @BeforeEach
    void createWorkFolder() throws IOException {
        workFolder = Files.createDirectory(directory.resolve("work"));
        proxy = new ContainerNames(repository).nameProxyContainer(workFolder);
        tools = Files.createDirectory(directory.resolve("tools,1"));
        Files.writeString(tools.resolve("tool.txt"), "tool");
        createWorktree(7);
        containers = createContainers(createSettings("256m"));
    }

    @AfterEach
    void removeEverything() throws IOException {
        Files.deleteIfExists(workFolder.resolve("issue-7"));
        Files.deleteIfExists(workFolder.resolve("issue-8"));
        containers.removeWithoutWorktree();
        docker.run("container", "rm", "--force", proxy);
        docker.run("volume", "rm", "--force", new ContainerNames(repository).nameClaudeVolume());
    }

    @Test
    void theContainerHasThePropertiesOfTheDesign() throws IOException {
        containers.prepare(7, false);

        JsonNode properties = inspect("container", container);
        JsonNode host = properties.get("HostConfig");
        assertThat(properties.at("/State/Running").asBoolean()).isTrue();
        assertThat(properties.at("/Config/Labels").get("rossumworks.work-folder").asText())
                .isEqualTo(workFolder.toString());
        assertThat(properties.get("Image").asText()).isEqualTo(image);
        assertThat(properties.get("Path").asText()).isEqualTo("sleep");
        assertThat(properties.get("Args")).extracting(JsonNode::asText).containsExactly("infinity");
        assertThat(host.get("Init").asBoolean()).isTrue();
        assertThat(host.get("CapDrop")).extracting(JsonNode::asText).containsExactly("ALL");
        assertThat(host.get("SecurityOpt")).extracting(JsonNode::asText).containsExactly("no-new-privileges");
        assertThat(host.get("Memory").asLong()).isEqualTo(MEMORY_BYTES);
        assertThat(host.get("PidsLimit").asLong()).isEqualTo(2048);
        assertThat(execute("id -un")).isEqualTo("factory");
    }

    @Test
    void theContainerIsOnlyInTheInternalNetworkOfItsIssue() throws IOException {
        containers.prepare(7, false);

        verifyOnlyTheIsolatedNetwork();
    }

    private void verifyOnlyTheIsolatedNetwork() throws IOException {
        JsonNode network = inspect("network", container);
        assertThat(inspect("container", container).at("/NetworkSettings/Networks").fieldNames())
                .toIterable().containsExactly(container);
        assertThat(network.get("Internal").asBoolean()).isTrue();
        assertThat(network.get("EnableIPv6").asBoolean()).isFalse();
        assertThat(network.get("Options").get("com.docker.network.bridge.gateway_mode_ipv4").asText())
                .isEqualTo("isolated");
        assertThat(execute("ip route")).doesNotContain("default");
    }

    @Test
    void theContainerHasOnlyTheVolumeOfClaudeAndTheReadOnlyFolders() throws IOException {
        containers.prepare(7, false);

        assertThat(inspect("container", container).get("Mounts"))
                .extracting(mount -> mount.get("Destination").asText()).containsExactlyInAnyOrder("/claude", "/tools");
        assertThat(execute("cat /tools/tool.txt")).isEqualTo("tool");
        assertThat(execute("grep ' /tools ' /proc/mounts")).containsPattern(" ro[, ]");
    }

    @Test
    void theContainersOfTwoIssuesShareTheVolumeOfClaude() throws IOException {
        createWorktree(8);
        containers.prepare(7, false);
        containers.prepare(8, false);

        execute("echo login > /claude/login.txt");

        assertThat(docker.run("container", "exec", namePrefix + "-issue-8", "cat", "/claude/login.txt"))
                .isEqualTo("login");
    }

    @Test
    void theNextPrepareEndsEachProcessAndKeepsTheFiles() {
        containers.prepare(7, false);
        execute("echo kept > /home/factory/file.txt; setsid sleep 1234 > /dev/null 2>&1 &");
        assertThat(execute("ps")).contains("sleep 1234");

        containers.prepare(7, false);

        assertThat(execute("ps")).doesNotContain("sleep 1234");
        assertThat(execute("cat /home/factory/file.txt")).isEqualTo("kept");
    }

    @Test
    void theNextPrepareStartsAStoppedContainer() {
        containers.prepare(7, false);
        docker.run("container", "kill", container);

        containers.prepare(7, false);

        assertThat(execute("echo runs")).isEqualTo("runs");
    }

    /** The new network must have the same limits, and the files of the agent must stay. */
    @Test
    void aContainerWithoutItsNetworkGetsANewIsolatedNetworkAndKeepsItsFiles() throws IOException {
        containers.prepare(7, false);
        execute("echo kept > /home/factory/file.txt");
        docker.run("container", "kill", container, proxy);
        docker.run("network", "rm", container);

        containers.prepare(7, false);

        assertThat(execute("cat /home/factory/file.txt")).isEqualTo("kept");
        verifyOnlyTheIsolatedNetwork();
    }

    /** A stop of the worker before the connection of the new network leaves such a network. */
    @Test
    void anotherNetworkWithTheSameNameIsAlsoReplaced() throws IOException {
        containers.prepare(7, false);
        execute("echo kept > /home/factory/file.txt");
        docker.run("container", "kill", container, proxy);
        docker.run("network", "rm", container);
        docker.run("network", "create", "--label", "rossumworks.work-folder=" + workFolder, container);

        containers.prepare(7, false);

        assertThat(execute("cat /home/factory/file.txt")).isEqualTo("kept");
        verifyOnlyTheIsolatedNetwork();
    }

    @Test
    void aNewMemoryLimitReplacesTheContainer() throws IOException {
        containers.prepare(7, false);
        String firstId = inspect("container", container).get("Id").asText();

        createContainers(createSettings("128m")).prepare(7, false);

        JsonNode properties = inspect("container", container);
        assertThat(properties.get("Id").asText()).isNotEqualTo(firstId);
        assertThat(properties.at("/HostConfig/Memory").asLong()).isEqualTo(MEMORY_BYTES / 2);
    }

    @Test
    void anImageThatRunsAsRootIsRefused() {
        ContainerSettings settings = new ContainerSettings(docker.buildImage("root-user"), "256m", List.of(),
                List.of());

        assertThatThrownBy(() -> createContainers(settings).prepare(7, false)).isInstanceOf(DockerException.class)
                .hasMessageContaining("runs as root");

        assertThat(listNames("container")).isEmpty();
    }

    @Test
    void removeDeletesTheContainerAndItsNetworkAndKeepsTheVolumeOfClaude() {
        containers.prepare(7, false);

        containers.remove(7);
        containers.remove(7);

        assertThat(listNames("container")).isEqualTo(proxy);
        assertThat(listNames("network")).isEmpty();
        assertThat(listNames("volume")).isEqualTo(new ContainerNames(repository).nameClaudeVolume());
    }

    @Test
    void onlyTheContainersWithoutAWorktreeGoAway() throws IOException {
        createWorktree(8);
        containers.prepare(7, false);
        containers.prepare(8, false);
        Files.delete(workFolder.resolve("issue-8"));

        containers.removeWithoutWorktree();

        assertThat(listNames("container").lines()).containsExactlyInAnyOrder(container, proxy);
        assertThat(listNames("network")).isEqualTo(container);
    }

    /** A stop of the worker between the two steps of the creation leaves a network without a container. */
    @Test
    void aNetworkWithoutAContainerAndWithoutAWorktreeGoesAway() throws IOException {
        containers.prepare(7, false);
        docker.run("container", "rm", "--force", container);
        Files.delete(workFolder.resolve("issue-7"));

        containers.removeWithoutWorktree();

        assertThat(listNames("network")).isEmpty();
    }

    @Test
    void theContainersOfAnotherWorkFolderStay() throws IOException {
        containers.prepare(7, false);
        Path otherWorkFolder = Files.createDirectory(directory.resolve("other-work"));

        new IssueContainers(docker.command(), repository, otherWorkFolder, createSettings("256m"))
                .removeWithoutWorktree();

        assertThat(listNames("container").lines()).containsExactlyInAnyOrder(container, proxy);
    }

    /** The proxy of the earlier work folder stays after its last issue. */
    @Test
    void theNextWorkFolderOfTheRepositoryRunsAndRemovesItsIssues() throws IOException {
        containers.prepare(7, false);
        containers.remove(7);
        Path nextWorkFolder = Files.createDirectory(directory.resolve("next-work"));
        String nextProxy = new ContainerNames(repository).nameProxyContainer(nextWorkFolder);
        IssueContainers nextContainers =
                new IssueContainers(docker.command(), repository, nextWorkFolder, createSettings("256m"));

        try {
            nextContainers.prepare(7, false);
            assertThat(listNames("container").lines()).containsExactlyInAnyOrder(container, proxy, nextProxy);

            nextContainers.remove(7);
            assertThat(listNames("container").lines()).containsExactlyInAnyOrder(proxy, nextProxy);
            assertThat(listNames("network")).isEmpty();
        } finally {
            docker.run("container", "rm", "--force", container, nextProxy);
            docker.run("network", "rm", "--force", container);
        }
    }

    private ContainerSettings createSettings(String memory) {
        return new ContainerSettings(image, memory, List.of(new ReadOnlyMount(tools, "/tools")), List.of());
    }

    private IssueContainers createContainers(ContainerSettings settings) {
        return new IssueContainers(docker.command(), repository, workFolder, settings);
    }

    private void createWorktree(int issueNumber) throws IOException {
        Files.createDirectory(workFolder.resolve("issue-" + issueNumber));
    }

    private String execute(String script) {
        return docker.run("container", "exec", container, "sh", "-c", script);
    }

    private static JsonNode inspect(String type, String name) throws IOException {
        return new ObjectMapper().readTree(docker.run(type, "inspect", name)).get(0);
    }

    private String listNames(String type) {
        String field = type.equals("container") ? "{{.Names}}" : "{{.Name}}";
        return docker.run(type, "ls", "--filter", "name=" + namePrefix, "--format", field);
    }
}
