package com.meterian.factory.setup;

import com.meterian.factory.definition.BuiltInDefinition;
import com.meterian.factory.definition.DefinitionFiles;
import com.meterian.factory.definition.DefinitionLoader;
import com.meterian.factory.definition.FactoryDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultFactoryFolderTest {

    @TempDir
    Path repositoryFolder;

    static Stream<RepositoryBuild> builds() {
        return Stream.of(RepositoryBuild.MAVEN, RepositoryBuild.MAVEN_WITHOUT_WRAPPER, RepositoryBuild.GRADLE,
                RepositoryBuild.NPM, RepositoryBuild.custom("make test", false));
    }

    @Test
    void copiesEveryFileOfTheBuiltInDefinition() {
        Set<String> expected = new HashSet<>();
        expected.add(".factory/factory.yaml");
        expected.add(".factory/run.sh");
        BuiltInDefinition.load().prompts().keySet().forEach(path -> expected.add(".factory/" + path));

        Map<String, String> files = DefaultFactoryFolder.files(RepositoryBuild.MAVEN, "main");

        assertThat(files.keySet()).isEqualTo(expected);
    }

    @Test
    void givesTheDefinitionFilesWithoutTheFolderAndWithoutTheRunScript() {
        Map<String, String> repositoryFiles = DefaultFactoryFolder.files(RepositoryBuild.MAVEN, "main");

        Map<String, String> definitionFiles = DefaultFactoryFolder.definitionFiles(RepositoryBuild.MAVEN, "main");

        assertThat(definitionFiles).containsKey("factory.yaml").doesNotContainKey("run.sh");
        assertThat(definitionFiles.get("factory.yaml")).isEqualTo(repositoryFiles.get(".factory/factory.yaml"));
        assertThat(definitionFiles).hasSize(repositoryFiles.size() - 1);
    }

    @Test
    void addsTheRunScriptThatStartsTheLatestRelease() {
        String script = DefaultFactoryFolder.files(RepositoryBuild.MAVEN, "main").get(".factory/run.sh");

        assertThat(script).startsWith("#!/usr/bin/env bash\n")
                .contains("repos/MeterianHQ/rossumworks/releases/latest", "exec \"${program}\" run \"$@\"",
                        "exec java -jar \"${program}\" run \"$@\"");
    }

    @ParameterizedTest
    @MethodSource("builds")
    void loadsForEachBuild(RepositoryBuild build) throws Exception {
        writeFiles(DefaultFactoryFolder.files(build, "develop"));

        FactoryDefinition definition = DefinitionLoader.load(filesOfFolder(repositoryFolder.resolve(".factory")));

        assertThat(definition.build().command()).isEqualTo(build.command());
        assertThat(definition.allowedTools()).contains("Read").containsAll(build.allowedTools());
        assertThat(definition.allowedTools()).filteredOn(tool -> tool.contains("mvn"))
                .isEqualTo(build.allowedTools().stream().filter(tool -> tool.contains("mvn")).toList());
        assertThat(definition.mergeTargetBranch()).isEqualTo("develop");
    }

    @ParameterizedTest
    @ValueSource(strings = {"echo a: b", "make test # fast", "say \"hi\" \\ now"})
    void keepsACustomCommandWithSpecialCharacters(String command) throws Exception {
        writeFiles(DefaultFactoryFolder.files(RepositoryBuild.custom(command, false), "main"));

        FactoryDefinition definition = DefinitionLoader.load(filesOfFolder(repositoryFolder.resolve(".factory")));

        assertThat(definition.build().command()).isEqualTo(command);
    }

    @Test
    void keepsATargetBranchWithSpecialCharacters() throws Exception {
        writeFiles(DefaultFactoryFolder.files(RepositoryBuild.MAVEN, "release/1.0"));

        FactoryDefinition definition = DefinitionLoader.load(filesOfFolder(repositoryFolder.resolve(".factory")));

        assertThat(definition.mergeTargetBranch()).isEqualTo("release/1.0");
    }

    private void writeFiles(Map<String, String> files) throws IOException {
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path path = repositoryFolder.resolve(file.getKey());
            Files.createDirectories(path.getParent());
            Files.writeString(path, file.getValue());
        }
    }

    private static DefinitionFiles filesOfFolder(Path folder) {
        return relativePath -> {
            Path path = folder.resolve(relativePath);
            try {
                return Files.exists(path) ? Optional.of(Files.readString(path)) : Optional.empty();
            } catch (IOException exception) {
                throw new com.meterian.factory.definition.DefinitionException(exception.getMessage(), exception);
            }
        };
    }
}
