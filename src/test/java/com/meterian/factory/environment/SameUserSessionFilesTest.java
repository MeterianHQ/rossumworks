package com.meterian.factory.environment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SameUserSessionFilesTest {

    private static final Path WORKTREE = Path.of("/work/issue_7");

    @TempDir
    Path claudeHome;

    private final UUID sessionId = UUID.randomUUID();

    @Test
    void findsTheSessionThatClaudeSavedForTheWorktree() throws IOException {
        writeSessionFile("{}\n");

        assertThat(createSessionFiles().isSaved(sessionId, WORKTREE)).isTrue();
        assertThat(createSessionFiles().isSaved(UUID.randomUUID(), WORKTREE)).isFalse();
    }

    @Test
    void readsOnlyTheEndOfTheFile() throws IOException {
        writeSessionFile("first line\nlast line");

        assertThat(createSessionFiles().readEnd(sessionId, WORKTREE, 9)).contains("last line");
        assertThat(createSessionFiles().readEnd(sessionId, WORKTREE, 1000)).contains("first line\nlast line");
    }

    @Test
    void aMissingFileHasNoEnd() {
        assertThat(createSessionFiles().readEnd(sessionId, WORKTREE, 1000)).isEmpty();
    }

    private SessionFiles createSessionFiles() {
        return new SameUserSessionFiles(claudeHome);
    }

    private void writeSessionFile(String content) throws IOException {
        Path folder = Files.createDirectories(claudeHome.resolve("projects/-work-issue-7"));
        Files.writeString(folder.resolve(sessionId + ".jsonl"), content);
    }
}
