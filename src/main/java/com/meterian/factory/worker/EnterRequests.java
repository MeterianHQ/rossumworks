package com.meterian.factory.worker;

import com.meterian.factory.board.BoardUpdates;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.Issue;
import com.meterian.factory.github.RequestLabels;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.workflow.IssueWorkflow;
import com.meterian.factory.workflow.PageRequests;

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
     * after the record is on GitHub: a failure keeps it for the next poll.
     */
    IssueRecord enter(IssueRecord record) {
        int issueNumber = record.issueNumber();
        IssueRecord entered = workflow.enter(record);
        endRequest(issueNumber);
        return entered;
    }

    /** The issue opens no conversation. Without the label, this method sends no request to GitHub. */
    void refuseIfRequested(Issue issue) {
        if (isRequested(issue)) {
            endRequest(issue.number());
            board.recordLabelRemoved(issue.number(), ENTER_LABEL);
        }
    }

    /** The place goes away with the label, so that a later Enter from the GitHub app opens no wrong place. */
    private void endRequest(int issueNumber) {
        gitHub.removeLabel(issueNumber, ENTER_LABEL);
        pageRequests.takeEnterPlace(issueNumber);
    }
}
