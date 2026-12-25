package com.meterian.factory.workflow;

import com.meterian.factory.github.IssueComment;
import com.meterian.factory.state.StatusComment;

/**
 * The comment that keeps the decisions of the owner from a live conversation. It is an owner comment, so the agent,
 * the reviews, and the risk check read it. For this reason, FactoryComment does not recognize it.
 */
final class DecisionsComment {

    static final int MAXIMUM_DECISIONS_LENGTH = 20_000;

    private static final String START = "The owner decided this in the live conversation:\n\n";
    private static final String CUT_NOTE = "The decisions are too long; the factory cut the oldest part.";

    private DecisionsComment() {
    }

    static String render(String decisions) {
        return START + StatusComment.neutralizeCommentMarkers(cut(decisions));
    }

    static boolean isDecisionsComment(IssueComment comment) {
        return comment.body().replace("\r\n", "\n").startsWith(START);
    }

    /** A newer decision can replace an older one, so the end of the text stays. */
    private static String cut(String decisions) {
        if (decisions.length() <= MAXIMUM_DECISIONS_LENGTH) {
            return decisions;
        }
        return CUT_NOTE + "\n\n" + decisions.substring(decisions.length() - MAXIMUM_DECISIONS_LENGTH);
    }
}
