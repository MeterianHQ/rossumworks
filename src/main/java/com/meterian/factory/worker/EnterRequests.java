package com.meterian.factory.worker;

import com.meterian.factory.board.BoardUpdates;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.Issue;
import com.meterian.factory.github.RequestLabels;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.workflow.IssueWorkflow;
import com.meterian.factory.workflow.PageRequests;
import java.util.Optional;

/** The label factory:enter, and the enter or the refusal that removes it. */
final class EnterRequests {

    static final String ENTER_LABEL = RequestLabels.ENTER;

    private final GitHubClient gitHub;
    private final IssueWorkflow workflow;
    private final BoardUpdates board;
    private final PageRequests pageRequests;

    EnterRequests(GitHubClient gitHub, IssueWorkflow workflow, BoardUpdates board, PageRequests pageRequests) {
        this.gitHub = gitHub;
        this.workflow = workflow;
        this.board = board;
        this.pageRequests = pageRequests;
    }

    static boolean isRequested(Issue issue) {
        return issue.labels().contains(ENTER_LABEL);
    }

    /**
     * Moves the issue to the enter target and opens the conversation in the same call. The label goes away only
     * after the record is on GitHub: a failure keeps it for the next poll. The chosen place of an Enter that opens
     * no conversation goes away, so that a later Enter from the GitHub app opens no wrong place.
     */
    IssueRecord enter(IssueRecord record) {
        int issueNumber = record.issueNumber();
        IssueRecord entered = workflow.enter(record);
        gitHub.removeLabel(issueNumber, ENTER_LABEL);
        if (!isConversationStillToOpen(entered)) {
            forgetChosenPlace(issueNumber);
        }
        return entered;
    }

    /** The issue opens no conversation. Without the label, this method sends no request to GitHub. */
    void refuseIfRequested(Issue issue) {
        if (isRequested(issue)) {
            gitHub.removeLabel(issue.number(), ENTER_LABEL);
            forgetChosenPlace(issue.number());
            board.recordLabelRemoved(issue.number(), ENTER_LABEL);
        }
    }

    /** An unknown session that does not close delays the conversation. A later poll opens it in the chosen place. */
    private static boolean isConversationStillToOpen(IssueRecord entered) {
        return entered.action().equals(Optional.of(ActionType.CONVERSATION)) && entered.live().isEmpty();
    }

    private void forgetChosenPlace(int issueNumber) {
        pageRequests.takeEnterPlace(issueNumber);
    }
}
