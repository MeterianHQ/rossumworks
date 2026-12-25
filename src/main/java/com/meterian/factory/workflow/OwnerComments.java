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
        Map<String, Boolean> writeAccessByLogin = new HashMap<>();
        return gitHub.comments(issueNumber).stream()
                .filter(comment -> !comment.body().isBlank())
                .filter(comment -> !FactoryComment.isFromAFactory(comment.body()))
                .filter(comment -> writeAccessByLogin.computeIfAbsent(comment.authorLogin(), this::hasWriteAccess))
                .sorted(Comparator.comparingLong(IssueComment::id))
                .toList();
    }

    /**
     * Returns the unread comments, and the read comments from the first decisions comment on. The newer comments come
     * with the decisions, because a newer comment can replace a decision. A new session did not read any comment.
     */
    SessionComments readForSession(IssueRecord record) {
        long lastReadCommentId = record.agentSessionStarted() ? record.lastReadCommentId().orElse(0L) : 0;
        List<IssueComment> comments = readAll(record.issueNumber());
        long firstDecisionsId = comments.stream().filter(DecisionsComment::isDecisionsComment)
                .mapToLong(IssueComment::id).min().orElse(Long.MAX_VALUE);
        long firstGivenId = Math.min(firstDecisionsId, lastReadCommentId + 1);
        return new SessionComments(selectFrom(comments, firstGivenId), selectFrom(comments, lastReadCommentId + 1));
    }

    private static List<IssueComment> selectFrom(List<IssueComment> comments, long firstId) {
        return comments.stream().filter(comment -> comment.id() >= firstId).toList();
    }

    /** The worker pushes with its account, so this account needs no request. */
    private boolean hasWriteAccess(String login) {
        return workerLogin.equalsIgnoreCase(login) || gitHub.hasWriteAccess(login);
    }
}
