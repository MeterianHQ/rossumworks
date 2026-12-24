package com.meterian.factory.workflow;

import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.IssueComment;
import com.meterian.factory.state.IssueRecord;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the owner comments of an issue: the comments of users with write access to the repository, without the
 * comments that a factory wrote. A comment of another user can hold a prompt injection, so no agent gets it.
 */
final class OwnerComments {

    private final GitHubClient gitHub;
    private final String workerLogin;

    OwnerComments(GitHubClient gitHub, String workerLogin) {
        this.gitHub = gitHub;
        this.workerLogin = workerLogin;
    }

    /** Returns all the owner comments, the oldest first. */
    List<IssueComment> readAll(int issueNumber) {
        return readNewerThan(issueNumber, 0);
    }

    /** Returns the owner comments that the agent session did not read. A new session did not read any comment. */
    List<IssueComment> readUnread(IssueRecord record) {
        long lastReadCommentId = record.agentSessionStarted() ? record.lastReadCommentId().orElse(0L) : 0;
        return readNewerThan(record.issueNumber(), lastReadCommentId);
    }

    private List<IssueComment> readNewerThan(int issueNumber, long commentId) {
        Map<String, Boolean> writeAccessByLogin = new HashMap<>();
        return gitHub.comments(issueNumber).stream()
                .filter(comment -> comment.id() > commentId)
                .filter(comment -> !comment.body().isBlank())
                .filter(comment -> !FactoryComment.isFromAFactory(comment.body()))
                .filter(comment -> writeAccessByLogin.computeIfAbsent(comment.authorLogin(), this::hasWriteAccess))
                .sorted(Comparator.comparingLong(IssueComment::id))
                .toList();
    }

    /** The worker pushes with its account, so this account needs no request. */
    private boolean hasWriteAccess(String login) {
        return workerLogin.equalsIgnoreCase(login) || gitHub.hasWriteAccess(login);
    }
}
