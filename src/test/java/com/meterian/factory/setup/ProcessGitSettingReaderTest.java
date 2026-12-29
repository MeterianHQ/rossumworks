package com.meterian.factory.setup;

import static com.meterian.factory.testing.TemporaryRepository.createBare;
import static com.meterian.factory.testing.TemporaryRepository.createClone;
import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessGitSettingReaderTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void readsASettingOfTheRepositoryInTheFolder() {
        Path clone = createClone(createBare(temporaryDirectory.resolve("origin.git")),
                temporaryDirectory.resolve("clone"));
        run(clone, "config", "factory-test.signing", "/home/ada/.ssh/id_ed25519.pub");

        assertThat(new ProcessGitSettingReader(clone).read("factory-test.signing"))
                .contains("/home/ada/.ssh/id_ed25519.pub");
    }

    @Test
    void givesNothingForASettingThatDoesNotExist() {
        assertThat(new ProcessGitSettingReader(temporaryDirectory).read("factory-test.missing")).isEmpty();
    }
}
