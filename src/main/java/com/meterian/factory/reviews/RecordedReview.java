package com.meterian.factory.reviews;

import com.meterian.factory.prompt.Finding;
import com.meterian.factory.state.Verdict;
import java.time.Instant;
import java.util.List;

/**
 * The result of one review that ended.
 *
 * @param time       the end of the review
 * @param roundStart the start of the review round; the reviews of one round have the same value
 * @param verdict    the verdict of the worker, for example a reject for a result for another tree
 * @param treeHash   the tree that the round checks
 * @param findings   the findings of the agent, and the reason that the worker adds to a reject
 * @param notes      the review notes of the agent
 */
public record RecordedReview(Instant time, Instant roundStart, String reviewName, Verdict verdict, String treeHash,
                             List<Finding> findings, List<Finding> notes) {

    public RecordedReview {
        findings = List.copyOf(findings);
        notes = List.copyOf(notes);
    }
}
