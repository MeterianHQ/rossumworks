package com.meterian.factory;

import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.configuration.ConfigurationLoader;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.testing.TemporaryRepository;
import com.meterian.factory.workflow.WorkspaceLayout;
import com.meterian.factory.workflow.WorktreeModes;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IsolationStartTest {

    private static final String RULE = "* -text -eol -working-tree-encoding -filter -ident";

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
