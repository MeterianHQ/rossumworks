package com.meterian.factory.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class WorkspaceLayoutTest {

    @Test
    void theNameOfTheWorktreeGivesTheIssueNumber() {
        Path worktree = new WorkspaceLayout(Path.of("/work/issue-3")).worktree(140);

        assertThat(WorkspaceLayout.issueNumberOf(worktree)).isEqualTo(140);
    }
}
