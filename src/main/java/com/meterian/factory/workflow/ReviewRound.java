package com.meterian.factory.workflow;

import com.meterian.factory.agent.AgentException;
import com.meterian.factory.agent.CredentialMismatchException;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.GitHubRateLimitException;
import com.meterian.factory.github.Issue;
import com.meterian.factory.github.IssueComment;
import com.meterian.factory.prompt.Finding;
import com.meterian.factory.prompt.OwnerCommentsFence;
import com.meterian.factory.prompt.PromptLibrary;
import com.meterian.factory.prompt.ReviewResult;
import com.meterian.factory.prompt.ReviewResultReader;
import com.meterian.factory.prompt.ReviewScope;
import com.meterian.factory.reviews.RecordedReview;
import com.meterian.factory.reviews.ReviewResultsStore;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.Verdict;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the reviews of the definition on one tree, each in a new session. A result for another tree is a reject. The
 * record goes to GitHub at the start of the round and after each review except the last, so the card shows each
 * verdict at once. The workflow publishes the result of the action, and this result has the last verdict. A failed
 * write after a review does not stop the round, but a rate limit of GitHub does. Each result also goes to the
 * review results of the issue, before its verdict goes to GitHub.
 */
final class ReviewRound {

    private static final System.Logger LOGGER = System.getLogger(ReviewRound.class.getName());

    /**
     * The record with the verdicts, the findings of the rejecting reviews, and the notes of all reviews, or a
     * session that failed or that the worker stopped, or a review that the guard did not let start. In these
     * three cases, the record has the verdicts of the reviews that finished.
     *
     * @param findingCounts the count of the findings of each review, by review name, in the order of the reviews
     */
    record Outcome(IssueRecord record, List<Finding> findings, List<ReviewNote> notes, List<String> reviewNames,
                   Map<String, Integer> findingCounts, boolean sessionFailed, boolean sessionStopped,
                   boolean guardStoppedReview) {

        static Outcome failedSession(IssueRecord record) {
            return new Outcome(record, List.of(), List.of(), List.of(), Map.of(), true, false, false);
        }

        static Outcome stoppedSession(IssueRecord record) {
            return new Outcome(record, List.of(), List.of(), List.of(), Map.of(), false, true, false);
        }

        static Outcome guardStoppedReview(IssueRecord record) {
            return new Outcome(record, List.of(), List.of(), List.of(), Map.of(), false, false, true);
        }

        boolean allApprove() {
            return reviewNames.stream().allMatch(reviewName -> record.reviews().get(reviewName) == Verdict.APPROVE);
        }
    }

    private final PhaseRunner phaseRunner;
    private final StatusPublisher statusPublisher;
    private final PromptLibrary prompts;
    private final List<String> allowedTools;
    private final String targetBranch;
    private final ResultFiles resultFiles;
    private final ReviewResultsStore reviewResults;
    private final Clock clock;

    ReviewRound(PhaseRunner phaseRunner, StatusPublisher statusPublisher, PromptLibrary prompts,
                List<String> allowedTools, String targetBranch, ResultFiles resultFiles,
                ReviewResultsStore reviewResults, Clock clock) {
        this.targetBranch = targetBranch;
        this.resultFiles = resultFiles;
        this.phaseRunner = phaseRunner;
        this.statusPublisher = statusPublisher;
        this.prompts = prompts;
        this.allowedTools = List.copyOf(allowedTools);
        this.reviewResults = reviewResults;
        this.clock = clock;
    }

    /** @param ownerComments the comments that each review reads as a part of the task */
    Outcome review(Issue issue, IssueRecord record, Path worktree, ReviewScope scope, List<IssueComment> ownerComments)
            throws AgentException, CredentialMismatchException {
        Instant roundStart = clock.instant();
        IssueRecord reviewed = statusPublisher.publish(issue, record, record.withoutReviews());
        String treeHash = scope.tree();
        List<Finding> findings = new ArrayList<>();
        List<ReviewNote> notes = new ArrayList<>();
        Map<String, Integer> findingCounts = new LinkedHashMap<>();
        List<String> reviewNames = prompts.reviewNames();
        for (String reviewName : reviewNames) {
            if (!phaseRunner.mayStartPhase()) {
                return Outcome.guardStoppedReview(reviewed);
            }
            SessionReport report = runReview(issue, reviewName, worktree, scope, ownerComments);
            if (report.stopped()) {
                return Outcome.stoppedSession(reviewed);
            }
            if (!report.success()) {
                return Outcome.failedSession(reviewed);
            }
            ReviewResult result = ReviewResultReader.read(resultFiles, worktree, reviewName);
            Verdict verdict = judge(result, treeHash);
            List<Finding> rejection = verdict == Verdict.REJECT ? describeRejection(result, treeHash) : List.of();
            reviewResults.append(issue.number(), new RecordedReview(clock.instant(), roundStart, reviewName, verdict,
                    treeHash, rejection, result.notes()));
            IssueRecord judged = reviewed.withReview(reviewName, verdict);
            reviewed = isLastReview(reviewNames, reviewName) ? judged : publishVerdict(issue, reviewed, judged);
            if (isForThisTree(result, treeHash)) {
                result.notes().forEach(note -> notes.add(new ReviewNote(reviewName, note)));
            }
            rejection.forEach(finding -> findings.add(addReviewName(reviewName, finding)));
            findingCounts.put(reviewName, rejection.size());
        }
        return new Outcome(reviewed, findings, notes, reviewNames, findingCounts, false, false, false);
    }

    /**
     * A failure of GitHub loses only this write, so the round continues and the workflow writes the full record at
     * the end. A rate limit stops the round, so the worker waits.
     */
    private IssueRecord publishVerdict(Issue issue, IssueRecord before, IssueRecord judged) {
        try {
            return statusPublisher.publish(issue, before, judged);
        } catch (GitHubRateLimitException exception) {
            throw exception;
        } catch (GitHubException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The verdict of a review of the issue #{0} is not on GitHub: {1}",
                    issue.number(), exception.getMessage());
            return judged;
        }
    }

    /** The workflow publishes the result of the action, so the last verdict needs no write of its own. */
    private static boolean isLastReview(List<String> reviewNames, String reviewName) {
        return reviewNames.getLast().equals(reviewName);
    }

    private SessionReport runReview(Issue issue, String reviewName, Path worktree, ReviewScope scope,
                                    List<IssueComment> ownerComments)
            throws AgentException, CredentialMismatchException {
        new FactoryFolder(resultFiles, worktree).deleteReviewResult(reviewName);
        String prompt = OwnerCommentsFence.appendForCheck(prompts.review(reviewName, issue, scope), ownerComments);
        return phaseRunner.runInNewSession(issue.number(), ActionType.REVIEWS, worktree, prompt, allowedTools,
                new CommandContext(CommandType.CHECK_SESSION, targetBranch, scope.reviewsApprovedTree()));
    }

    private static Verdict judge(ReviewResult result, String treeHash) {
        return result.verdict() == Verdict.APPROVE && isForThisTree(result, treeHash) ? Verdict.APPROVE
                : Verdict.REJECT;
    }

    /** The notes of a result for another tree are not about this change, so they are dropped. */
    private static boolean isForThisTree(ReviewResult result, String treeHash) {
        return !result.treeHash().isEmpty() && result.treeHash().equals(treeHash);
    }

    /** The agent gets the findings of all the reviews in one list, so each title tells its review. */
    private static Finding addReviewName(String reviewName, Finding finding) {
        return new Finding("The review " + reviewName + ": " + finding.title(), finding.detail());
    }

    private static List<Finding> describeRejection(ReviewResult result, String treeHash) {
        List<Finding> findings = new ArrayList<>(result.findings());
        if (!result.treeHash().equals(treeHash)) {
            findings.add(new Finding("the result is for another tree",
                    "The review must check the tree " + treeHash + "."));
        }
        if (findings.isEmpty()) {
            findings.add(new Finding("a reject with no finding", "The review gave no reason."));
        }
        return findings;
    }
}
