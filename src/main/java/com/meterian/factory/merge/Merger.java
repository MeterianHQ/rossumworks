package com.meterian.factory.merge;

import com.meterian.factory.build.BuildOutcome;
import com.meterian.factory.build.BuildRunner;
import com.meterian.factory.build.BuildSettings;
import com.meterian.factory.git.CloneLock;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.GitException;
import com.meterian.factory.git.RebaseOutcome;
import com.meterian.factory.github.CheckRunPage;
import com.meterian.factory.github.CheckRunsRefusedException;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.MergeOutcome;
import com.meterian.factory.ownership.OwnershipGuard;
import com.meterian.factory.state.IssueRecord;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Rebases the branch, builds again when the base moved, pushes through the gatekeeper, reads the required check
 * runs of the pushed commit, and squash merges a pull request whose base is the merge target. Only one issue of a
 * target merges at a time, and the base must not move between the rebase and the squash merge. A failure of GitHub
 * is transient: it leaves as a GitHubException, and the next poll runs the merge again.
 *
 * <p>The merger reads the check runs one time in each attempt. When a required check run is missing or not
 * complete, the result is not final, and the next poll tries again. A push that gives a new head ends the attempt
 * before the read. GitHub creates the check runs of a new commit some time after the push.
 */
public final class Merger {

    private static final String ORIGIN = "origin";
    private static final String GATEKEEPER = "gatekeeper";
    private static final int MERGE_ATTEMPTS = 3;
    private static final int BASE_MOVE_LIMIT = 3;

    private final Git git;
    private final GitHubClient gitHub;
    private final BuildRunner buildRunner;
    private final Path clone;
    private final Path gatekeeperDirectory;
    private final String mergeTargetBranch;
    private final BuildSettings build;
    private final Duration retryDelay;
    private final PushedCommitCheck pushedCommitCheck;
    private final ReviewedCommit reviewedCommit;
    private final OwnershipGuard ownershipGuard;
    private final List<String> requiredChecks;

    /** The attempt rebased the branch to a new head, or the head of the branch did not change. */
    private enum PushedHead { NEW, UNCHANGED }

    /**
     * @param clone             the clone of the repository, whose lock the merges share
     * @param mergeTargetBranch the merge target of the definition of the issues
     * @param build             the build of the definition of the issues, with the variables of the machine
     * @param ownershipGuard    the check that this factory still owns the issue before the push and the merge
     * @param requiredChecks    the names of the check runs that must pass. With no name, the merger reads no
     *                          check run.
     */
    public Merger(Git git, GitHubClient gitHub, BuildRunner buildRunner, Path clone, String mergeTargetBranch,
                  BuildSettings build, Path gatekeeperDirectory, Duration retryDelay,
                  OwnershipGuard ownershipGuard, List<String> requiredChecks) {
        this.ownershipGuard = ownershipGuard;
        this.requiredChecks = List.copyOf(requiredChecks);
        this.git = git;
        this.gitHub = gitHub;
        this.buildRunner = buildRunner;
        this.clone = clone;
        this.gatekeeperDirectory = gatekeeperDirectory;
        this.mergeTargetBranch = mergeTargetBranch;
        this.build = build;
        this.retryDelay = retryDelay;
        this.pushedCommitCheck = new PushedCommitCheck(git, gitHub, gatekeeperDirectory);
        this.reviewedCommit = new ReviewedCommit(git, clone, mergeTargetBranch);
    }

    public MergeResult merge(Path worktree, IssueRecord record) {
        if (record.pullRequestNumber().isEmpty()) {
            return new MergeResult.Failed("The issue has no pull request.");
        }
        int pullRequestNumber = record.pullRequestNumber().get();
        return MergeLock.run(clone, () -> mergeOrRestore(worktree, record, pullRequestNumber));
    }

    /**
     * A result that is not final, a transient failure, or a failure of the issue environment leaves the worktree on
     * the reviewed commit.
     */
    private MergeResult mergeOrRestore(Path worktree, IssueRecord record, int pullRequestNumber) {
        String commitBeforeTheMerge;
        try {
            commitBeforeTheMerge = perform("The read of the head commit", () -> git.headCommit(worktree));
        } catch (StepFailedException exception) {
            return new MergeResult.Failed(exception.getMessage());
        }
        try {
            MergeResult result = mergeOnAStableBase(worktree, record, pullRequestNumber);
            if (result instanceof MergeResult.Postponed || result instanceof MergeResult.NotForwarded
                    || result instanceof MergeResult.ChecksNotComplete) {
                reviewedCommit.restore(worktree, record, commitBeforeTheMerge);
            }
            return result;
        } catch (GitHubException | UncheckedIOException exception) {
            reviewedCommit.restore(worktree, record, commitBeforeTheMerge);
            throw exception;
        }
    }

    /** A base that moves before the squash merge starts the merge again from the rebase. */
    private MergeResult mergeOnAStableBase(Path worktree, IssueRecord record, int pullRequestNumber) {
        for (int attempt = 1; attempt <= BASE_MOVE_LIMIT; attempt++) {
            try {
                return rebaseAndMerge(worktree, record, pullRequestNumber);
            } catch (StepFailedException exception) {
                return new MergeResult.Failed(exception.getMessage());
            } catch (BaseMovedException moved) {
                // The next attempt fetches the new base and rebases on it.
            }
        }
        return new MergeResult.Postponed("The branch " + mergeTargetBranch + " moved " + BASE_MOVE_LIMIT
                + " times before the merge. The next poll tries again.");
    }

    private MergeResult rebaseAndMerge(Path worktree, IssueRecord record, int pullRequestNumber) {
        String upstreamCommit = fetchUpstreamCommit(worktree);
        RebaseOutcome outcome = perform("The rebase", () -> git.rebase(worktree, upstreamCommit));
        return switch (outcome) {
            case CONFLICT -> new MergeResult.NeedsFix("The branch has a conflict with " + mergeTargetBranch
                    + ". Rebase it and solve the conflict.");
            case REBASED -> buildAfterRebase(worktree, record, pullRequestNumber, upstreamCommit);
            case UP_TO_DATE -> record.builtTreeHash()
                    .map(builtTreeHash -> mergeUnchangedBranch(worktree, record, pullRequestNumber, builtTreeHash,
                            upstreamCommit))
                    .orElseGet(() -> new MergeResult.Failed("The record has no built tree hash."));
        };
    }

    /** The fetch writes refs/remotes/origin of the clone, which all worktrees share. */
    private String fetchUpstreamCommit(Path worktree) {
        return perform("The fetch of " + mergeTargetBranch, () -> CloneLock.run(clone, () -> {
            git.fetch(worktree, ORIGIN, mergeTargetBranch);
            return git.commitOf(worktree, ORIGIN + "/" + mergeTargetBranch);
        }));
    }

    private MergeResult buildAfterRebase(Path worktree, IssueRecord record, int pullRequestNumber,
                                         String upstreamCommit) {
        if (!isPatchIdUnchanged(worktree, record, upstreamCommit)) {
            return new MergeResult.NeedsNewReviews();
        }
        Optional<MergeResult> dirtyBeforeBuild = refuseUncommittedChanges(worktree);
        if (dirtyBeforeBuild.isPresent()) {
            return dirtyBeforeBuild.get();
        }
        String headCommit = perform("The read of the head commit", () -> git.headCommit(worktree));
        String treeHash = perform("The read of the tree hash", () -> git.treeHashOf(worktree, headCommit));
        BuildOutcome outcome = buildRunner.run(worktree, mergeTargetBranch, build);
        if (outcome.stopped()) {
            return new MergeResult.Postponed(outcome.outputTail());
        }
        if (!outcome.passed()) {
            return new MergeResult.NeedsFix(outcome.outputTail());
        }
        Optional<MergeResult> dirtyAfterBuild = refuseUncommittedChanges(worktree);
        if (dirtyAfterBuild.isPresent()) {
            return dirtyAfterBuild.get();
        }
        if (!perform("The read of the head commit", () -> git.headCommit(worktree)).equals(headCommit)) {
            return new MergeResult.Failed("The build changed the files.");
        }
        return pushAndSquashMerge(worktree, record, pullRequestNumber, headCommit, treeHash, upstreamCommit,
                PushedHead.NEW);
    }

    private MergeResult mergeUnchangedBranch(Path worktree, IssueRecord record, int pullRequestNumber,
                                             String builtTreeHash, String upstreamCommit) {
        Optional<MergeResult> dirty = refuseUncommittedChanges(worktree);
        if (dirty.isPresent()) {
            return dirty.get();
        }
        String headCommit = perform("The read of the head commit", () -> git.headCommit(worktree));
        String treeHash = perform("The read of the tree hash", () -> git.treeHashOf(worktree, headCommit));
        boolean isReviewed = record.reviewedTreeHash().filter(treeHash::equals).isPresent();
        if (!treeHash.equals(builtTreeHash) || !isReviewed) {
            return new MergeResult.Failed("The files differ from the built and reviewed tree.");
        }
        return pushAndSquashMerge(worktree, record, pullRequestNumber, headCommit, builtTreeHash, upstreamCommit,
                PushedHead.UNCHANGED);
    }

    private Optional<MergeResult> refuseUncommittedChanges(Path worktree) {
        if (perform("The check of the worktree", () -> git.hasUncommittedChanges(worktree))) {
            return Optional.of(new MergeResult.Failed("The worktree has changes that are not committed."));
        }
        return Optional.empty();
    }

    private boolean isPatchIdUnchanged(Path worktree, IssueRecord record, String upstreamCommit) {
        String patchId = perform("The read of the patch id", () -> git.patchId(worktree, upstreamCommit));
        return !patchId.isEmpty() && record.reviewedPatchId().equals(Optional.of(patchId));
    }

    private MergeResult pushAndSquashMerge(Path worktree, IssueRecord record, int pullRequestNumber,
                                           String headCommit, String builtTreeHash, String upstreamCommit,
                                           PushedHead pushedHead) {
        String branch = "factory/issue-" + record.issueNumber();
        ownershipGuard.verifyStillOwner(record.issueNumber());
        if (!isBranchHeadInTheGatekeeper(headCommit, branch)) {
            perform("The push to the gatekeeper", () -> {
                git.pushCommit(worktree, GATEKEEPER, headCommit, branch);
                return null;
            });
        }
        if (!pushedCommitCheck.isOnGitHub(pullRequestNumber, headCommit, branch)) {
            return new MergeResult.NotForwarded(headCommit, builtTreeHash);
        }
        if (!requiredChecks.isEmpty() && pushedHead == PushedHead.NEW) {
            return new MergeResult.AwaitsCheckRuns(headCommit, builtTreeHash);
        }
        Optional<MergeResult> refusal = findRefusalOfRequiredChecks(headCommit);
        if (refusal.isPresent()) {
            return refusal.get();
        }
        for (int attempt = 1; attempt <= MERGE_ATTEMPTS; attempt++) {
            verifyBaseDidNotMove(worktree, upstreamCommit);
            ownershipGuard.verifyStillOwner(record.issueNumber());
            Optional<MergeResult> wrongBase = findRefusalOfTheBase(pullRequestNumber);
            if (wrongBase.isPresent()) {
                return wrongBase.get();
            }
            MergeOutcome outcome = gitHub.squashMerge(pullRequestNumber, headCommit);
            if (outcome == MergeOutcome.MERGED) {
                Optional<String> mergeCommit = gitHub.mergeCommit(pullRequestNumber);
                return new MergeResult.Merged(builtTreeHash, mergeCommit,
                        describeMergedTree(mergeCommit, builtTreeHash));
            }
            if (outcome == MergeOutcome.HEAD_CHANGED) {
                throw new GitHubException("GitHub has another head for the pull request #" + pullRequestNumber + ".");
            }
            if (attempt < MERGE_ATTEMPTS && !waitForRetry()) {
                return new MergeResult.Failed("The wait for the merge was interrupted.");
            }
        }
        throw new GitHubException("GitHub refuses the merge of the pull request #" + pullRequestNumber + ".");
    }

    /** A branch that already points at the commit needs no push, for example in a wait for check runs. */
    private boolean isBranchHeadInTheGatekeeper(String headCommit, String branch) {
        try {
            return git.commitOf(gatekeeperDirectory, "refs/heads/" + branch).equals(headCommit);
        } catch (GitException missingBranch) {
            return false;
        }
    }

    /**
     * Reads the check runs of the commit that the squash merge takes. With no required check, it reads nothing. A
     * read that GitHub always refuses stops the merge, because a new attempt gets the same answer.
     */
    private Optional<MergeResult> findRefusalOfRequiredChecks(String headCommit) {
        if (requiredChecks.isEmpty()) {
            return Optional.empty();
        }
        CheckRunPage page;
        try {
            page = gitHub.checkRuns(headCommit);
        } catch (CheckRunsRefusedException exception) {
            return Optional.of(new MergeResult.ChecksFailed("GitHub refuses the read of the check runs with the"
                    + " answer " + exception.statusCode() + ". The token of the worker needs the permission"
                    + " Checks: read"));
        }
        GitHubChecks checks = GitHubChecks.evaluate(page, requiredChecks);
        return switch (checks) {
            case GitHubChecks.Passed passed -> Optional.empty();
            case GitHubChecks.NotComplete notComplete ->
                    Optional.of(new MergeResult.ChecksNotComplete(headCommit, notComplete.waitingNames(),
                            notComplete.pageLimitText()));
            case GitHubChecks.Failed failed -> Optional.of(new MergeResult.ChecksFailed(failed.describe()));
        };
    }

    /** A person can change the base of the pull request, so each attempt reads it again. */
    private Optional<MergeResult> findRefusalOfTheBase(int pullRequestNumber) {
        String base = gitHub.pullRequestBase(pullRequestNumber);
        if (base.equals(mergeTargetBranch)) {
            return Optional.empty();
        }
        return Optional.of(new MergeResult.Failed("The pull request #" + pullRequestNumber + " goes to the branch "
                + base + ", and not to the target branch " + mergeTargetBranch + ". Change the base of the pull request"
                + " to " + mergeTargetBranch + " on GitHub, and then push Continue."));
    }

    private void verifyBaseDidNotMove(Path worktree, String upstreamCommit) {
        if (!fetchUpstreamCommit(worktree).equals(upstreamCommit)) {
            throw new BaseMovedException();
        }
    }

    /** The merge is done, so a failure here must not become a failed merge. */
    private Optional<String> describeMergedTree(Optional<String> mergeCommit, String builtTreeHash) {
        return mergeCommit.flatMap(gitHub::findCommitTree)
                .filter(mergedTreeHash -> !mergedTreeHash.equals(builtTreeHash))
                .map(mergedTreeHash -> "The tree on " + mergeTargetBranch
                        + " after the merge differs from the built tree.");
    }

    private boolean waitForRetry() {
        try {
            Thread.sleep(retryDelay);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** A GitHubException is transient and leaves: the next poll runs the merge-gate action again. */
    private <T> T perform(String stepName, Supplier<T> step) {
        try {
            return step.get();
        } catch (GitException exception) {
            throw new StepFailedException(stepName + " failed: " + exception.getMessage());
        }
    }

    /** A step failed with a Git exception. */
    private static final class StepFailedException extends RuntimeException {
        StepFailedException(String message) {
            super(message);
        }
    }

    /** The merge target moved after the rebase. The merge must start again from the rebase. */
    private static final class BaseMovedException extends RuntimeException {
        BaseMovedException() {
            super(null, null, false, false);
        }
    }
}
