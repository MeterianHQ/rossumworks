package com.meterian.factory.workflow;

import com.meterian.factory.github.Issue;
import com.meterian.factory.github.RequestLabels;
import com.meterian.factory.state.IssueRecord;
import java.nio.file.Path;

final class FinishAction implements Action {

    private static final String FACTORY_LABEL = RequestLabels.FACTORY;
    private static final String CLOSED_NOTE = "The factory closed the issue after the merge.";
    private static final String MERGED_ALREADY_NOTE = "The change of this issue is merged already, so the factory"
            + " does no more work on it. Create a new issue for more work.";

    private final ActionServices services;
    private final VersionServices version;

    FinishAction(ActionServices services, VersionServices version) {
        this.services = services;
        this.version = version;
    }

    /**
     * Publishes the start first, then cleans up. It also closes a sub-issue that a feature factory started, because
     * GitHub closes it only when the change reaches the default branch. The record tells it, so a normal factory also
     * closes a merged sub-issue after the end of the feature. The label factory goes away last: after a failure, also
     * of the close, the issue keeps it, so the next poll runs this action again. The note of the close is on GitHub
     * before that, so an issue that a person opens again stays open.
     */
    @Override
    public ActionResult run(Issue issue, IssueRecord record, Path worktree) {
        IssueRecord done = services.statusPublisher().publish(issue, record, record.withActionStarted());
        version.workspace().remove(worktree);
        services.ownerApproval().withdraw(record.issueNumber());
        IssueRecord ended = done.feature().isPresent() ? closeSubIssueOnce(issue, done) : done;
        services.gitHub().removeLabel(record.issueNumber(), FACTORY_LABEL);
        return ActionResult.stay(ended);
    }

    private IssueRecord closeSubIssueOnce(Issue issue, IssueRecord done) {
        if (done.notes().contains(CLOSED_NOTE)) {
            return refuseMoreWorkOnAnOpenIssue(issue, done);
        }
        services.gitHub().closeIssue(done.issueNumber());
        return services.statusPublisher().publish(issue, done, done.withNewestNote(CLOSED_NOTE));
    }

    /** A poll with an outdated list runs this action again on a closed issue. No person opened that issue again. */
    private IssueRecord refuseMoreWorkOnAnOpenIssue(Issue issue, IssueRecord done) {
        if (services.gitHub().isClosed(done.issueNumber())) {
            return done;
        }
        return services.statusPublisher().publish(issue, done, done.withNewestNote(MERGED_ALREADY_NOTE));
    }
}
