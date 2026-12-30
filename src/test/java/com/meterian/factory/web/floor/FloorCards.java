package com.meterian.factory.web.floor;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.testing.RecordStates;
import com.meterian.factory.workflow.WorkStop;
import java.util.Optional;
import java.util.Set;

/** The cards and the stops for the tests of the factory floor, in the states of the built-in workflow. */
final class FloorCards {

    static final WorkStop WAITS_IN_REVIEW = new WorkStop(Condition.WAITING, "merge", "in-review");
    static final WorkStop LIVE_IN_PROGRESS = new WorkStop(Condition.LIVE, "implement", "in-progress");
    static final WorkStop BLOCKED_IN_PROGRESS = new WorkStop(Condition.BLOCKED, "implement", "in-progress");

    private FloorCards() {
    }

    static IssueCard queued(int issueNumber) {
        return of(RecordStates.queued(issueNumber));
    }

    /** A card that was in the state implement before the given state. */
    static IssueCard inState(int issueNumber, String stateName) {
        return of(recordInState(issueNumber, stateName));
    }

    static IssueRecord recordInState(int issueNumber, String stateName) {
        IssueRecord started = RecordStates.queued(issueNumber).withAgentSessionStarted();
        return RecordStates.move(RecordStates.move(started, "implement"), stateName);
    }

    static IssueCard inStage(int issueNumber, String stage) {
        return of(RecordStates.queued(issueNumber).withMove("other-state", Optional.empty(), stage));
    }

    static IssueCard of(IssueRecord record) {
        return new IssueCard(record.issueNumber(), "Title " + record.issueNumber(), Set.of("factory"), record,
                Optional.empty());
    }

    static IssueCard withLabel(IssueRecord record, String label) {
        return new IssueCard(record.issueNumber(), "Title", Set.of("factory", label), record, Optional.empty());
    }
}
