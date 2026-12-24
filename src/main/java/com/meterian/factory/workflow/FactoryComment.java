package com.meterian.factory.workflow;

import com.meterian.factory.state.StatusComment;

/**
 * Recognizes the comments that a factory writes on an issue. The factory can use the account of the owner, so the
 * author of a comment does not tell who wrote it.
 */
public final class FactoryComment {

    static final String QUESTION_START = "The agent asks this question:\n\n";
    static final String LIVE_START = "The live conversation is open: ";
    private static final String STOP_START = "The factory of `";
    private static final String STOP_REASON = "` stops work on this issue, because the issue has a new assignee.";

    private FactoryComment() {
    }

    /** The comment of a factory that loses the issue to another account. */
    public static String renderStop(String workerLogin) {
        return STOP_START + workerLogin + STOP_REASON
                + " The branch and the pull request stay. The factory of the new assignee continues the work.";
    }

    static boolean isFromAFactory(String body) {
        String text = body.replace("\r\n", "\n");
        return StatusComment.isStatusComment(text) || text.startsWith(QUESTION_START) || text.startsWith(LIVE_START)
                || text.startsWith(STOP_START) && text.contains(STOP_REASON);
    }
}
