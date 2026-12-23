package com.meterian.factory.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.IssueKind;
import com.meterian.factory.github.MergeOutcome;
import com.meterian.factory.github.PullRequest;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FakeGitHubClientTest {

    private final FakeGitHubClient github = new FakeGitHubClient();

    @Test
    void assignByRecordsTheAssigneeAndTheEvent() {
        github.addIssue(1, "T", "B");

        github.assignBy(1, "alice");

        assertThat(github.issue(1).assignees()).isEqualTo(Set.of("alice"));
        assertThat(github.assignmentEvents(1)).hasSize(1);
        assertThat(github.assignmentEvents(1).get(0).assignee()).isEqualTo("alice");
    }

    @Test
    void ignoredAssigneeLeavesTheIssueUnassigned() {
        github.addIssue(1, "T", "B");
        github.ignoreTheAssignees();

        github.addAssignee(1, "worker");

        assertThat(github.assigneesOf(1)).isEmpty();
    }

    @Test
    void closesThePullRequestAfterAMerge() {
        PullRequest pullRequest = github.createPullRequest("factory/issue-7", "main", "T", "B");

        assertThat(github.squashMerge(pullRequest.number(), "sha")).isEqualTo(MergeOutcome.MERGED);

        assertThat(github.openPullRequest("factory/issue-7")).isEmpty();
        assertThat(github.pullRequests()).containsExactly(pullRequest);
    }

    @Test
    void keepsThePullRequestOpenWhenItIsNotMergeable() {
        PullRequest pullRequest = github.createPullRequest("factory/issue-7", "main", "T", "B");
        github.queueMergeOutcomes(MergeOutcome.NOT_MERGEABLE);

        github.squashMerge(pullRequest.number(), "sha");

        assertThat(github.openPullRequest("factory/issue-7")).contains(pullRequest);
    }

    @Test
    void addAssigneeKeepsTheLogin() {
        github.addIssue(5, "T", "B");

        github.addAssignee(5, "owner");

        assertThat(github.assigneesOf(5)).containsExactly("owner");
    }

    @Test
    void setsTheColumnAsALabel() {
        github.addIssue(4, "T", "B");
        github.addLabel(4, "factory:is:queued");
        github.addLabel(4, "bug");

        github.setColumn(github.issue(4), "in-review");

        assertThat(github.labelsOf(4)).containsExactlyInAnyOrder("factory:is:in-review", "bug");
        assertThat(github.columnOf(4)).contains("in-review");
    }

    @Test
    void removesTheOldStatusLabelAndCreatesTheLabelOfANewColumnOnce() {
        github.addIssue(4, "T", "B");
        github.addLabel(4, "factory:status:queued");

        github.setColumn(github.issue(4), "needs-me");
        github.setColumn(github.issue(4), "needs-me");

        assertThat(github.labelsOf(4)).containsExactly("factory:is:needs-me");
        assertThat(github.createdLabels()).containsExactly("factory:is:needs-me");
    }

    @Test
    void keepsOnlyOneColumnLabel() {
        github.addIssue(4, "T", "B");
        github.addLabel(4, "factory:is:queued");
        github.addLabel(4, "factory:is:blocked");

        github.setColumn(github.issue(4), "done");

        assertThat(github.columnLabelsOf(4)).containsExactly("factory:is:done");
    }

    @Test
    void addsNothingWhenTheColumnIsAlreadySet() {
        github.addIssue(4, "T", "B");
        github.addLabel(4, "factory:is:done");

        github.setColumn(github.issue(4), "done");

        assertThat(github.columnLabelsOf(4)).containsExactly("factory:is:done");
    }

    @Test
    void givesNoColumnWhenThereIsNoColumnLabel() {
        github.addIssue(4, "T", "B");

        assertThat(github.columnOf(4)).isEmpty();
    }

    @Test
    void givesNoColumnWhenThereAreTwoColumnLabels() {
        github.addIssue(4, "T", "B");
        github.addLabel(4, "factory:is:queued");
        github.addLabel(4, "factory:is:done");

        assertThat(github.columnOf(4)).isEmpty();
        assertThat(github.columnLabelsOf(4)).containsExactlyInAnyOrder("factory:is:queued", "factory:is:done");
    }

    @Test
    void editsTheBodyOfAPullRequest() {
        PullRequest pullRequest = github.createPullRequest("factory/issue-7", "main", "T", "B");

        github.editPullRequestBody(pullRequest.number(), "New");

        assertThat(github.openPullRequest("factory/issue-7").orElseThrow().body()).isEqualTo("New");
        assertThat(github.editedPullRequestBodies()).containsExactly("New");
    }

    @Test
    void givesTheParentOfASubIssue() {
        github.addIssue(7, "T", "B");

        github.setParent(7, 170);

        assertThat(github.issue(7).parentNumber()).contains(170);
        github.removeParent(7);
        assertThat(github.issue(7).parentNumber()).isEmpty();
    }

    @Test
    void findsTheKindOfAnIssue() {
        github.addIssue(1, "T", "B");
        github.addIssue(2, "T", "B");
        github.closeIssueByAPerson(2);
        PullRequest pullRequest = github.createPullRequest("factory/issue-1", "main", "T", "B");

        assertThat(github.findIssueKind(1)).isEqualTo(IssueKind.OPEN_ISSUE);
        assertThat(github.findIssueKind(2)).isEqualTo(IssueKind.CLOSED_ISSUE);
        assertThat(github.findIssueKind(pullRequest.number())).isEqualTo(IssueKind.PULL_REQUEST);
        assertThat(github.findIssueKind(99)).isEqualTo(IssueKind.MISSING);
    }

    @Test
    void recordsOnlyTheCloseOfTheFactory() {
        github.addIssue(1, "T", "B");
        github.addIssue(2, "T", "B");

        github.closeIssueByAPerson(1);
        github.closeIssue(2);

        assertThat(github.isClosed(1)).isTrue();
        assertThat(github.isClosed(2)).isTrue();
        assertThat(github.closedByTheFactory()).containsExactly(2);
    }

    @Test
    void reopensAnIssue() {
        github.addIssue(1, "T", "B");
        github.closeIssueByAPerson(1);

        github.reopenIssue(1);

        assertThat(github.isClosed(1)).isFalse();
    }

    @Test
    void failsOnlyTheNextClose() {
        github.addIssue(1, "T", "B");
        github.failTheNextClose();

        assertThatThrownBy(() -> github.closeIssue(1)).isInstanceOf(GitHubException.class);
        assertThat(github.isClosed(1)).isFalse();
        github.closeIssue(1);
        assertThat(github.closedByTheFactory()).containsExactly(1);
    }

    @Test
    void createsABranchOnce() {
        assertThat(github.createBranch("feature/isolation", "abc123")).isTrue();
        assertThat(github.createBranch("feature/isolation", "def456")).isFalse();

        assertThat(github.findBranchHead("feature/isolation")).contains("abc123");
        assertThat(github.createdBranches()).containsExactly(entry("feature/isolation", "abc123"));
    }

    @Test
    void refusesTheCreationOfABranch() {
        github.refuseTheBranchCreation();

        assertThat(github.createBranch("feature/isolation", "abc123")).isFalse();
        assertThat(github.findBranchHead("feature/isolation")).isEmpty();
        assertThat(github.createdBranches()).isEmpty();
    }

    @Test
    void createsABranchInTheRepository(@TempDir Path directory) {
        Path origin = TemporaryRepository.createBare(directory.resolve("origin.git"));
        Path clone = TemporaryRepository.createClone(origin, directory.resolve("clone"));
        String commit = TemporaryRepository.run(clone, "rev-parse", "HEAD");
        github.readPullRequestHeadsFrom(origin);

        assertThat(github.createBranch("feature/isolation", commit)).isTrue();

        assertThat(TemporaryRepository.run(origin, "rev-parse", "refs/heads/feature/isolation")).isEqualTo(commit);
        assertThat(github.findBranchHead("feature/isolation")).contains(commit);
        assertThat(github.createBranch("feature/isolation", commit)).isFalse();
    }

    @Test
    void refusesABranchNameThatGitRefuses(@TempDir Path directory) {
        Path origin = TemporaryRepository.createBare(directory.resolve("origin.git"));
        Path clone = TemporaryRepository.createClone(origin, directory.resolve("clone"));
        github.readPullRequestHeadsFrom(origin);

        assertThat(github.createBranch("feature..isolation", TemporaryRepository.run(clone, "rev-parse", "HEAD")))
                .isFalse();
        assertThat(github.createdBranches()).isEmpty();
    }

    @Test
    void givesTheBaseOfAPullRequest() {
        PullRequest pullRequest = github.createPullRequest("factory/issue-7", "main", "T", "B");
        assertThat(github.pullRequestBase(pullRequest.number())).isEqualTo("main");

        github.changeBaseByAPerson(pullRequest.number(), "feature/isolation");

        assertThat(github.pullRequestBase(pullRequest.number())).isEqualTo("feature/isolation");
    }
}
