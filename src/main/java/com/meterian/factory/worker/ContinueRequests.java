package com.meterian.factory.worker;

import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.board.BoardUpdates;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.Issue;
import com.meterian.factory.github.RequestLabels;

/** The label factory:continue, which becomes the same request as the button Continue. */
final class ContinueRequests {

    static final String CONTINUE_LABEL = RequestLabels.CONTINUE;

    private final GitHubClient gitHub;
    private final LiveSessions liveSessions;
    private final BoardUpdates board;

    ContinueRequests(GitHubClient gitHub, LiveSessions liveSessions, BoardUpdates board) {
        this.gitHub = gitHub;
        this.liveSessions = liveSessions;
        this.board = board;
    }

    static boolean isRequested(Issue issue) {
        return issue.labels().contains(CONTINUE_LABEL);
    }

    /** The label goes away only after the request exists: a failure keeps the label for the next poll. */
    void accept(Issue issue) {
        if (!liveSessions.isContinueRequested(issue.number())) {
            liveSessions.requestContinue(issue.number());
        }
        removeLabel(issue);
    }

    /** A label without effect must not continue the issue later. Without the label, GitHub gets no request. */
    void refuseIfRequested(Issue issue) {
        if (isRequested(issue)) {
            removeLabel(issue);
        }
    }

    private void removeLabel(Issue issue) {
        gitHub.removeLabel(issue.number(), CONTINUE_LABEL);
        board.recordLabelRemoved(issue.number(), CONTINUE_LABEL);
    }
}
