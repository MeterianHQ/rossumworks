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
    private static final ContainerSettings SETTINGS = new ContainerSettings("my-image:1", "6g", List.of());

    @TempDir
    Path directory;

    private FakeDocker docker;
    private Path workFolder;

    @BeforeEach
    void createFakeDocker() throws IOException {
        docker = new FakeDocker(Files.createDirectory(directory.resolve("docker-folder")));
        docker.answer("image inspect", IMAGE_ID + "\n");
        docker.answer("container run", "1000\n");
        workFolder = Files.createDirectory(directory.resolve("work"));
    }

    @Test
    void aMissingContainerIsCreatedFromTheCheckedImage() throws Exception {
        createContainers().prepare(7, false);

        assertThat(changingCommands()).satisfiesExactly(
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
    void aContainerWithTheSameSettingsRestarts() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash(IMAGE_ID));
        docker.answer("container exec", "writable\n");

        createContainers().prepare(7, false);

        assertThat(changingCommands()).startsWith("container restart -t 0 " + NAME)
                .noneMatch(command -> command.startsWith("container run") || command.contains("--user 0"));
    }

    @Test
    void aNewImageWithTheSameNameReplacesTheContainer() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash("sha256:earlier"));

        createContainers().prepare(7, false);

        assertThat(changingCommands()).contains("container rm --force --volumes " + NAME)
                .anyMatch(command -> command.startsWith("container run --detach"));
    }

    @Test
    void anOpenLiveConversationKeepsItsContainer() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash("sha256:earlier"));

        createContainers().prepare(7, true);

        assertThat(changingCommands()).containsExactly("container start " + NAME);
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
        docker.answer("container ls", String.join("\t", NAME + "7", workFolder.toString(), "hash") + "\n");

        createContainers().remove(7);

        assertThat(changingCommands()).containsExactly("network rm --force " + NAME);
    }

    /**
     * A container that exists gets the new options only when its hash changes. When this test fails, change the
     * expected commands and also ContainerCreator.DEFINITION_VERSION.
     */
    @Test
    void theVersionOfTheDefinitionBelongsToTheseOptions() throws Exception {
        createContainers().prepare(7, false);

        assertThat(ContainerCreator.DEFINITION_VERSION).isEqualTo("1");
        String labels = " --label rossumworks.work-folder=" + workFolder + " --label rossumworks.issue=7";
        assertThat(changingCommands()).contains(
                "network create --internal --ipv6=false --opt com.docker.network.bridge.gateway_mode_ipv4=isolated"
                        + labels + " " + NAME,
                "container run --detach --pull never --name " + NAME + " --network " + NAME
                        + " --init --cap-drop ALL --security-opt no-new-privileges --memory 6g --pids-limit 2048"
                        + labels + " --label rossumworks.settings-hash=" + SETTINGS.computeHash(IMAGE_ID)
                        + " --env HTTP_PROXY= --env http_proxy= --env HTTPS_PROXY= --env https_proxy="
                        + " --env FTP_PROXY= --env ftp_proxy= --env ALL_PROXY= --env all_proxy="
                        + " --env NO_PROXY= --env no_proxy="
                        + " --mount type=volume,source=rossumworks-octocat-hello-claude,target=/claude"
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
        docker.answer("container ls", String.join("\t", NAME, folder.toString(), settingsHash) + "\n");
    }

    private List<String> changingCommands() throws IOException {
        return docker.commands().stream()
                .filter(command -> !command.startsWith("container ls") && !command.startsWith("image inspect"))
                .toList();
    }
}
