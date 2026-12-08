package com.meterian.factory.merge;

import java.util.List;
import java.util.Optional;

/** The result of the merge steps. */
public sealed interface MergeResult {

    /**
     * The pull request is merged.
     *
     * @param builtTreeHash the tree hash that the last build checked
     * @param mergeCommit   the merge commit on GitHub. Empty when GitHub sends no merge commit
     * @param note          a sentence when the tree on the merge target after the merge is not the built tree
     */
    record Merged(String builtTreeHash, Optional<String> mergeCommit, Optional<String> note) implements MergeResult {
    }

    /** The rebase changed the diff. The reviews do not apply to the new diff. */
    record NeedsNewReviews() implements MergeResult {
    }

    /** The agent must fix the findings, for example a conflict or a failed build. */
    record NeedsFix(String findings) implements MergeResult {
    }

    /** The merge did not happen for a reason that can go away. The next poll runs the merge again. */
    record Postponed(String reason) implements MergeResult {
    }

    /** GitHub does not show the pushed commit, also after a new forward from the gatekeeper. */
    record NotForwarded(String pushedCommit, String pushedTree) implements MergeResult {
    }

    /** The required check runs of the pushed commit refuse the merge, for example a failed check run. */
    record ChecksFailed(String reason) implements MergeResult {
    }

    /**
     * One or more required check runs of the commit are missing or not complete. The next poll reads them again.
     *
     * @param commit        the commit that the squash merge takes
     * @param waitingNames  the required names that are missing or not complete
     * @param pageLimitText a sentence when a missing check run can be after the first answer of GitHub
     */
    record ChecksNotComplete(String commit, List<String> waitingNames, Optional<String> pageLimitText)
            implements MergeResult {

        public ChecksNotComplete {
            waitingNames = List.copyOf(waitingNames);
        }
    }

    /**
     * The merger pushed a new head after a rebase and a passed build. GitHub creates its check runs later, so the
     * next poll reads them. The worktree stays on the pushed commit.
     */
    record AwaitsCheckRuns(String pushedCommit, String builtTreeHash) implements MergeResult {
    }

    /** A step failed. The change does not merge. */
    record Failed(String reason) implements MergeResult {
    }
}
