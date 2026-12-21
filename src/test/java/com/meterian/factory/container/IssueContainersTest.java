package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.configuration.RepositoryName;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.IntPredicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks the docker commands with a fake docker. IssueContainersDockerTest checks their effect. */
class IssueContainersTest {

    private static final String NAME = "rossumworks-octocat-hello-issue-7";
    private static final String IMAGE_ID = "sha256:1";
    private static final ContainerSettings SETTINGS = new ContainerSettings("my-image:1", "6g", List.of());
    private static final IntPredicate NO_LIVE_CONVERSATION = issueNumber -> false;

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
        createContainers(NO_LIVE_CONVERSATION).prepare(7);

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

        createContainers(NO_LIVE_CONVERSATION).prepare(7);

        assertThat(changingCommands()).startsWith("container restart -t 0 " + NAME)
                .noneMatch(command -> command.startsWith("container run") || command.contains("--user 0"));
    }

    @Test
    void aNewImageWithTheSameNameReplacesTheContainer() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash("sha256:earlier"));

        createContainers(NO_LIVE_CONVERSATION).prepare(7);

        assertThat(changingCommands()).contains("container rm --force --volumes " + NAME)
                .anyMatch(command -> command.startsWith("container run --detach"));
    }

    @Test
    void anOpenLiveConversationKeepsItsContainer() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash("sha256:earlier"));

        createContainers(issueNumber -> issueNumber == 7).prepare(7);

        assertThat(changingCommands()).containsExactly("container start " + NAME);
    }

    @Test
    void anImageThatRunsAsRootIsRefusedAndTheOldContainerStays() throws Exception {
        answerContainer(workFolder, SETTINGS.computeHash("sha256:earlier"));
        docker.answer("container run", "0\n");

        assertThatThrownBy(() -> createContainers(NO_LIVE_CONVERSATION).prepare(7))
                .isInstanceOf(DockerException.class)
                .hasMessage("The image my-image:1 runs as root. Set a user that is not root with USER in its"
                        + " Dockerfile.");
        assertThat(changingCommands()).singleElement().asString().startsWith("container run --rm");
    }

    @Test
    void aMissingImageGivesAMessageForTheOwner() throws Exception {
        docker.fail("image inspect", "No such image: my-image:1");

        assertThatThrownBy(() -> createContainers(NO_LIVE_CONVERSATION).prepare(7))
                .isInstanceOf(DockerException.class)
                .hasMessage("The worker cannot read the image my-image:1. Build it on this machine: the worker does"
                        + " not download it. The command docker image inspect failed: No such image: my-image:1");
        assertThat(changingCommands()).isEmpty();
    }

    @Test
    void aContainerOfAnotherWorkFolderIsNeverChanged() throws Exception {
        answerContainer(Path.of("/other/work"), SETTINGS.computeHash(IMAGE_ID));
        IssueContainers containers = createContainers(NO_LIVE_CONVERSATION);

        assertThatThrownBy(() -> containers.prepare(7)).isInstanceOf(DockerException.class)
                .hasMessage("The container " + NAME + " belongs to the work folder /other/work.");
        assertThatThrownBy(() -> containers.remove(7)).isInstanceOf(DockerException.class);
        assertThat(changingCommands()).isEmpty();
    }

    /** The name filter of Docker finds a part of a name, so issue 7 also finds issue 77. */
    @Test
    void aContainerWithALongerNameIsAnotherContainer() throws Exception {
        docker.answer("container ls", String.join("\t", NAME + "7", workFolder.toString(), "hash") + "\n");

        createContainers(NO_LIVE_CONVERSATION).remove(7);

        assertThat(changingCommands()).containsExactly("network rm --force " + NAME);
    }

    private IssueContainers createContainers(IntPredicate hasOpenLiveConversation) {
        return new IssueContainers(docker.command(), new RepositoryName("octocat", "hello"), workFolder, SETTINGS,
                hasOpenLiveConversation);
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
