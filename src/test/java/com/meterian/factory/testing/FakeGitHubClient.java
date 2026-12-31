package com.meterian.factory.testing;

import com.meterian.factory.git.GitException;
import com.meterian.factory.github.AssignmentEvent;
import com.meterian.factory.github.CheckRun;
import com.meterian.factory.github.CheckRunPage;
import com.meterian.factory.github.CheckRunsRefusedException;
import com.meterian.factory.github.GitHubAccount;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.GitHubException;
import com.meterian.factory.github.GitHubRateLimitException;
import com.meterian.factory.github.Issue;
import com.meterian.factory.github.IssueComment;
import com.meterian.factory.github.IssueKind;
import com.meterian.factory.github.MergeOutcome;
import com.meterian.factory.github.PullRequest;
import com.meterian.factory.state.StageLabels;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** An in-memory GitHub for the workflow tests. All methods are thread safe. */
public final class FakeGitHubClient implements GitHubClient {

    private final Map<Integer, Issue> issues = new TreeMap<>();
    private final Map<Integer, Set<String>> labels = new TreeMap<>();
    private final Set<Integer> closedIssues = new HashSet<>();
    private final List<Integer> closedByTheFactory = new ArrayList<>();
    private final Map<Integer, Integer> parents = new TreeMap<>();
    private final Map<String, String> createdBranches = new TreeMap<>();
    private boolean refusesTheBranchCreation;
    private boolean failsTheNextClose;
    private final Map<Integer, Set<String>> assignees = new TreeMap<>();
    private final Map<Integer, List<AssignmentEvent>> assignmentEventsByIssue = new TreeMap<>();
    private final Set<String> createdLabels = new LinkedHashSet<>();
    private final Map<Integer, List<IssueComment>> commentsByIssue = new TreeMap<>();
    private final List<PullRequest> pullRequests = new ArrayList<>();
    private final Set<Integer> mergedPullRequests = new HashSet<>();
    private final Set<Integer> closedPullRequests = new HashSet<>();
    private final Deque<MergeOutcome> mergeOutcomes = new ArrayDeque<>();
    private final List<Integer> squashMergeCalls = new ArrayList<>();
    private final List<String> squashMergeShas = new ArrayList<>();
    private final Map<Integer, String> baseBranches = new TreeMap<>();
    private final Map<String, String> mergeCommitTrees = new TreeMap<>();
    private final Map<String, String> branchHeads = new TreeMap<>();
    private final Map<String, CheckRunPage> checkRunsByCommit = new TreeMap<>();
    private final List<String> checkRunReads = new ArrayList<>();
    private CheckRunPage checkRunsOfEachCommit = new CheckRunPage(0, List.of());
    private Instant checkRunsRateLimitReset;
    private Instant mergeCommitRateLimitReset;
    private int mergeCommitReads;
    private Integer checkRunsRefusalStatus;
    private SquashMergeSimulation squashMergeSimulation;
    private Path pullRequestRepository;
    private boolean failsTheNextSquashMergeAfterTheMerge;
    private boolean answersAnOldPullRequestHead;
    private String authenticatedLogin = "factory-bot";
    private long nextCommentId = 1000;
    private final Set<String> loginsWithWriteAccess = new HashSet<>();
    private long nextAssignmentEventId = 1;
    private int assignmentEventReads;
    private final Map<Integer, Integer> commentReadsByIssue = new TreeMap<>();
    private int branchHeadReads;
    private boolean ignoresTheAssignees;
    private Runnable assigningAction;
    private int nextPullRequestNumber = 500;
    private boolean failsTheNextCommentEdit;
    private Instant commentEditRateLimitReset;
    private boolean failsTheNextCommentCreate;
    private boolean failsTheNextPullRequestCreation;
    private boolean failsTheNextAssignment;
    private boolean failsTheCommentEditAfterTheMerge;
    private final Set<Integer> issuesWithFailingComments = new HashSet<>();
    private final List<String> editedBodies = new ArrayList<>();
    private final List<String> editedPullRequestBodies = new ArrayList<>();
    private final List<String> removedLabels = new ArrayList<>();
    private final List<String> removeLabelRequests = new ArrayList<>();
    private RuntimeException removeLabelFailureAfterTheMerge;
    private RuntimeException nextRemoveLabelFailure;
    private final Set<String> labelsWithAFailingRemoval = new HashSet<>();
    private boolean failsTheNextIssueList;
    private final Set<String> labelsWithAFailingList = new HashSet<>();
    private final Map<String, Issue> outdatedIssueByLabel = new HashMap<>();
    private boolean failsTheNextPullRequestBodyEdit;
    private Runnable pullRequestBodyEditAction = () -> { };
    private Runnable squashMergeAction = () -> { };
    private String commentEditTrigger;
    private Runnable commentEditAction = () -> { };

    public synchronized void setAuthenticatedLogin(String login) {
        authenticatedLogin = login;
    }

    public synchronized void addIssue(int number, String title, String body) {
        issues.put(number, new Issue(number, title, body, Set.of()));
        labels.put(number, new LinkedHashSet<>());
        assignees.put(number, new LinkedHashSet<>());
        assignmentEventsByIssue.put(number, new ArrayList<>());
        commentsByIssue.put(number, new ArrayList<>());
    }

    /** A person closes the issue. The list of the open issues then does not show it. */
    public synchronized void closeIssueByAPerson(int number) {
        closedIssues.add(number);
    }

    public synchronized void reopenIssue(int number) {
        closedIssues.remove(number);
    }

    /** The issue is a sub-issue of the parent. */
    public synchronized void setParent(int issueNumber, int parentNumber) {
        parents.put(issueNumber, parentNumber);
    }

    public synchronized void removeParent(int issueNumber) {
        parents.remove(issueNumber);
    }

    /** The next closeIssue throws a GitHubException, as a lost connection does. */
    public synchronized void failTheNextClose() {
        failsTheNextClose = true;
    }

    /** The issues that closeIssue closed, in order. */
    public synchronized List<Integer> closedByTheFactory() {
        return List.copyOf(closedByTheFactory);
    }

    /** GitHub refuses each new branch, as it does for a name that it does not accept. */
    public synchronized void refuseTheBranchCreation() {
        refusesTheBranchCreation = true;
    }

    /** The commit of each branch that createBranch created. */
    public synchronized Map<String, String> createdBranches() {
        return Map.copyOf(createdBranches);
    }

    /** A person changes the base branch of the pull request. */
    public synchronized void changeBaseByAPerson(int pullRequestNumber, String branch) {
        baseBranches.put(pullRequestNumber, branch);
    }

    /** A person edits the title and the body of the issue. */
    public synchronized void editIssue(int number, String title, String body) {
        issues.put(number, new Issue(number, title, body, Set.of()));
    }

    /** A person assigns the issue: the assignee and an "assigned" event appear. */
    public synchronized void assignBy(int issueNumber, String assignee) {
        if (assignees.computeIfAbsent(issueNumber, number -> new LinkedHashSet<>()).add(assignee)) {
            long id = nextAssignmentEventId++;
            assignmentEventsByIssue.computeIfAbsent(issueNumber, number -> new ArrayList<>())
                    .add(new AssignmentEvent(id, assignee, Instant.EPOCH.plusSeconds(id)));
        }
    }

    public synchronized void unassign(int issueNumber, String assignee) {
        assignees.get(issueNumber).remove(assignee);
    }

    public synchronized Set<String> assigneesOf(int issueNumber) {
        return Set.copyOf(assignees.getOrDefault(issueNumber, Set.of()));
    }

    public synchronized int assignmentEventReads() {
        return assignmentEventReads;
    }

    public synchronized int commentReads(int issueNumber) {
        return commentReadsByIssue.getOrDefault(issueNumber, 0);
    }

    public synchronized int branchHeadReads() {
        return branchHeadReads;
    }

    /** Then addAssignee does nothing, as GitHub does for a login without access. */
    public synchronized void ignoreTheAssignees() {
        ignoresTheAssignees = true;
    }

    /** The action runs once, after the next addAssignee. */
    public synchronized void whenAssigning(Runnable action) {
        assigningAction = action;
    }

    public synchronized void giveWriteAccess(String login) {
        loginsWithWriteAccess.add(login);
    }

    @Override
    public synchronized boolean hasWriteAccess(String login) {
        return loginsWithWriteAccess.contains(login);
    }

    public synchronized long addCommentBy(int issueNumber, String author, String body) {
        long id = nextCommentId++;
        commentsByIssue.get(issueNumber).add(new IssueComment(id, author, body));
        return id;
    }

    /** The stage of the one stage label of the issue. Empty when the issue has no stage label or several. */
    public synchronized Optional<String> stageOf(int issueNumber) {
        Set<String> stageLabels = stageLabelsOf(issueNumber);
        if (stageLabels.size() != 1) {
            return Optional.empty();
        }
        String label = stageLabels.iterator().next();
        return Optional.of(label.substring(StageLabels.labelName("").length()));
    }

    public synchronized Set<String> stageLabelsOf(int issueNumber) {
        return labels.get(issueNumber).stream().filter(StageLabels::isStageLabel)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public synchronized List<IssueComment> commentsOf(int issueNumber) {
        return List.copyOf(commentsByIssue.get(issueNumber));
    }

    public synchronized Set<String> labelsOf(int issueNumber) {
        return Set.copyOf(labels.get(issueNumber));
    }

    public synchronized List<PullRequest> pullRequests() {
        return List.copyOf(pullRequests);
    }

    public synchronized void queueMergeOutcomes(MergeOutcome... outcomes) {
        mergeOutcomes.addAll(List.of(outcomes));
    }

    public synchronized List<Integer> squashMergeCalls() {
        return List.copyOf(squashMergeCalls);
    }

    public synchronized List<String> squashMergeShas() {
        return List.copyOf(squashMergeShas);
    }

    /** The next createComment throws a GitHubException, as a lost connection does. */
    public synchronized void failTheNextCommentCreate() {
        failsTheNextCommentCreate = true;
    }

    /** The next createPullRequest throws a GitHubException, as a lost connection does. */
    public synchronized void failTheNextPullRequestCreation() {
        failsTheNextPullRequestCreation = true;
    }

    /** The next addAssignee throws a GitHubException, as a refused assignment does. */
    public synchronized void failTheNextAssignment() {
        failsTheNextAssignment = true;
    }

    /** The next editComment throws a GitHubException, as a lost connection does. */
    public synchronized void failTheNextCommentEdit() {
        failsTheNextCommentEdit = true;
    }

    /** The next editComment throws a GitHubRateLimitException with this reset time. */
    public synchronized void refuseTheNextCommentEditWithTheRateLimit(Instant resetTime) {
        commentEditRateLimitReset = resetTime;
    }

    /** The first editComment after a successful squash merge throws a GitHubException. */
    public synchronized void failTheCommentEditAfterTheMerge() {
        failsTheCommentEditAfterTheMerge = true;
    }

    /** The next squash merge runs the action first, in the thread of the merge. */
    public synchronized void whenSquashMerging(Runnable action) {
        squashMergeAction = action;
    }

    /** Each successful squash merge writes a squash commit on the origin of the clone, as GitHub does. */
    public synchronized void squashMergeInto(Path clone) {
        squashMergeSimulation = new SquashMergeSimulation(clone);
    }

    /** The head of a pull request is the branch of the pull request in this bare repository, as on GitHub. */
    public synchronized void readPullRequestHeadsFrom(Path repository) {
        pullRequestRepository = repository;
    }

    /** The next pullRequestHead gives an old head, as GitHub does for a short time after a push. */
    public synchronized void answerAnOldPullRequestHeadOnce() {
        answersAnOldPullRequestHead = true;
    }

    /** GitHub has these check runs on the commit. A commit without check runs has none. */
    public synchronized void setCheckRuns(String commit, CheckRun... checkRuns) {
        setCheckRunPage(commit, new CheckRunPage(checkRuns.length, List.of(checkRuns)));
    }

    /** GitHub gives this page for the commit, for example a page with a total count larger than its list. */
    public synchronized void setCheckRunPage(String commit, CheckRunPage page) {
        checkRunsByCommit.put(commit, page);
    }

    /** GitHub has these check runs on each commit that has no check runs of its own. */
    public synchronized void setCheckRunsOfEachCommit(CheckRun... checkRuns) {
        checkRunsOfEachCommit = new CheckRunPage(checkRuns.length, List.of(checkRuns));
    }

    /** The commits of each read of the check runs, in the order of the reads. */
    public synchronized List<String> checkRunReads() {
        return List.copyOf(checkRunReads);
    }

    /** Each read of the check runs gets this answer, as a token without the permission Checks: read does. */
    public synchronized void refuseTheCheckRunsReads(int statusCode) {
        checkRunsRefusalStatus = statusCode;
    }

    /** The next read of the check runs throws a GitHubRateLimitException with this reset time. */
    public synchronized void refuseTheNextCheckRunsReadWithTheRateLimit(Instant resetTime) {
        checkRunsRateLimitReset = resetTime;
    }

    /** The next successful squash merge merges, then throws a GitHubException, as a lost answer does. */
    public synchronized void failTheNextSquashMergeAfterTheMerge() {
        failsTheNextSquashMergeAfterTheMerge = true;
    }

    /** The first comment edit with a body that contains the text runs the action first, in the same thread. */
    public synchronized void whenACommentEditContains(String text, Runnable action) {
        commentEditTrigger = text;
        commentEditAction = action;
    }

    /** Each body that editComment wrote, in order. */
    public synchronized List<String> editedBodies() {
        return List.copyOf(editedBodies);
    }

    /** Each body that editPullRequestBody wrote, in order. */
    public synchronized List<String> editedPullRequestBodies() {
        return List.copyOf(editedPullRequestBodies);
    }

    /** The next editPullRequestBody throws a GitHubException. */
    public synchronized void failTheNextPullRequestBodyEdit() {
        failsTheNextPullRequestBodyEdit = true;
    }

    /** Runs the action at each editPullRequestBody, before the edit. */
    public synchronized void runOnPullRequestBodyEdit(Runnable action) {
        pullRequestBodyEditAction = action;
    }

    /** Each label that removeLabel removed from an issue, in order. */
    public synchronized List<String> removedLabels() {
        return List.copyOf(removedLabels);
    }

    /**
     * Each label that a removeLabel request named, in order. GitHub gets the request also when the issue does
     * not have the label.
     */
    public synchronized List<String> removeLabelRequests() {
        return List.copyOf(removeLabelRequests);
    }

    public synchronized void deleteCommentsOf(int issueNumber) {
        commentsByIssue.get(issueNumber).clear();
    }

    /** The next removeLabel throws a GitHubException. */
    public synchronized void failTheNextRemoveLabel() {
        nextRemoveLabelFailure = new GitHubException("GitHub answered 502 for DELETE /labels");
    }

    /** The next removeLabel of this label throws a GitHubException. */
    public synchronized void failTheNextRemovalOf(String label) {
        labelsWithAFailingRemoval.add(label);
    }

    /** The first removeLabel after a successful squash merge throws a GitHubException. */
    public synchronized void failTheRemoveLabelAfterTheMerge() {
        removeLabelFailureAfterTheMerge = new GitHubException("GitHub answered 502 for DELETE /labels");
    }

    /** The first removeLabel after a successful squash merge throws an IllegalStateException, as a defect does. */
    public synchronized void failTheRemoveLabelAfterTheMergeWithADefect() {
        removeLabelFailureAfterTheMerge = new IllegalStateException("A defect in the removal of a label");
    }

    /** The next openIssuesWithLabel throws an IllegalStateException, as an unexpected defect does. */
    public synchronized void failTheNextIssueList() {
        failsTheNextIssueList = true;
    }

    /** The next openIssuesWithLabel of this label throws a GitHubException, as a lost connection does. */
    public synchronized void failTheNextListOf(String label) {
        labelsWithAFailingList.add(label);
    }

    /**
     * The next openIssuesWithLabel of this label also gives this issue with the label, also when the issue is closed.
     * GitHub gives such a list when the poll reads it before the end of the work.
     */
    public synchronized void showInTheNextListOf(String label, int issueNumber) {
        Issue issue = issue(issueNumber);
        Set<String> outdatedLabels = new HashSet<>(issue.labels());
        outdatedLabels.add(label);
        outdatedIssueByLabel.put(label, new Issue(issue.number(), issue.title(), issue.body(),
                Set.copyOf(outdatedLabels), issue.assignees(), issue.parentNumber()));
    }

    /** The comments of the issue throw an IllegalStateException, as an unexpected defect does. */
    public synchronized void failTheCommentsOf(int issueNumber) {
        issuesWithFailingComments.add(issueNumber);
    }

    @Override
    public synchronized GitHubAccount authenticatedAccount() {
        return new GitHubAccount(authenticatedLogin, Optional.empty());
    }

    @Override
    public synchronized List<Issue> openIssuesWithLabel(String label) {
        if (failsTheNextIssueList) {
            failsTheNextIssueList = false;
            throw new IllegalStateException("A defect in the list of the issues");
        }
        if (labelsWithAFailingList.remove(label)) {
            throw new GitHubException("GitHub answered 502 for GET /issues?labels=" + label);
        }
        Stream<Issue> outdatedIssues = Stream.ofNullable(outdatedIssueByLabel.remove(label));
        Stream<Issue> openIssues = issues.keySet().stream().filter(number -> !closedIssues.contains(number))
                .filter(number -> labels.get(number).contains(label)).map(this::issue);
        return Stream.concat(openIssues, outdatedIssues).toList();
    }

    @Override
    public synchronized Issue issue(int number) {
        Issue issue = issues.get(number);
        if (issue == null) {
            throw new GitHubException("GitHub answered 404 for GET /issues/" + number);
        }
        return new Issue(issue.number(), issue.title(), issue.body(), Set.copyOf(labels.get(number)),
                Set.copyOf(assignees.get(number)), Optional.ofNullable(parents.get(number)));
    }

    @Override
    public synchronized IssueKind findIssueKind(int number) {
        if (pullRequests.stream().anyMatch(pullRequest -> pullRequest.number() == number)) {
            return IssueKind.PULL_REQUEST;
        }
        if (!issues.containsKey(number)) {
            return IssueKind.MISSING;
        }
        return closedIssues.contains(number) ? IssueKind.CLOSED_ISSUE : IssueKind.OPEN_ISSUE;
    }

    @Override
    public synchronized void closeIssue(int issueNumber) {
        if (failsTheNextClose) {
            failsTheNextClose = false;
            throw new GitHubException("GitHub answered 502 for PATCH /issues/" + issueNumber);
        }
        closedIssues.add(issueNumber);
        closedByTheFactory.add(issueNumber);
    }

    @Override
    public synchronized List<IssueComment> comments(int issueNumber) {
        commentReadsByIssue.merge(issueNumber, 1, Integer::sum);
        if (issuesWithFailingComments.contains(issueNumber)) {
            throw new IllegalStateException("A defect in the comments of the issue " + issueNumber);
        }
        return commentsOf(issueNumber);
    }

    @Override
    public synchronized long createComment(int issueNumber, String body) {
        if (failsTheNextCommentCreate) {
            failsTheNextCommentCreate = false;
            throw new GitHubException("GitHub answered 502 for POST /issues/" + issueNumber + "/comments");
        }
        return addCommentBy(issueNumber, authenticatedLogin, body);
    }

    @Override
    public synchronized void editComment(long commentId, String body) {
        if (commentEditTrigger != null && body.contains(commentEditTrigger)) {
            commentEditTrigger = null;
            commentEditAction.run();
        }
        if (failsTheNextCommentEdit) {
            failsTheNextCommentEdit = false;
            throw new GitHubException("GitHub answered 502 for PATCH /issues/comments/" + commentId);
        }
        if (commentEditRateLimitReset != null) {
            Instant resetTime = commentEditRateLimitReset;
            commentEditRateLimitReset = null;
            throw new GitHubRateLimitException("The GitHub rate limit is reached.", resetTime);
        }
        editedBodies.add(body);
        for (List<IssueComment> comments : commentsByIssue.values()) {
            comments.replaceAll(comment -> comment.id() == commentId
                    ? new IssueComment(commentId, comment.authorLogin(), body) : comment);
        }
    }

    @Override
    public synchronized void addAssignee(int issueNumber, String login) {
        if (failsTheNextAssignment) {
            failsTheNextAssignment = false;
            throw new GitHubException("GitHub answered 422 for POST /issues/" + issueNumber + "/assignees");
        }
        if (!ignoresTheAssignees) {
            assignBy(issueNumber, login);
        }
        if (assigningAction != null) {
            Runnable action = assigningAction;
            assigningAction = null;
            action.run();
        }
    }

    @Override
    public synchronized void removeAssignee(int issueNumber, String login) {
        unassign(issueNumber, login);
    }

    @Override
    public synchronized List<AssignmentEvent> assignmentEvents(int issueNumber) {
        assignmentEventReads++;
        return List.copyOf(assignmentEventsByIssue.getOrDefault(issueNumber, List.of()));
    }

    @Override
    public synchronized void ensureLabel(String label, String color, String description) {
        createdLabels.add(label);
    }

    /** The names of the labels that the factory created, in the order of the creation. */
    public synchronized Set<String> createdLabels() {
        return new LinkedHashSet<>(createdLabels);
    }

    @Override
    public synchronized void addLabel(int issueNumber, String label) {
        labels.get(issueNumber).add(label);
    }

    @Override
    public synchronized void removeLabel(int issueNumber, String label) {
        removeLabelRequests.add(label);
        if (labelsWithAFailingRemoval.remove(label)) {
            throw new GitHubException("GitHub answered 502 for DELETE /labels");
        }
        if (nextRemoveLabelFailure != null) {
            RuntimeException failure = nextRemoveLabelFailure;
            nextRemoveLabelFailure = null;
            throw failure;
        }
        if (labels.get(issueNumber).remove(label)) {
            removedLabels.add(label);
        }
    }

    @Override
    public synchronized void setStage(Issue issue, String stage) {
        String wantedLabel = StageLabels.labelName(stage);
        labels.get(issue.number()).removeIf(label -> StageLabels.isStageLabel(label) && !label.equals(wantedLabel));
        if (!createdLabels.contains(wantedLabel)) {
            ensureLabel(wantedLabel, StageLabels.colorOf(stage), StageLabels.describe(stage));
        }
        addLabel(issue.number(), wantedLabel);
    }

    @Override
    public synchronized Optional<PullRequest> openPullRequest(String headBranch) {
        return pullRequests.stream()
                .filter(pullRequest -> pullRequest.headBranch().equals(headBranch))
                .filter(pullRequest -> !mergedPullRequests.contains(pullRequest.number()))
                .filter(pullRequest -> !closedPullRequests.contains(pullRequest.number()))
                .findFirst();
    }

    @Override
    public synchronized PullRequest createPullRequest(String headBranch, String baseBranch, String title,
                                                      String body) {
        if (failsTheNextPullRequestCreation) {
            failsTheNextPullRequestCreation = false;
            throw new GitHubException("GitHub answered 502 for POST /pulls");
        }
        verifyBranchIsOnGitHub(headBranch);
        int number = nextPullRequestNumber++;
        PullRequest pullRequest = new PullRequest(number, "https://github.test/pull/" + number, headBranch, body);
        pullRequests.add(pullRequest);
        baseBranches.put(number, baseBranch);
        return pullRequest;
    }

    /** GitHub answers 422 for a pull request with a head branch that it does not have. */
    private void verifyBranchIsOnGitHub(String branch) {
        if (pullRequestRepository != null && readBranchHead(branch).isEmpty()) {
            throw new GitHubException("GitHub answered 422 for POST /pulls");
        }
    }

    /** A branch that GitHub has, without a repository. */
    public synchronized void addBranchHead(String branch, String commit) {
        branchHeads.put(branch, commit);
    }

    /** A person deletes the branch in the repository. GitHub then closes its open pull request. */
    public synchronized void deleteBranchByAPerson(String branch) {
        openPullRequest(branch).map(PullRequest::number).ifPresent(closedPullRequests::add);
        TemporaryRepository.run(pullRequestRepository, "update-ref", "-d", "refs/heads/" + branch);
    }

    private Optional<String> readBranchHead(String branch) {
        if (branchHeads.containsKey(branch)) {
            return Optional.of(branchHeads.get(branch));
        }
        if (pullRequestRepository == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(TemporaryRepository.run(pullRequestRepository, "rev-parse", "--verify",
                    "refs/heads/" + branch));
        } catch (GitException missingBranch) {
            return Optional.empty();
        }
    }

    @Override
    public synchronized Optional<String> findBranchHead(String branch) {
        branchHeadReads++;
        return readBranchHead(branch);
    }

    @Override
    public synchronized boolean createBranch(String branch, String commit) {
        if (refusesTheBranchCreation || readBranchHead(branch).isPresent() || !writeBranch(branch, commit)) {
            return false;
        }
        createdBranches.put(branch, commit);
        return true;
    }

    /** With a repository, the branch is in the repository only, so that a later push moves its head. */
    private boolean writeBranch(String branch, String commit) {
        if (pullRequestRepository == null) {
            branchHeads.put(branch, commit);
            return true;
        }
        try {
            TemporaryRepository.run(pullRequestRepository, "update-ref", "refs/heads/" + branch, commit);
            return true;
        } catch (GitException refusedBranch) {
            return false;
        }
    }

    @Override
    public synchronized String pullRequestBase(int pullRequestNumber) {
        String base = baseBranches.get(pullRequestNumber);
        if (base == null) {
            throw new GitHubException("GitHub sent the pull request #" + pullRequestNumber + " without a base branch.");
        }
        return base;
    }

    /** A person merges an open pull request on GitHub, outside the factory. */
    public synchronized void mergeByAPerson(int pullRequestNumber) {
        mergedPullRequests.add(pullRequestNumber);
    }

    /** A pull request that GitHub merged before the test starts. */
    public synchronized int addMergedPullRequest(String branch) {
        int number = nextPullRequestNumber++;
        pullRequests.add(new PullRequest(number, "https://github.test/pull/" + number, branch, ""));
        mergedPullRequests.add(number);
        baseBranches.put(number, "main");
        return number;
    }

    @Override
    public synchronized void editPullRequestBody(int pullRequestNumber, String body) {
        pullRequestBodyEditAction.run();
        if (failsTheNextPullRequestBodyEdit) {
            failsTheNextPullRequestBodyEdit = false;
            throw new GitHubException("GitHub answered 502 for PATCH /pulls/" + pullRequestNumber);
        }
        pullRequests.replaceAll(pullRequest -> pullRequest.number() == pullRequestNumber
                ? new PullRequest(pullRequestNumber, pullRequest.url(), pullRequest.headBranch(), body)
                : pullRequest);
        editedPullRequestBodies.add(body);
    }

    @Override
    public synchronized CheckRunPage checkRuns(String commit) {
        if (checkRunsRateLimitReset != null) {
            Instant resetTime = checkRunsRateLimitReset;
            checkRunsRateLimitReset = null;
            throw new GitHubRateLimitException("The GitHub rate limit is reached.", resetTime);
        }
        if (checkRunsRefusalStatus != null) {
            throw new CheckRunsRefusedException("GitHub answered " + checkRunsRefusalStatus + " for the check runs",
                    checkRunsRefusalStatus);
        }
        checkRunReads.add(commit);
        return checkRunsByCommit.getOrDefault(commit, checkRunsOfEachCommit);
    }

    @Override
    public synchronized MergeOutcome squashMerge(int pullRequestNumber, String expectedHeadSha) {
        Runnable action = squashMergeAction;
        squashMergeAction = () -> { };
        action.run();
        squashMergeCalls.add(pullRequestNumber);
        squashMergeShas.add(expectedHeadSha);
        MergeOutcome outcome = mergeOutcomes.isEmpty() ? MergeOutcome.MERGED : mergeOutcomes.poll();
        if (outcome == MergeOutcome.MERGED && !simulateSquashMerge(pullRequestNumber, expectedHeadSha)) {
            return MergeOutcome.NOT_MERGEABLE;
        }
        if (outcome == MergeOutcome.MERGED) {
            mergedPullRequests.add(pullRequestNumber);
            failsTheNextCommentEdit = failsTheNextCommentEdit || failsTheCommentEditAfterTheMerge;
            failsTheCommentEditAfterTheMerge = false;
            if (removeLabelFailureAfterTheMerge != null) {
                nextRemoveLabelFailure = removeLabelFailureAfterTheMerge;
                removeLabelFailureAfterTheMerge = null;
            }
            if (failsTheNextSquashMergeAfterTheMerge) {
                failsTheNextSquashMergeAfterTheMerge = false;
                throw new GitHubException("the request PUT /pulls/" + pullRequestNumber + "/merge failed: "
                        + "HttpTimeoutException");
            }
        }
        return outcome;
    }

    @Override
    public synchronized boolean isClosed(int issueNumber) {
        return closedIssues.contains(issueNumber);
    }

    @Override
    public synchronized boolean isMerged(int pullRequestNumber) {
        return mergedPullRequests.contains(pullRequestNumber);
    }

    /** A missing branch gives an empty head. A test that pushes must name the repository first. */
    @Override
    public synchronized String pullRequestHead(int pullRequestNumber) {
        if (pullRequestRepository == null) {
            throw new IllegalStateException("The test did not name the repository of the pull request heads.");
        }
        if (answersAnOldPullRequestHead) {
            answersAnOldPullRequestHead = false;
            return "0000000000000000000000000000000000000000";
        }
        String branch = pullRequests.stream().filter(pullRequest -> pullRequest.number() == pullRequestNumber)
                .findFirst().orElseThrow().headBranch();
        try {
            return TemporaryRepository.run(pullRequestRepository, "rev-parse", "--verify", "refs/heads/" + branch);
        } catch (GitException missingBranch) {
            return "";
        }
    }

    /** Only the merge commit of a simulated squash merge has a tree. */
    @Override
    public synchronized Optional<String> findCommitTree(String commit) {
        return Optional.ofNullable(mergeCommitTrees.get(commit));
    }

    /** A merged pull request has the merge commit merge-of- and its number. */
    @Override
    public synchronized Optional<String> mergeCommit(int pullRequestNumber) {
        mergeCommitReads++;
        if (mergeCommitRateLimitReset != null) {
            Instant resetTime = mergeCommitRateLimitReset;
            mergeCommitRateLimitReset = null;
            throw new GitHubRateLimitException("The GitHub rate limit is reached.", resetTime);
        }
        return mergedPullRequests.contains(pullRequestNumber) ? Optional.of(mergeCommitOf(pullRequestNumber))
                : Optional.empty();
    }

    public synchronized int mergeCommitReads() {
        return mergeCommitReads;
    }

    /** The next read of the merge commit throws a GitHubRateLimitException with this reset time. */
    public synchronized void refuseTheNextMergeCommitReadWithTheRateLimit(Instant resetTime) {
        mergeCommitRateLimitReset = resetTime;
    }

    public static String mergeCommitOf(int pullRequestNumber) {
        return "merge-of-" + pullRequestNumber;
    }

    /** Without a simulation, a merge always succeeds and leaves the origin as it is. */
    private boolean simulateSquashMerge(int pullRequestNumber, String headCommit) {
        if (squashMergeSimulation == null) {
            return true;
        }
        Optional<String> tree = squashMergeSimulation.squashMerge(headCommit, baseBranches.get(pullRequestNumber));
        tree.ifPresent(mergedTree -> mergeCommitTrees.put(mergeCommitOf(pullRequestNumber), mergedTree));
        return tree.isPresent();
    }
}
