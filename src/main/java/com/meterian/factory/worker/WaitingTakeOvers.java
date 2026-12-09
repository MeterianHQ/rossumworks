package com.meterian.factory.worker;

import com.meterian.factory.state.IssueRecord;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Keeps the prepared record of each takeover that waits for a free slot. Without a free slot, the next polls show
 * this record again and do not prepare a new one, so they send no GitHub request for the branch. After
 * {@link #POLLS_FOR_ONE_PREPARATION} polls, the takeover prepares a new record. Only the poll thread uses this class.
 */
final class WaitingTakeOvers {

    /**
     * The worker does not read the branch head and the pull request on each poll. After this count of polls, the
     * takeover prepares its record again, so the board shows a new branch head or a new pull request.
     */
    static final int POLLS_FOR_ONE_PREPARATION = 10;

    /**
     * The prepared record stays correct only for the same earlier record and the same definition version, and only
     * for a limited count of polls: the remaining reuses.
     */
    private record WaitingTakeOver(Optional<String> definitionVersion, Optional<IssueRecord> earlierRecord,
                                   IssueRecord prepared, int remainingReuses) {

        private WaitingTakeOver countOneReuse() {
            return new WaitingTakeOver(definitionVersion, earlierRecord, prepared, remainingReuses - 1);
        }
    }

    private final Map<Integer, WaitingTakeOver> takeOversByIssue = new HashMap<>();

    /**
     * @param queued the new record in the start state, from which the takeover prepared its record
     */
    void remember(IssueRecord queued, Optional<IssueRecord> earlierRecord, IssueRecord prepared) {
        takeOversByIssue.put(queued.issueNumber(), new WaitingTakeOver(queued.definitionVersion(), earlierRecord,
                prepared, POLLS_FOR_ONE_PREPARATION - 1));
    }

    /**
     * Gives the prepared record when the takeover starts from the same earlier record and definition version, and
     * the record has reuses that remain. Each record that this method gives counts as one reuse.
     */
    Optional<IssueRecord> reusePreparedRecord(IssueRecord queued, Optional<IssueRecord> earlierRecord) {
        Optional<WaitingTakeOver> reusable = Optional.ofNullable(takeOversByIssue.get(queued.issueNumber()))
                .filter(waiting -> waiting.definitionVersion().equals(queued.definitionVersion()))
                .filter(waiting -> waiting.earlierRecord().equals(earlierRecord))
                .filter(waiting -> waiting.remainingReuses() > 0);
        reusable.ifPresent(waiting -> takeOversByIssue.put(queued.issueNumber(), waiting.countOneReuse()));
        return reusable.map(WaitingTakeOver::prepared);
    }

    void forget(int issueNumber) {
        takeOversByIssue.remove(issueNumber);
    }

    /** An issue without the label factory is not on the board any more, so its takeover does not wait. */
    void forgetAllExcept(Set<Integer> labeledIssues) {
        takeOversByIssue.keySet().retainAll(labeledIssues);
    }
}
