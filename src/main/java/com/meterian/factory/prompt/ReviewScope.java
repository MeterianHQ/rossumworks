package com.meterian.factory.prompt;

import java.util.List;
import java.util.Optional;

/**
 * The part of the change that a review reads.
 *
 * @param tree            the tree under review
 * @param reviewsApprovedTree the tree of the last review round where all the reviews approved; empty for the full
 *                            change
 * @param earlierFindings     the findings of the last rejected review round; empty when there is none
 */
public record ReviewScope(String tree, Optional<String> reviewsApprovedTree, List<Finding> earlierFindings) {

    public ReviewScope {
        earlierFindings = List.copyOf(earlierFindings);
    }

    /** A review of the full change, without an earlier approval and without earlier findings. */
    public static ReviewScope createFullChangeScope(String tree) {
        return new ReviewScope(tree, Optional.empty(), List.of());
    }
}
