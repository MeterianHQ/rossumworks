package com.meterian.factory.workflow;

import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.testing.TemporaryRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorktreeModesTest {

    @TempDir
    Path workFolder;

    private Path clone;
    private WorkspaceLayout layout;

    @BeforeEach
    void createClone() {
        clone = TemporaryRepository.createClone(TemporaryRepository.createBare(workFolder.resolve("origin.git")),
                workFolder.resolve("repository"));
        layout = new WorkspaceLayout(workFolder);
    }

    @Test
    void aWorktreeOfTheModeSameUserHasNoFile() {
        Path worktree = addWorktree(7);

        WorktreeModes.write(worktree, IsolationMode.SAME_USER);

        assertThat(WorktreeModes.readMode(worktree)).isEqualTo(IsolationMode.SAME_USER);
        assertThat(clone.resolve(".git/worktrees/issue-7/rossumworks-isolation-mode")).doesNotExist();
    }

    @Test
    void findsTheWorktreesOfTheOtherMode() {
        WorktreeModes.write(addWorktree(7), IsolationMode.CONTAINER);
        addWorktree(8);

        assertThat(WorktreeModes.findIssuesOfOtherMode(workFolder, IsolationMode.CONTAINER)).containsExactly(8);
        assertThat(WorktreeModes.findIssuesOfOtherMode(workFolder, IsolationMode.SAME_USER)).containsExactly(7);
    }

    /** The file is in the git folder of the worktree, so the agent cannot change it, and git deletes it. */
    @Test
    void theRemovalOfTheWorktreeDeletesItsMode() {
        Path worktree = addWorktree(7);
        WorktreeModes.write(worktree, IsolationMode.CONTAINER);
        Path modeFile = clone.resolve(".git/worktrees/issue-7/rossumworks-isolation-mode");
        boolean existedBefore = Files.exists(modeFile);

        run(clone, "worktree", "remove", "--force", worktree.toString());

        assertThat(existedBefore).isTrue();
        assertThat(modeFile).doesNotExist();
        assertThat(WorktreeModes.findIssuesOfOtherMode(workFolder, IsolationMode.SAME_USER)).isEmpty();
    }

    @Test
    void aWorkFolderThatDoesNotExistHasNoWorktree() {
        assertThat(WorktreeModes.findIssuesOfOtherMode(workFolder.resolve("missing"), IsolationMode.CONTAINER))
                .isEmpty();
    }

    /** The mode same-user must start as before, also with a broken worktree. */
    @Test
    void aWorktreeWithoutAGitFolderHasTheModeSameUser() throws Exception {
        Path worktree = Files.createDirectories(layout.worktree(9));
        Files.writeString(worktree.resolve(".git"), "not a git file\n");

        assertThat(WorktreeModes.findIssuesOfOtherMode(workFolder, IsolationMode.SAME_USER)).isEmpty();
        assertThat(WorktreeModes.findIssuesOfOtherMode(workFolder, IsolationMode.CONTAINER)).containsExactly(9);
    }

    private Path addWorktree(int issueNumber) {
        Path worktree = layout.worktree(issueNumber);
        run(clone, "worktree", "add", "-q", "-b", WorkspaceLayout.branch(issueNumber), worktree.toString());
        return worktree;
    }
}
