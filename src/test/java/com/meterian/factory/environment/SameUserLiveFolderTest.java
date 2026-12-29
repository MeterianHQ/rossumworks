package com.meterian.factory.environment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SameUserLiveFolderTest {

    private static final String FILE_NAME = "issue-7.continue";

    @TempDir
    Path temporaryDirectory;

    @Test
    void theRefusalNamesTheGroupAndTheFix() {
        Path parent = Path.of("/srv/shared");

        assertThat(SameUserLiveFolder.describeUnsafeParent(parent, 0770, "no-such-group"))
                .contains("can be written by the group no-such-group")
                .contains("Run: chmod go-w /srv/shared");
    }

    @Test
    void writesAndDeletesAFileOfAnIssue() throws IOException {
        LiveFolder folder = new SameUserLiveFolder(temporaryDirectory.resolve("live"));
        folder.prepare();

        folder.write(7, new LiveFile(FILE_NAME, "now".getBytes(StandardCharsets.UTF_8), "rw-------"));

        Path file = folder.resolve(FILE_NAME);
        assertThat(file).isEqualTo(temporaryDirectory.resolve("live/issue-7.continue")).hasContent("now");
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------");
        assertThat(folder.exists(7, FILE_NAME)).isTrue();

        folder.delete(7, FILE_NAME);

        assertThat(folder.exists(7, FILE_NAME)).isFalse();
    }
}
