package com.meterian.factory.board;

import com.meterian.factory.github.Issue;
import com.meterian.factory.state.IssueRecord;
import java.util.List;

/** The way the worker tells the board what it sees. */
public interface BoardUpdates {

    /** Does nothing. Only the tests that do not look at the board use it: Main always gives a BoardState. */
    BoardUpdates IGNORED = new BoardUpdates() {
        @Override
        public void recordPoll(List<Issue> labeledIssues) {
        }

        @Override
        public void recordIssue(Issue issue, IssueRecord record) {
        }

        @Override
        public void forgetIssue(int issueNumber) {
        }

        @Override
        public void recordRequestChange() {
        }

        @Override
        public void recordLabelRemoved(int issueNumber, String label) {
        }
    };

    void recordPoll(List<Issue> labeledIssues);

    void recordIssue(Issue issue, IssueRecord record);

    /** Removes the card of an issue that the worker does not take now. */
    void forgetIssue(int issueNumber);

    /** A request outside the board changed, so the page must show its waiting state now. */
    void recordRequestChange();

    /** Removes the label from the card at once, so the card shows no request that the worker refused. */
    void recordLabelRemoved(int issueNumber, String label);
}
