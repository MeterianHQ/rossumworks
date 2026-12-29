package com.meterian.factory.workflow;

import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.events.WorkerEvents;
import com.meterian.factory.git.Git;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.Issue;
import com.meterian.factory.github.PullRequest;
import com.meterian.factory.merge.PushedCommitCheck;
import com.meterian.factory.ownership.OwnershipGuard;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** Pushes the built commit through the gatekeeper, opens or finds the pull request, and checks GitHub. */
final class PullRequestPublisher {

    private final GitHubClient gitHub;
    private final Git git;
    private final String mergeTargetBranch;
    private final PushedCommitCheck pushedCommitCheck;
    private final OwnershipGuard ownershipGuard;
    private final WorkerEvents events;
    private final ResultFiles resultFiles;

    PullRequestPublisher(GitHubClient gitHub, Git git, String mergeTargetBranch, Path gatekeeperDirectory,
                         OwnershipGuard ownershipGuard, WorkerEvents events, ResultFiles resultFiles) {
        this.resultFiles = resultFiles;
        this.gitHub = gitHub;
        this.git = git;
        this.mergeTargetBranch = mergeTargetBranch;
        this.ownershipGuard = ownershipGuard;
        this.events = events;
        this.pushedCommitCheck = new PushedCommitCheck(git, gitHub, gatekeeperDirectory);
    }

    /** The pull request, and if GitHub shows the pushed commit as its head. A lost forward has no new pull request. */
    record PublishedBranch(Optional<PullRequest> pullRequest, boolean isOnGitHub) {
    }

    PublishedBranch publish(Issue issue, Path worktree, String headCommit) {
        String branch = WorkspaceLayout.branch(issue.number());
        ownershipGuard.verifyStillOwner(issue.number());
        git.pushCommit(worktree, IssueWorkspace.GATEKEEPER_REMOTE, headCommit, branch);
        Optional<PullRequest> open = gitHub.openPullRequest(branch);
        if (open.isEmpty() && !pushedCommitCheck.isBranchOnGitHub(headCommit, branch)) {
            return new PublishedBranch(Optional.empty(), false);
        }
        PullRequest pullRequest = open
                .map(existing -> updateBody(existing, issue, worktree))
                .orElseGet(() -> createPullRequest(issue, branch, worktree));
        boolean isOnGitHub = pushedCommitCheck.isOnGitHub(pullRequest.number(), headCommit, branch);
        return new PublishedBranch(Optional.of(pullRequest), isOnGitHub);
    }

    /** Writes the notes of the last review round into the body of the open pull request, when the body changes. */
    void publishReviewNotes(Issue issue, List<ReviewNote> notes) {
        editOpenPullRequest(issue, body -> PullRequestDescription.withReviewNotes(body, notes));
    }

    /** Writes the answers of the agent into the body of the open pull request. No answers remove the old answers. */
    void publishRetrospective(Issue issue, Optional<String> answers) {
        editOpenPullRequest(issue, body -> PullRequestDescription.withRetrospective(body, answers));
    }

    private void editOpenPullRequest(Issue issue, UnaryOperator<String> editBody) {
        gitHub.openPullRequest(WorkspaceLayout.branch(issue.number())).ifPresent(pullRequest -> {
            String body = editBody.apply(pullRequest.body());
            if (!body.equals(pullRequest.body())) {
                ownershipGuard.verifyStillOwner(issue.number());
                gitHub.editPullRequestBody(pullRequest.number(), body);
            }
        });
    }

    private PullRequest createPullRequest(Issue issue, String branch, Path worktree) {
        String body = PullRequestDescription.bodyFor(issue.number(), resultFiles, worktree);
        PullRequest pullRequest =
                gitHub.createPullRequest(branch, mergeTargetBranch, ChangeTitle.describe(issue), body);
        events.writePullRequestOpen(issue.number(), pullRequest.url());
        return pullRequest;
    }

    /** A missing or empty description keeps the last description in the body. */
    private PullRequest updateBody(PullRequest pullRequest, Issue issue, Path worktree) {
        String body = PullRequestDescription.bodyIfDescribed(issue.number(), resultFiles, worktree)
                .orElse(pullRequest.body());
        if (pullRequest.body().equals(body)) {
            return pullRequest;
        }
        ownershipGuard.verifyStillOwner(issue.number());
        gitHub.editPullRequestBody(pullRequest.number(), body);
        return new PullRequest(pullRequest.number(), pullRequest.url(), pullRequest.headBranch(), body);
    }
}
