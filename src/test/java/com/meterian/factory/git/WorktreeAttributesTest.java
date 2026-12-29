package com.meterian.factory.git;

import static com.meterian.factory.testing.TemporaryRepository.commitFile;
import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.testing.TemporaryRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorktreeAttributesTest {

    private static final String CONTENT = "plain text of the agent\n";

    @TempDir
    Path folder;

    private Path clone;

    /** The change of the agent asks git to write each text file in UTF-16, which doubles its size. */
    @BeforeEach
    void createCloneWithTheAttributesOfTheAgent() {
        clone = TemporaryRepository.createClone(TemporaryRepository.createBare(folder.resolve("origin.git")),
                folder.resolve("clone"));
        commitFile(clone, "notes.md", CONTENT, "A file of the agent");
        commitFile(clone, ".gitattributes", "*.md working-tree-encoding=UTF-16\n", "Attributes of the agent");
    }

    @Test
    void withoutTheRuleGitChangesTheFilesOfAWorktree() throws IOException {
        Path worktree = addWorktree("issue-1");

        assertThat(Files.size(worktree.resolve("notes.md"))).isGreaterThan(CONTENT.length());
    }

    @Test
    void theRuleGivesEachWorktreeTheBytesOfGit() throws IOException {
        new WorktreeAttributes(clone).turnOff();

        Path worktree = addWorktree("issue-2");

        assertThat(Files.readString(worktree.resolve("notes.md"), StandardCharsets.UTF_8)).isEqualTo(CONTENT);
    }

    @Test
    void theRuleIsWrittenOneTimeAndTheRestoreKeepsTheOtherLines() throws IOException {
        Path file = clone.resolve(".git/info/attributes");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "*.bin binary\n");
        WorktreeAttributes attributes = new WorktreeAttributes(clone);

        attributes.turnOff();
        attributes.turnOff();
        String turnedOff = Files.readString(file);
        attributes.restore();

        assertThat(turnedOff).isEqualTo("*.bin binary\n" + WorktreeAttributes.HEADER + "\n"
                + WorktreeAttributes.RULE + "\n");
        assertThat(Files.readString(file)).isEqualTo("*.bin binary\n");
    }

    @Test
    void theRestoreOfACloneWithoutTheRuleChangesNothing() {
        new WorktreeAttributes(clone).restore();

        assertThat(clone.resolve(".git/info/attributes")).doesNotExist();
    }

    private Path addWorktree(String name) {
        Path worktree = folder.resolve(name);
        run(clone, "worktree", "add", "-q", worktree.toString());
        return worktree;
    }
}
