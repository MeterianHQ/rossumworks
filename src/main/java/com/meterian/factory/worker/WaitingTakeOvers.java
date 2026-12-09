package com.meterian.factory.worker;

import com.meterian.factory.state.IssueRecord;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Keeps the prepared record of each takeover that waits for a free slot. Without a free slot, the next poll shows
 * this record again and does not prepare a new one, so it sends no GitHub request for the branch. Only the poll
 * thread uses this class.
 */
final class WaitingTakeOvers {

    /** The prepared record stays correct only for the same earlier record and the same definition version. */
    private record WaitingTakeOver(Optional<String> definitionVersion, Optional<IssueRecord> earlierRecord,
                                   IssueRecord prepared) {
    }

    private final Map<Integer, WaitingTakeOver> takeOversByIssue = new HashMap<>();

    /**
     * @param queued the new record in the start state, from which the takeover prepared its record
     */
    void remember(IssueRecord queued, Optional<IssueRecord> earlierRecord, IssueRecord prepared) {
        takeOversByIssue.put(queued.issueNumber(),
                new WaitingTakeOver(queued.definitionVersion(), earlierRecord, prepared));
    }

    /** Gives the prepared record when the takeover starts from the same earlier record and definition version. */
    Optional<IssueRecord> find(IssueRecord queued, Optional<IssueRecord> earlierRecord) {
        return Optional.ofNullable(takeOversByIssue.get(queued.issueNumber()))
                .filter(waiting -> waiting.definitionVersion().equals(queued.definitionVersion()))
                .filter(waiting -> waiting.earlierRecord().equals(earlierRecord))
                .map(WaitingTakeOver::prepared);
    }

    void forget(int issueNumber) {
        takeOversByIssue.remove(issueNumber);
    }

    /** An issue without the label factory is not on the board any more, so its takeover does not wait. */
    void forgetAllExcept(Set<Integer> labeledIssues) {
        takeOversByIssue.keySet().retainAll(labeledIssues);
    }
}
