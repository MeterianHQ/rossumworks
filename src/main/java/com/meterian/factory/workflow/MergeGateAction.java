package com.meterian.factory.workflow;

import com.meterian.factory.definition.ActionDefinition;
import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.definition.MergeMode;
import com.meterian.factory.definition.StateDefinition;
import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.GitHubRateLimitException;
import com.meterian.factory.github.Issue;
import com.meterian.factory.merge.MergeChecks;
import com.meterian.factory.merge.MergeDecision;
import com.meterian.factory.merge.MergeGate;
import com.meterian.factory.merge.MergeResult;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.IssueRecord;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

final class MergeGateAction implements Action {

    static final String NEEDS_APPROVAL_NOTE = "The merge needs approval.";
    static final String MERGED_NOTE = "The pull request is merged.";
    static final String FACTORY_CHANGE_NOTE =
            "The pull request changes the folder .factory. The merge needs approval.";
    static final String CHECK_RUN_WAIT_NOTE = "The merge waits for the required check runs: ";
    /** The maximum time of a job of GitHub Actions, so that a real build always ends before the limit. */
    static final Duration CHECK_RUN_WAIT_LIMIT = Duration.ofHours(6);
    private static final String DEFINITION_FOLDER = ".factory";

    private final ActionServices services;
    private final VersionServices version;
    private final FactoryDefinition definition;

    MergeGateAction(ActionServices services, VersionServices version, FactoryDefinition definition) {
        this.services = services;
        this.version = version;
        this.definition = definition;
    }

    /** The note of a wait for check runs goes away at each run. Only a run that still waits writes it again. */
    @Override
    public ActionResult run(Issue issue, IssueRecord recordOfTheLastRun, Path worktree) {
        IssueRecord record = recordOfTheLastRun.withoutNotesStartingWith(CHECK_RUN_WAIT_NOTE);
        if (isMergedOnGitHub(record)) {
            reportMerge(record, readMergeCommit(record));
            return ActionResult.endWith(
                    record.withNote(MERGED_NOTE).withBuiltTree(services.git().treeHash(worktree)), "merged");
        }
        version.reviewedCommit().restoreRebasedHead(worktree, record);
        String currentTreeHash = services.git().treeHash(worktree);
        boolean isApproved = services.ownerApproval().isGiven(issue) || isApprovedForTree(record, currentTreeHash);
        boolean questionOpen = new FactoryFolder(services.environment().resultFiles(), worktree).hasQuestion();
        if (!isApproved && changesDefinitionFolder(worktree)) {
            return ActionResult.endWithReason(record, "factory-changed", FACTORY_CHANGE_NOTE);
        }
        MergeDecision decision = MergeGate.decide(record, currentTreeHash, questionOpen, isApproved,
                findMergeMode(), findChecks());
        return switch (decision) {
            case MergeDecision.NeedsOwner needsOwner ->
                    ActionResult.endWithReason(record, "needs-approval", NEEDS_APPROVAL_NOTE);
            case MergeDecision.Refused refused ->
                    ActionResult.block(record, "The merge gate refuses: " + refused.reason() + ".");
            case MergeDecision.Automatic automatic -> mergePullRequest(issue, record, worktree);
            case MergeDecision.Approved approved -> mergePullRequest(issue, record, worktree);
        };
    }

    private boolean isApprovedForTree(IssueRecord record, String currentTreeHash) {
        return !currentTreeHash.isBlank() && record.approvedTree().filter(currentTreeHash::equals).isPresent();
    }

    private MergeMode findMergeMode() {
        return definition.workflow().findStateWithAction(ActionType.MERGE_GATE)
                .flatMap(StateDefinition::action)
                .map(ActionDefinition::mergeMode)
                .orElse(MergeMode.RISK);
    }

    /** A workflow without a reviews state has no review checks. The loader refuses a merge gate without a build state. */
    private MergeChecks findChecks() {
        boolean hasReviews = definition.workflow().findStateWithAction(ActionType.REVIEWS).isPresent();
        boolean hasBuild = definition.workflow().findStateWithAction(ActionType.BUILD).isPresent();
        return new MergeChecks(hasReviews ? version.prompts().reviewNames() : List.of(), hasBuild);
    }

    private ActionResult mergePullRequest(Issue issue, IssueRecord record, Path worktree) {
        MergeResult result = version.merger().merge(worktree, record);
        return switch (result) {
            case MergeResult.Merged merged -> {
                reportMerge(record, merged.mergeCommit());
                yield ActionResult.endWith(withMergedNotes(record, merged)
                        .withoutFailedForwardChecks().withBuiltTree(merged.builtTreeHash()), "merged");
            }
            case MergeResult.NeedsNewReviews needsNewReviews ->
                    ActionResult.endWith(record.withoutReviews(), "needs-new-reviews");
            case MergeResult.NeedsFix needsFix -> openMergeForTheFix(record, worktree, needsFix);
            case MergeResult.ChecksFailed checksFailed ->
                    ActionResult.block(record, "The merge gate refuses: " + checksFailed.reason() + ".");
            case MergeResult.ChecksNotComplete checksNotComplete -> waitForCheckRuns(record, checksNotComplete);
            case MergeResult.Failed failed -> ActionResult.block(record, "The merge failed: " + failed.reason());
            case MergeResult.Postponed postponed -> ActionResult.stay(record);
            case MergeResult.AwaitsCheckRuns awaitsCheckRuns -> ActionResult.stay(withWaitNote(
                    record.withRebasedCommit(awaitsCheckRuns.pushedCommit(), awaitsCheckRuns.builtTreeHash()),
                    definition.requiredChecks(), Optional.empty()));
            case MergeResult.NotForwarded notForwarded -> services.forwardCheckFailure().count(
                    issue, record, record, notForwarded.pushedCommit(), notForwarded.pushedTree());
        };
    }

    /**
     * A wrong name in merge.required-checks, or a workflow of GitHub that does not run on the branch, gives a check
     * run that never comes. So a wait on the same commit ends with a block after the limit.
     */
    private ActionResult waitForCheckRuns(IssueRecord record, MergeResult.ChecksNotComplete checksNotComplete) {
        Instant now = services.clock().instant();
        IssueRecord waiting = record.withCheckRunWait(checksNotComplete.commit(), now);
        if (waiting.checkRunWait().orElseThrow().isLongerThan(CHECK_RUN_WAIT_LIMIT, now)) {
            return ActionResult.block(waiting, "The merge gate refuses: the required check runs "
                    + String.join(", ", checksNotComplete.waitingNames()) + " of the commit "
                    + checksNotComplete.commit() + " are missing or not complete after "
                    + CHECK_RUN_WAIT_LIMIT.toHours() + " hours."
                    + checksNotComplete.pageLimitText().map(text -> " " + text).orElse(""));
        }
        return ActionResult.stay(withWaitNote(waiting, checksNotComplete.waitingNames(),
                checksNotComplete.pageLimitText()));
    }

    /** The wait note is the newest note, so that the card shows why the merge waits. */
    private static IssueRecord withWaitNote(IssueRecord record, List<String> waitingNames,
                                            Optional<String> pageLimitText) {
        return record.withNewestNote(CHECK_RUN_WAIT_NOTE + String.join(", ", waitingNames) + "."
                + pageLimitText.map(text -> " " + text).orElse(""));
    }

    /** A note of the merger comes after the merged note, so that the card shows the problem. */
    private static IssueRecord withMergedNotes(IssueRecord record, MergeResult.Merged merged) {
        IssueRecord withMergedNote = record.withNote(MERGED_NOTE);
        return merged.note().map(withMergedNote::withNote).orElse(withMergedNote);
    }

    /** Opens a merge with the target in the worktree, so that the agent solves a conflict in the files. */
    private ActionResult openMergeForTheFix(IssueRecord record, Path worktree, MergeResult.NeedsFix needsFix) {
        ConflictResolution.OpenedMerge openedMerge = version.conflictResolution().openMerge(worktree, needsFix);
        IssueRecord withConflict = record.withConflictedPaths(openedMerge.conflictedPaths());
        return ActionResult.endWithFindings(withConflict, "conflict", List.of(openedMerge.finding()));
    }

    private boolean changesDefinitionFolder(Path worktree) {
        return services.git().changesPath(worktree, version.mergeTargetReference(), DEFINITION_FOLDER);
    }

    /**
     * The merge is final, so a failure to read the merge commit only leaves the commit out of the event. The rate
     * limit leaves the action, so that the worker waits for the reset. The next run finds the merge on GitHub again.
     */
    private Optional<String> readMergeCommit(IssueRecord record) {
        try {
            return services.gitHub().mergeCommit(record.pullRequestNumber().orElseThrow());
        } catch (GitHubRateLimitException exception) {
            throw exception;
        } catch (GitHubException exception) {
            return Optional.empty();
        }
    }

    private void reportMerge(IssueRecord record, Optional<String> mergeCommit) {
        int pullRequestNumber = record.pullRequestNumber().orElseThrow();
        String url = "https://github.com/" + services.configuration().repository().fullName() + "/pull/"
                + pullRequestNumber;
        services.events().writePullRequestMerge(record.issueNumber(), url, mergeCommit);
    }

    private boolean isMergedOnGitHub(IssueRecord record) {
        return record.pullRequestNumber().map(services.gitHub()::isMerged).orElse(false);
    }
}
