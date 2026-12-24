package com.meterian.factory.workflow;

import com.meterian.factory.agent.AgentException;
import com.meterian.factory.agent.CredentialMismatchException;
import com.meterian.factory.github.Issue;
import com.meterian.factory.prompt.Finding;
import com.meterian.factory.prompt.ReviewScope;
import com.meterian.factory.state.IssueRecord;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class ReviewsAction implements Action {

    static final String CHANGED_EARLIER_FINDINGS_NOTE =
            "The earlier findings of the reviews are missing or changed outside the worker.";

    private final ActionServices services;
    private final VersionServices version;
    private final ReviewSessionRetry reviewSessionRetry;
    private final EarlierFindingsStore earlierFindingsStore;

    ReviewsAction(ActionServices services, VersionServices version, ReviewSessionRetry reviewSessionRetry) {
        this.services = services;
        this.version = version;
        this.reviewSessionRetry = reviewSessionRetry;
        this.earlierFindingsStore = new EarlierFindingsStore(services.configuration().workDirectory());
    }

    @Override
    public ActionResult run(Issue issue, IssueRecord record, Path worktree)
            throws AgentException, CredentialMismatchException {
        if (!services.phaseRunner().mayStartPhase()) {
            return ActionResult.stay(record);
        }
        Optional<List<Finding>> earlierFindings = readEarlierFindings(issue.number(), record);
        if (earlierFindings.isEmpty()) {
            return blockForChangedEarlierFindings(record);
        }
        String headCommit = services.git().headCommit(worktree);
        String treeHash = services.git().treeHashOf(worktree, headCommit);
        ReviewScope scope = new ReviewScope(treeHash, record.reviewsApprovedTree(), earlierFindings.get());
        ReviewRound.Outcome outcome = version.reviewRound().review(issue, record, worktree, scope,
                services.ownerComments().readAll(issue.number()));
        if (services.git().hasUncommittedChanges(worktree)
                || !services.git().headCommit(worktree).equals(headCommit)) {
            return ActionResult.block(outcome.record(), "A review changed the files.");
        }
        if (outcome.sessionStopped() || outcome.guardStoppedReview()) {
            return ActionResult.stay(outcome.record());
        }
        if (outcome.sessionFailed()) {
            return reviewSessionRetry.retryReviewRound(outcome.record());
        }
        services.reviewNotesToPublish().put(issue.number(), outcome.notes());
        IssueRecord reviewed = outcome.record().withoutFailedReviewRounds();
        Map<String, Object> reviewFields = Map.of("reviews", describeReviews(outcome));
        if (!outcome.allApprove()) {
            String earlierFindingsHash = earlierFindingsStore.write(issue.number(), outcome.findings());
            return ActionResult.endWithFindings(reviewed.withEarlierFindingsHash(earlierFindingsHash), "rejected",
                    outcome.findings()).withActionFields(reviewFields);
        }
        earlierFindingsStore.delete(issue.number());
        String patchId = services.git().patchId(worktree, version.mergeTargetReference());
        IssueRecord approved = reviewed.withReviewedTree(treeHash, patchId).withReviewedHeadCommit(headCommit)
                .withReviewsApprovedTree(treeHash).withoutEarlierFindingsHash();
        return ActionResult.endWith(approved, "approved").withActionFields(reviewFields);
    }

    /**
     * The owner decides in the block state. A continue gives one review round of the full change without earlier
     * findings, so the issue does not block again.
     */
    private static ActionResult blockForChangedEarlierFindings(IssueRecord record) {
        IssueRecord fullReview = record.withoutEarlierFindingsHash().withoutReviewsApprovedTree();
        return ActionResult.block(fullReview, CHANGED_EARLIER_FINDINGS_NOTE);
    }

    /**
     * A record without a hash has no earlier findings. Fail closed: empty when the file is missing or does not
     * have the hash of the record, because then the reviews cannot check the old problems.
     */
    private Optional<List<Finding>> readEarlierFindings(int issueNumber, IssueRecord record) {
        if (record.earlierFindingsHash().isEmpty()) {
            return Optional.of(List.of());
        }
        return earlierFindingsStore.read(issueNumber, record.earlierFindingsHash().get());
    }

    /** The verdict and the count of the findings of each review, for the event line. */
    private static Map<String, Object> describeReviews(ReviewRound.Outcome outcome) {
        Map<String, Object> reviews = new LinkedHashMap<>();
        outcome.findingCounts().forEach((reviewName, count) -> reviews.put(reviewName, Map.of(
                "verdict", outcome.record().reviews().get(reviewName).name().toLowerCase(),
                "findings", count)));
        return reviews;
    }
}
