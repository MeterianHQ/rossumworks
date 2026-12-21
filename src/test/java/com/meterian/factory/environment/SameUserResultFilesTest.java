package com.meterian.factory.environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SameUserResultFilesTest {

    private static final String FILE_NAME = "question.md";

    @TempDir
    Path worktree;

    private final ResultFiles resultFiles = new SameUserResultFiles();

    @Test
    void writesTheFileInTheScratchFolderOfTheWorktree() throws IOException {
        resultFiles.write(worktree, FILE_NAME, toBytes("Which name?"));

        assertThat(worktree.resolve(".factory-work/question.md")).hasContent("Which name?");
        assertThat(resultFiles.exists(worktree, FILE_NAME)).isTrue();
    }

    @Test
    void readsNoMoreThanTheMaximum() throws IOException {
        resultFiles.write(worktree, FILE_NAME, toBytes("12345"));

        assertThat(resultFiles.read(worktree, FILE_NAME, 3)).isEqualTo(toBytes("123"));
        assertThat(resultFiles.read(worktree, FILE_NAME, Integer.MAX_VALUE)).isEqualTo(toBytes("12345"));
    }

    @Test
    void aSymbolicLinkCountsAsAMissingFile() throws IOException {
        Path target = Files.writeString(worktree.resolve("target.md"), "secret");
        Files.createDirectories(worktree.resolve(".factory-work"));
        Files.createSymbolicLink(worktree.resolve(".factory-work/question.md"), target);

        assertThat(resultFiles.exists(worktree, FILE_NAME)).isFalse();
        assertThatThrownBy(() -> resultFiles.read(worktree, FILE_NAME, 100)).isInstanceOf(IOException.class);
    }

    @Test
    void deleteRemovesTheFileAndAcceptsAMissingFile() throws IOException {
        resultFiles.write(worktree, FILE_NAME, toBytes("Which name?"));

        resultFiles.delete(worktree, FILE_NAME);
        resultFiles.delete(worktree, FILE_NAME);

        assertThat(resultFiles.exists(worktree, FILE_NAME)).isFalse();
    }

    private static byte[] toBytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
