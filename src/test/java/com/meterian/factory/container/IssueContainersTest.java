package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.configuration.RepositoryName;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks the docker commands with a fake docker. IssueContainersDockerTest checks their effect. */
class IssueContainersTest {

    private static final String NAME = "rossumworks-octocat-hello-issue-7";
    private static final String IMAGE_ID = "sha256:1";
    private static final ContainerSettings SETTINGS =
            new ContainerSettings("my-image:1", "6g", List.of(), List.of(new AllowedHost("repo.example.com")));

    @TempDir
    Path directory;

    private FakeDocker docker;
    private Path workFolder;
    private String proxy;

    @BeforeEach
    void createFakeDocker() throws IOException {
        docker = new FakeDocker(Files.createDirectory(directory.resolve("docker-folder")));
        docker.answer("image inspect", IMAGE_ID + "\n");
        docker.answer("container run", "1000\n");
        workFolder = Files.createDirectory(directory.resolve("work"));
        proxy = new ContainerNames(new RepositoryName("octocat", "hello")).nameProxyContainer(workFolder);
    }

    @Test
    void aMissingContainerIsCreatedFromTheCheckedImage() throws Exception {
        createContainers().prepare(7, false);

        List<String> commandsBeforeTheProxy = changingCommands().stream()
                .takeWhile(command -> !command.startsWith("image build")).toList();
        assertThat(commandsBeforeTheProxy).satisfiesExactly(
                command -> assertThat(command).startsWith("container run --rm").endsWith(IMAGE_ID + " -u"),
                command -> assertThat(command).isEqualTo("network rm --force " + NAME),
                command -> assertThat(command).startsWith("network create").endsWith(NAME),
                command -> assertThat(command).startsWith("container run --detach")
                        .endsWith(IMAGE_ID + " infinity"),
                command -> assertThat(command).isEqualTo("container exec --user 0 " + NAME
                        + " /bin/mkdir -p -m 1777 /workspace"),
                command -> assertThat(command).startsWith("container exec --interactive " + NAME + " sh -c"),
                command -> assertThat(command).isEqualTo("container exec --user 0 " + NAME
                        + " /bin/chmod 1777 /workspace"));
    }

    @Test
    void theFirstPrepareStartsTheProxyAndConnectsItToTheNetworkOfTheIssue() throws Exception {
        createContainers().prepare(7, false);

        assertThat(changingCommands())
                .anyMatch(command -> command.startsWith("image build --quiet --no-cache --tag " + ProxyImage.name()))
                .anyMatch(command -> command.startsWith("container run --detach --pull never --name " + proxy))
                .last().isEqualTo("network connect --alias factory-proxy " + NAME + " " + proxy);
    }

    @Test
    void theProxyGetsItsLimitsAndTheAllowedHostsButNoLabelOfAnIssue() throws Exception {
        createContainers().startProxy();

        assertThat(changingCommands()).contains("container run --detach --pull never --name " + proxy
                + " --network bridge --init --cap-drop ALL --security-opt no-new-privileges"
                + " --sysctl net.ipv4.ip_forward=0 --memory 256m --pids-limit 1024"
                + " --log-driver local --log-opt max-size=10m --label rossumworks.work-folder=" + workFolder
                + " --env HTTP_PROXY= --env http_proxy= --env HTTPS_PROXY= --env https_proxy="
                + " --env FTP_PROXY= --env ftp_proxy= --env ALL_PROXY= --env all_proxy="
                + " --env NO_PROXY= --env no_proxy= " + ProxyImage.name()
                + " ^api\\.anthropic\\.com:443$ ^platform\\.claude\\.com:443$ ^repo\\.example\\.com:443$");
    }

    @Test
    void theImageOfTheProxyIsBuiltOnlyOneTime() throws Exception {
        docker.answer("image ls", "sha256:proxy\n");

        createContainers().startProxy();

        assertThat(changingCommands()).noneMatch(command -> command.startsWith("image build"));
    }

    @Test
    void aProxyOfAnotherWorkFolderIsNeverChanged() throws Exception {
        docker.answer("container ls", String.join("\t", proxy, "/other/work", "", "running", "bridge") + "\n");

        assertThatThrownBy(() -> createContainers().startProxy()).isInstanceOf(DockerException.class)
                .hasMessage("The container " + proxy + " belongs to the work folder /other/work.");
        assertThat(changingCommands()).isEmpty();
    }

    @Test
    void aProxyThatDoesNotStartGivesAMessageForTheOwner() throws Exception {
        docker.fail("container exec", "the container is not running");

        assertThatThrownBy(() -> createContainers().startProxy()).isInstanceOf(DockerException.class)
                .hasMessage("The proxy does not start. Read its log with this command: docker logs " + proxy
                        + ". The command docker container exec failed: ` the container is not running `");
    }

    /** The issue of the network gets the failure at its next prepare, and only this issue. */
    @Test
    void aNetworkThatTheProxyCannotJoinDoesNotStopTheOtherNetworks() throws Exception {
        docker.answer("network ls", NAME + "\t7\nrossumworks-octocat-hello-issue-8\t8\n");
        docker.fail("network connect", "the network is gone");

        createContainers().startProxy();

        assertThat(changingCommands()).filteredOn(command -> command.startsWith("network connect")).containsExactly(
                "network connect --alias factory-proxy " + NAME + " " + proxy,
                "network connect --alias factory-proxy rossumworks-octocat-hello-issue-8 " + proxy);
    }

    /** Docker does not remove a network with a connected container. */
    @Test
    void theProxyLeavesTheNetworkBeforeItsRemoval() throws Exception {
        docker.answer("container ls",
                String.join("\t", proxy, workFolder.toString(), "", "running", "bridge," + NAME) + "\n");

        createContainers().remove(7);

        assertThat(changingCommands()).containsExactly("network disconnect --force " + NAME + " " + proxy,
                "network rm --force " + NAME);
    }

    @Test
    void aContainerWithTheSameSettingsRestarts() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash(IMAGE_ID));
        docker.answer("container exec", "writable\n");

        createContainers().prepare(7, false);

        assertThat(changingCommands()).startsWith("container restart -t 0 " + NAME)
                .noneMatch(command -> command.contains("--name " + NAME) || command.contains("--user 0"));
    }

    @Test
    void aNewImageWithTheSameNameReplacesTheContainer() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash("sha256:earlier"));

        createContainers().prepare(7, false);

        assertThat(changingCommands()).contains("container rm --force --volumes " + NAME)
                .anyMatch(command -> command.contains("--name " + NAME));
    }

    @Test
    void anOpenLiveConversationKeepsItsContainer() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash("sha256:earlier"));

        createContainers().prepare(7, true);

        assertThat(changingCommands()).startsWith("container start " + NAME)
                .noneMatch(command -> command.startsWith("container rm") || command.startsWith("container restart"));
    }

    @Test
    void anImageThatRunsAsRootIsRefusedAndTheOldContainerStays() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash("sha256:earlier"));
        docker.answer("container run", "0\n");

        assertThatThrownBy(() -> createContainers().prepare(7, false))
                .isInstanceOf(DockerException.class)
                .hasMessage("The image my-image:1 runs as root. Set a user that is not root with USER in its"
                        + " Dockerfile.");
        assertThat(changingCommands()).singleElement().asString().startsWith("container run --rm");
    }

    @Test
    void aMissingImageGivesAMessageForTheOwner() throws Exception {
        docker.fail("image inspect", "No such image: my-image:1");

        assertThatThrownBy(() -> createContainers().prepare(7, false))
                .isInstanceOf(DockerException.class)
                .hasMessage("The worker cannot read the image my-image:1. Build it on this machine: the worker does"
                        + " not download it. The command docker image inspect failed: ` No such image: my-image:1 `");
        assertThat(changingCommands()).isEmpty();
    }

    @Test
    void aContainerOfAnotherWorkFolderIsNeverChanged() throws Exception {
        answerContainer(Path.of("/other/work"), SETTINGS.computeHash(IMAGE_ID));
        IssueContainers containers = createContainers();

        assertThatThrownBy(() -> containers.prepare(7, false)).isInstanceOf(DockerException.class)
                .hasMessage("The container " + NAME + " belongs to the work folder /other/work.");
        assertThatThrownBy(() -> containers.remove(7)).isInstanceOf(DockerException.class);
        assertThat(changingCommands()).isEmpty();
    }

    /** The name filter of Docker finds a part of a name, so issue 7 also finds issue 77. */
    @Test
    void aContainerWithALongerNameIsAnotherContainer() throws Exception {
        docker.answer("container ls", String.join("\t", NAME + "7", workFolder.toString(), "hash", "running", NAME + "7")
                + "\n");

        createContainers().remove(7);

        assertThat(changingCommands()).containsExactly("network rm --force " + NAME);
    }

    /** Two factories of one repository on one machine give the same name to their networks. */
    @Test
    void aNetworkOfAnotherWorkFolderIsNeverRemovedAndTheContainerStays() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash(IMAGE_ID));
        docker.answer("network ls", NAME + "\t/other/work\n");

        assertThatThrownBy(() -> createContainers().remove(7)).isInstanceOf(DockerException.class)
                .hasMessage("The network " + NAME + " belongs to the work folder /other/work.");
        assertThat(changingCommands()).isEmpty();
    }

    @Test
    void aFailureDoesNotStopTheCleanupOfTheOtherContainers() throws Exception {
        docker.answer("container ls", "first\t7\nsecond\t8\n");
        docker.fail("container rm", "the disk is broken");

        assertThatThrownBy(() -> createContainers().removeWithoutWorktree()).isInstanceOf(DockerException.class)
                .hasMessage("The worker cannot remove all the containers without a worktree."
                        + " first: The command docker container rm failed: ` the disk is broken `"
                        + " second: The command docker container rm failed: ` the disk is broken `");
        assertThat(changingCommands()).containsExactly("container rm --force --volumes first",
                "container rm --force --volumes second");
    }

    /**
     * A container that exists gets the new options only when its hash changes. When this test fails, change the
     * expected commands and also ContainerCreator.DEFINITION_VERSION.
     */
    @Test
    void theVersionOfTheDefinitionBelongsToTheseOptions() throws Exception {
        createContainers().prepare(7, false);

        assertThat(ContainerCreator.DEFINITION_VERSION).isEqualTo("3");
        String labels = " --label rossumworks.work-folder=" + workFolder + " --label rossumworks.issue=7";
        String volume = new ContainerNames(new RepositoryName("octocat", "hello")).nameClaudeVolume();
        assertThat(changingCommands()).contains(
                "network create --internal --ipv6=false --opt com.docker.network.bridge.gateway_mode_ipv4=isolated"
                        + labels + " " + NAME,
                "container run --detach --pull never --name " + NAME + " --network " + NAME
                        + " --init --cap-drop ALL --security-opt no-new-privileges --memory 6g --memory-swap 6g"
                        + " --pids-limit 2048 --log-driver local --log-opt max-size=10m"
                        + labels + " --label rossumworks.settings-hash=" + SETTINGS.computeHash(IMAGE_ID)
                        + " --env HTTP_PROXY=http://factory-proxy:8888 --env http_proxy=http://factory-proxy:8888"
                        + " --env HTTPS_PROXY=http://factory-proxy:8888 --env https_proxy=http://factory-proxy:8888"
                        + " --env FTP_PROXY= --env ftp_proxy= --env ALL_PROXY= --env all_proxy="
                        + " --env NO_PROXY=localhost,127.0.0.1,::1 --env no_proxy=localhost,127.0.0.1,::1"
                        + " --mount type=volume,source=" + volume + ",target=/claude"
                        + " --entrypoint sleep " + IMAGE_ID + " infinity");
    }

    @Test
    void aStartThatFailsWithTheNetworkGivesItsMessageAndChangesNothing() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash(IMAGE_ID));
        docker.answer("container inspect", "network-id\n");
        docker.answer("network ls", "other-id\nnetwork-id\n");
        docker.fail("container restart", "no space left on device");

        assertThatThrownBy(() -> createContainers().prepare(7, false)).isInstanceOf(DockerException.class)
                .hasMessage("The command docker container restart failed: ` no space left on device `");
        assertThat(changingCommands()).noneMatch(command -> command.startsWith("network rm")
                || command.startsWith("network create"));
    }

    private IssueContainers createContainers() {
        return new IssueContainers(docker.command(), new RepositoryName("octocat", "hello"), workFolder, SETTINGS);
    }

    private void answerContainer(Path folder, String settingsHash) throws IOException {
        docker.answer("container ls", String.join("\t", NAME, folder.toString(), settingsHash, "running", NAME)
                + "\n");
    }

    private List<String> changingCommands() throws IOException {
        return docker.commands().stream()
                .filter(command -> !command.startsWith("container ls") && !command.startsWith("image inspect")
                        && !command.startsWith("network ls") && !command.startsWith("image ls"))
                .toList();
    }
}
