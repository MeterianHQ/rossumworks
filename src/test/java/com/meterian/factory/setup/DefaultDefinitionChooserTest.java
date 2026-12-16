package com.meterian.factory.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.definition.DefinitionChoice;
import com.meterian.factory.git.ProcessGit;
import com.meterian.factory.testing.TemporaryRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DefaultDefinitionChooserTest {

    @TempDir
    Path temporaryDirectory;

    private Path authorClone;
    private Path workerClone;
    private Path workDirectory;
    private final DefaultDefinitionChooser chooser = new DefaultDefinitionChooser(new ProcessGit());

    @BeforeEach
    void createRepositories() {
        Path bare = TemporaryRepository.createBare(temporaryDirectory.resolve("origin.git"));
        authorClone = TemporaryRepository.createClone(bare, temporaryDirectory.resolve("author"));
        workDirectory = temporaryDirectory.resolve("work");
        workerClone = workDirectory.resolve("repository");
        TemporaryRepository.run(temporaryDirectory, "clone", "-q", bare.toString(), workerClone.toString());
    }

    private void pushFile(String fileName, String content) {
        TemporaryRepository.commitFile(authorClone, fileName, content, "Add " + fileName);
        TemporaryRepository.run(authorClone, "push", "-q", "origin", "main");
    }

    private void pushRemoval(String fileName) {
        TemporaryRepository.run(authorClone, "rm", "-q", fileName);
        TemporaryRepository.run(authorClone, "commit", "-q", "-m", "Remove " + fileName);
        TemporaryRepository.run(authorClone, "push", "-q", "origin", "main");
    }

    @Test
    void usesTheFactoryFolderOfTheDefaultBranch() throws StartupException {
        pushFile(".factory/factory.yaml", "workflow: {}\n");

        assertThat(chooser.choose(workerClone, workDirectory)).isEqualTo(DefinitionChoice.ofDefaultBranch());
    }

    @Test
    void usesTheFactoryFolderThatDoesNotLoad() throws StartupException {
        pushFile("mvnw", "#!/bin/sh\n");
        pushFile(".factory/prompts/fix.md", "Fix it.\n");

        assertThat(chooser.choose(workerClone, workDirectory)).isEqualTo(DefinitionChoice.ofDefaultBranch());
    }

    @Test
    void writesTheBuiltInDefinitionWithTheDetectedBuild() throws Exception {
        pushFile("mvnw", "#!/bin/sh\n");

        DefinitionChoice choice = chooser.choose(workerClone, workDirectory);

        Path folder = workDirectory.resolve("default-definition");
        assertThat(choice.folder()).contains(folder);
        assertThat(choice.description())
                .isEqualTo("built-in, with the build command ./mvnw verify, written to " + folder);
        Map<String, String> expected = DefaultFactoryFolder.definitionFiles(RepositoryBuild.MAVEN, "main");
        for (Map.Entry<String, String> file : expected.entrySet()) {
            assertThat(folder.resolve(file.getKey())).hasContent(file.getValue());
        }
        assertThat(Files.readString(folder.resolve("factory.yaml"))).contains("./mvnw verify");
    }

    @Test
    void findsTheBuildOfAMavenRepositoryWithoutTheWrapper() throws Exception {
        pushFile("pom.xml", "<project/>\n");

        chooser.choose(workerClone, workDirectory);

        assertThat(Files.readString(workDirectory.resolve("default-definition/factory.yaml")))
                .contains("mvn -B verify");
    }

    @Test
    void writesTheFolderAgainAtEachStart() throws Exception {
        pushFile("mvnw", "#!/bin/sh\n");
        chooser.choose(workerClone, workDirectory);
        Path folder = workDirectory.resolve("default-definition");
        Files.writeString(folder.resolve("old.md"), "old\n");
        pushRemoval("mvnw");
        pushFile("package.json", "{}\n");

        chooser.choose(workerClone, workDirectory);

        assertThat(Files.readString(folder.resolve("factory.yaml"))).contains("npm test");
        assertThat(folder.resolve("old.md")).doesNotExist();
    }

    @Test
    void readsTheNewestCommitOfOrigin() throws StartupException {
        pushFile("mvnw", "#!/bin/sh\n");
        pushFile(".factory/factory.yaml", "workflow: {}\n");

        assertThat(chooser.choose(workerClone, workDirectory)).isEqualTo(DefinitionChoice.ofDefaultBranch());
    }

    @Test
    void stopsWithoutFactoryFolderAndWithoutBuild() {
        pushFile("README.md", "Hello\n");

        assertThatThrownBy(() -> chooser.choose(workerClone, workDirectory))
                .isInstanceOf(StartupException.class)
                .hasMessageContaining("no .factory")
                .hasMessageContaining("no mvnw, gradlew, pom.xml, or package.json")
                .hasMessageContaining("create");
    }

    @Test
    void stopsWhenTheFetchFails() {
        TemporaryRepository.run(workerClone, "remote", "set-url", "origin",
                temporaryDirectory.resolve("missing.git").toString());

        assertThatThrownBy(() -> chooser.choose(workerClone, workDirectory))
                .isInstanceOf(StartupException.class)
                .hasMessageContaining("missing.git");
    }
}
