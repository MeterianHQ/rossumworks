package com.meterian.factory.workflow;

import java.nio.file.Path;

/** Names the worktree and the branch of an issue. */
public final class WorkspaceLayout {

    private static final String WORKTREE_PREFIX = "issue-";

    private final Path workDirectory;

    public WorkspaceLayout(Path workDirectory) {
        this.workDirectory = workDirectory;
    }

    public Path worktree(int issueNumber) {
        return workDirectory.resolve(WORKTREE_PREFIX + issueNumber);
    }

    /** Reads the number of the issue in the name of a folder that worktree gave. */
    public static int issueNumberOf(Path worktree) {
        return Integer.parseInt(worktree.getFileName().toString().substring(WORKTREE_PREFIX.length()));
    }

    public static String branch(int issueNumber) {
        return "factory/issue-" + issueNumber;
    }
}
