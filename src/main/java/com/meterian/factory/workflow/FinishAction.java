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
     * Publishes the start first, then cleans up. A feature factory also closes the sub-issue, because GitHub closes
     * it only when the change reaches the default branch. The label factory goes away last: after a failure, also of
     * the close, the issue keeps it, so the next poll runs this action again.
     */
    @Override
    public ActionResult run(Issue issue, IssueRecord record, Path worktree) {
        IssueRecord done = services.statusPublisher().publish(issue, record, record.withActionStarted());
        version.workspace().remove(worktree);
        services.ownerApproval().withdraw(record.issueNumber());
        closeSubIssue(record.issueNumber());
        services.gitHub().removeLabel(record.issueNumber(), FACTORY_LABEL);
        return ActionResult.stay(done);
    }

    private void closeSubIssue(int issueNumber) {
        if (services.configuration().feature().isPresent()) {
            services.gitHub().closeIssue(issueNumber);
        }
    }
}
