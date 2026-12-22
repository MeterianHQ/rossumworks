package com.meterian.factory.workflow;

import com.meterian.factory.github.Issue;
import com.meterian.factory.github.RequestLabels;
import com.meterian.factory.state.IssueRecord;
import java.nio.file.Path;

final class FinishAction implements Action {

    private static final String FACTORY_LABEL = RequestLabels.FACTORY;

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
     * of the close, the issue keeps it, so the next poll runs this action again.
     */
    @Override
    public ActionResult run(Issue issue, IssueRecord record, Path worktree) {
        IssueRecord done = services.statusPublisher().publish(issue, record, record.withActionStarted());
        version.workspace().remove(worktree);
        services.ownerApproval().withdraw(record.issueNumber());
        closeSubIssue(record);
        services.gitHub().removeLabel(record.issueNumber(), FACTORY_LABEL);
        return ActionResult.stay(done);
    }

    private void closeSubIssue(IssueRecord record) {
        if (record.feature().isPresent()) {
            services.gitHub().closeIssue(record.issueNumber());
        }
    }
}
