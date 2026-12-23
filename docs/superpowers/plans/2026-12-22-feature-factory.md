# Feature factory: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `run --feature <n> --feature-branch <branch>` starts a factory that takes only the sub-issues of one feature
issue, and merges them into one long-lived branch.

**Architecture:** The two options become an optional `FeatureTarget` in `FactoryConfiguration`. A wrapper around
`DefinitionSource` replaces the target branch, so the workflow code does not change. A small class, `FeatureScope`,
tells the worker which issues it can see. The record of each issue keeps its `FeatureTarget`, and a record of
another target goes to the block state.

**Tech Stack:** Java 21, Maven, JUnit 5, AssertJ, Jackson, the GitHub REST API.

**Spec:** `docs/superpowers/specs/2026-12-22-feature-factory-design.md`

## Global Constraints

- Work on the branch `feature/feature-factory`, in its own worktree.
- Write all the text in Simplified Technical English. Use full names in the code, not `ctx`, `repo`, or `e`.
- A comment has one line, and only when the code is complex. Javadoc can have more lines.
- Add no `module-info.java` file. Add no key to `worker.yaml`. Do not change `create` or the gatekeeper.
- The label is `factory:feature`. The suffix of the work folder is `-feature-<n>`.
- Without `--feature`, the only changes of behavior are: the factory ignores the feature issues and their direct
  sub-issues, blocks a record of a feature, and checks the base of a pull request before the merge.
- Run one test class with `./mvnw -q test -Dtest=<class>`. Run all the tests with `./mvnw verify -DforkCount=6`.
- End each commit message with `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`.

## Review Focus

Each line has a test in the task in parentheses.

1. The worker starts a second time. The label and the branch exist already: the branch does not move. (Task 4)
2. A moved issue has a definition version that this worker cannot load, because each factory has its own definition
   copies. The issue goes to the block state, and Start again works. (Task 6)
3. The owner starts the worker again with another `--feature-branch`. The started issues go to the block state. (Task 6)
4. A feature issue closes and opens again. The worker continues at the next poll, without a restart. (Task 5)
5. The letter case of the repository in `worker.yaml` differs from the case in `parent_issue_url`. The parent still
   counts. (Task 2)

## One change of the order in the spec

The spec adds the label first, and creates the branch last. This plan creates the branch first. GitHub can refuse
the name of the branch only at the creation. With the order of the spec, a refusal leaves the label on the feature
issue, and the normal factory then ignores the sub-issues. Task 4 corrects the spec.

## Files

`M` is `src/main/java/com/meterian/factory`. `T` is `src/test/java/com/meterian/factory`.

| File | Responsibility |
|---|---|
| `M/state/FeatureTarget.java` (new) | The feature issue and the feature branch. |
| `M/RunOptions.java` | Reads the two options. |
| `M/configuration/FactoryConfiguration.java`, `ConfigurationReport.java` | Hold and print the feature, and change the folders and the port. |
| `M/github/Issue.java`, `GitHubClient.java`, `HttpGitHubClient.java`, `RequestLabels.java` | The parent, and the new requests. |
| `M/github/IssueKind.java` (new) | Open issue, closed issue, pull request, or missing. |
| `M/feature/FeatureDefinitionSource.java` (new) | Replaces the target branch of each definition version. |
| `M/feature/FeatureStart.java` (new) | The checks and the actions at start. |
| `M/feature/FeatureScope.java` (new) | Tells which issues this worker can see. |
| `M/worker/OtherTargetBlock.java` (new) | Blocks a record of another target. |
| `M/merge/Merger.java`, `M/workflow/FinishAction.java` | The check of the base, and the close of the sub-issue. |
| `M/web/PageModel.java`, `PageModelSource.java`, `BoardPage.java` | Show the feature. |

---

### Task 1: The options and the configuration

**Files:**
- Create: `M/state/FeatureTarget.java`
- Modify: `M/RunOptions.java`, `M/Main.java` (the method `run` with the finder, and the class comment),
  `M/configuration/FactoryConfiguration.java`, `M/configuration/ConfigurationReport.java`
- Test: `T/RunOptionsTest.java`, `T/MainTest.java`, `T/configuration/ConfigurationReportTest.java`,
  `T/configuration/FactoryConfigurationTest.java` (new)

**Interfaces, produced:**
- `record FeatureTarget(int issueNumber, String branch)`
- `RunOptions` gets the last component `Optional<FeatureTarget> feature`.
- `FactoryConfiguration` gets the last component `Optional<FeatureTarget> feature`. A second constructor keeps the
  11 parameters of today and gives an empty feature, so the callers do not change.
- `FactoryConfiguration FactoryConfiguration.forFeature(FeatureTarget feature)`

- [ ] **Step 1: Write the failing tests**

`RunOptionsTest`:

```java
    @Test
    void readsTheFeatureInEachOrder() throws Main.StartupException {
        Optional<FeatureTarget> expected = Optional.of(new FeatureTarget(170, "feature/isolation"));

        assertThat(RunOptions.parse(new String[] {"run", "--feature", "170", "--feature-branch", "feature/isolation"})
                .feature()).isEqualTo(expected);
        assertThat(RunOptions.parse(new String[] {"run", "--feature-branch", "feature/isolation", "--defaults",
                "--feature", "170"}).feature()).isEqualTo(expected);
        assertThat(RunOptions.parse(new String[] {"run"}).feature()).isEmpty();
    }
```

Add `refusesAWrongFeature`, a `@ParameterizedTest` or a loop in the style of `refusesOtherArguments`. Each of these
gives a `StartupException` with `RunOptions.USAGE`:
`--feature 170` alone, `--feature-branch x` alone, `--feature 0 --feature-branch x`,
`--feature -1 --feature-branch x`, `--feature abc --feature-branch x`, `--feature 99999999999 --feature-branch x`,
and each option two times.

`FactoryConfigurationTest`, with a base configuration whose work folder is `/home/user/.rossumworks/octocat-hello-world`,
whose port is 8090, and which has a password hash:

```java
    @Test
    void givesAFeatureItsOwnFoldersAndAFreePort() {
        FactoryConfiguration forFeature = configuration.forFeature(new FeatureTarget(170, "feature/isolation"));

        Path workDirectory = Path.of("/home/user/.rossumworks/octocat-hello-world-feature-170");
        assertThat(forFeature.workDirectory()).isEqualTo(workDirectory);
        assertThat(forFeature.gatekeeperDirectory()).isEqualTo(workDirectory.resolve("gatekeeper.git"));
        assertThat(forFeature.liveDirectory()).isEqualTo(workDirectory.resolve("live"));
        assertThat(forFeature.web().orElseThrow().port()).isEqualTo(WebSettings.FREE_PORT);
        assertThat(forFeature.web().orElseThrow().passwordHash()).isEqualTo(configuration.web().orElseThrow().passwordHash());
        assertThat(forFeature.limits()).isEqualTo(configuration.limits());
    }
```

Add `aFeatureWithoutAPageStaysWithoutAPage`: an empty `web` stays empty.

`ConfigurationReportTest.showsTheFeatureAndTheSourceOfTheChangedValues`: the lines contain
`  feature: #170 (--feature)`, `  feature-branch: feature/isolation (--feature-branch)`, and the lines of
`work-directory`, `gatekeeper-directory`, `live-directory`, and `web` end with `(--feature)`, also when
`keysFromFile` has these keys. Without a feature, no line contains `feature`.

`MainTest.givesTheFeatureToTheWorker`: `run --defaults --feature 170 --feature-branch feature/isolation` gives the
starter a configuration with the feature and a work folder that ends with `-feature-170`.

- [ ] **Step 2: Run the tests.** Run
  `./mvnw -q test -Dtest='RunOptionsTest,FactoryConfigurationTest,ConfigurationReportTest,MainTest'`.
  Expected: a compilation failure, because `FeatureTarget` does not exist.
- [ ] **Step 3: Implement.** The usage line becomes
  `Usage: rossumworks run [--config <file> | --defaults] [--definition <folder>] [--feature <issue> --feature-branch <branch>]`.
  `forFeature` makes the work folder absolute and normal first, and then uses `resolveSibling`. `Main.run` calls
  `forFeature` directly after it reads the configuration, so that the report, the clone, and the gatekeeper use the
  new folders.
- [ ] **Step 4: Run the same tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -am "Read the options --feature and --feature-branch"` (add the new files first).

---

### Task 2: The requests to GitHub

**Files:**
- Create: `M/github/IssueKind.java`
- Modify: `M/github/Issue.java`, `GitHubClient.java`, `HttpGitHubClient.java`, `RequestLabels.java`,
  `T/testing/FakeGitHubClient.java`
- Test: `T/github/HttpGitHubClientTest.java`, `T/testing/FakeGitHubClientTest.java`

**Interfaces, produced:**
- `Issue` gets the last component `Optional<Integer> parentNumber`: the parent in the same repository. The
  constructors with 4 and 5 parameters stay, and give an empty parent.
- `RequestLabels.FEATURE = "factory:feature"`
- `enum IssueKind { OPEN_ISSUE, CLOSED_ISSUE, PULL_REQUEST, MISSING }`
- In `GitHubClient`:
  - `IssueKind findIssueKind(int number)`
  - `boolean createBranch(String branch, String commit)`: false when GitHub refuses the branch with 422
  - `String pullRequestBase(int pullRequestNumber)`
  - `void closeIssue(int issueNumber)`
- In `FakeGitHubClient`: `setParent(int issueNumber, int parentNumber)`, `removeParent(int issueNumber)`,
  `reopenIssue(int number)`, `changeBaseByAPerson(int pullRequestNumber, String branch)`,
  `refuseTheBranchCreation()`, `failTheNextClose()`, `List<Integer> closedByTheFactory()`,
  `Map<String, String> createdBranches()`. A person now closes an issue with `closeIssueByAPerson`. Rename the
  calls of the earlier `closeIssue` in the tests.

- [ ] **Step 1: Write the failing tests** in `HttpGitHubClientTest`, with the fake server of the class:

| Test | GitHub sends | Result |
|---|---|---|
| `readsTheParentOfAnIssueInTheList` | `"parent_issue_url": "https://api.github.com/repos/<owner>/<name>/issues/170"` | `parentNumber` is 170 |
| `readsTheParentOfOneIssue` | the same, for `issue(7)` | 170 |
| `readsTheParentWithAnotherLetterCase` | the owner and the name in upper case | 170 |
| `ignoresAParentInAnotherRepository` | `/repos/other/project/issues/170` | empty |
| `anIssueWithoutAParentHasNone` | no key, and the key with `null` | empty |
| `findsTheKindOfAnIssue` | open, closed, with `pull_request`, 404, 410 | the 4 kinds; 404 and 410 give `MISSING` |
| `createsABranch` | 201 for `POST /repos/<owner>/<name>/git/refs` | true; the body is `{"ref":"refs/heads/feature/isolation","sha":"<commit>"}` |
| `tellsThatGitHubRefusesABranch` | 422 | false |
| `readsTheBaseOfAPullRequest` | `"base": {"ref": "feature/isolation"}` | `feature/isolation` |
| `refusesAPullRequestWithoutABase` | no `base` | `GitHubException` |
| `closesAnIssue` | 200 for `PATCH /repos/<owner>/<name>/issues/7` | the body is `{"state":"closed","state_reason":"completed"}` |

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=HttpGitHubClientTest`. Expected: a compilation failure.
- [ ] **Step 3: Implement** the client and the fake client. Compare the path of `parent_issue_url` with
  `repositoryPath` without the letter case. Do not send a new request for the parent.
- [ ] **Step 4: Run** `./mvnw -q test -Dtest='HttpGitHubClientTest,FakeGitHubClientTest,WorkerTest'`. Expected: PASS.
- [ ] **Step 5: Commit.** Message: `Read the parent of an issue, and add the requests of a feature`

---

### Task 3: The target branch and the record

**Files:**
- Create: `M/feature/FeatureDefinitionSource.java`
- Modify: `M/definition/FactoryDefinition.java`, `M/state/IssueRecord.java`, `M/worker/Worker.java`
  (`createQueuedRecord`), `M/worker/StartAgainRequests.java`, `M/worker/OwnershipTakeover.java` (`prepare`),
  `src/main/resources/META-INF/native-image/com.meterian/rossumworks/reflect-config.json`,
  `T/merge/MergeGateTest.java` (the constructor of the record)
- Test: `T/feature/FeatureDefinitionSourceTest.java` (new), `T/state/StatusCommentTest.java`,
  `T/worker/OwnershipTakeoverTest.java`, `T/worker/WorkerTest.java`

**Interfaces, produced:**
- `FactoryDefinition withMergeTargetBranch(String branch)`
- `final class FeatureDefinitionSource implements DefinitionSource`, with the constructor
  `(DefinitionSource source, String featureBranch)`
- `IssueRecord` gets the last component `Optional<FeatureTarget> feature`; null becomes empty.
  `IssueRecord withFeature(Optional<FeatureTarget> newFeature)`
- `StartAgainRequests` gets the last constructor parameter `Optional<FeatureTarget> feature`.

- [ ] **Step 1: Write the failing tests**
  - `FeatureDefinitionSourceTest.replacesOnlyTheTargetBranch`: `current()` and `definitionOf(record)` have the
    branch `feature/isolation`. The identifier, the workflow, the build, and `requiredChecks` do not change.
  - `FeatureDefinitionSourceTest.keepsTheFailureOfARecord`: an `IllegalStateException` of `definitionOf` passes on.
    `warning()`, `findCurrentColumns()`, and `refresh()` call the source.
  - `StatusCommentTest`: `keepsTheFeatureOfARecord` writes and reads a record with a `FeatureTarget`.
    `readsAnOldRecordWithoutAFeature` reads a record JSON without the key, and `feature()` is empty.
  - `OwnershipTakeoverTest.keepsTheFeatureOfTheEarlierRecord`: the prepared record has the feature of the earlier
    record, also when it is empty and the queued record has one. Without an earlier record, it has the feature of the
    queued record.
  - `WorkerTest.aNewRecordHasTheFeatureOfTheWorker`: with a feature in the configuration, the first status comment
    has it.
- [ ] **Step 2: Run** the classes of Step 1. Expected: a compilation failure.
- [ ] **Step 3: Implement.** Add `com.meterian.factory.state.FeatureTarget` to `reflect-config.json`, with the same
  three keys as `LiveSession`. Without this entry, the native program cannot read a record.
- [ ] **Step 4: Run** the same classes and `MergeGateTest`. Expected: PASS.
- [ ] **Step 5: Commit.** Message: `Keep the feature in the record, and replace the target branch`

---

### Task 4: The start of a feature factory

**Files:**
- Create: `M/feature/FeatureStart.java`
- Modify: `M/Main.java` (`runWorker`), `docs/superpowers/specs/2026-12-22-feature-factory-design.md`
- Test: `T/feature/FeatureStartTest.java` (new)

**Interfaces:**
- Consumes: `IssueKind`, `createBranch`, `findBranchHead`, `ensureLabel`, `addLabel`, `FeatureDefinitionSource`
- Produces: `FeatureStart(GitHubClient gitHub, String defaultBranch)`, and
  `void prepare(FeatureTarget feature, Optional<DefinitionVersion> currentVersion) throws StartupException`.
  `currentVersion` comes from the source without the wrapper, so it has the normal target branch.

- [ ] **Step 1: Write the failing tests** with `FakeGitHubClient`. The default branch is `main`, and the normal target
  branch is `develop`, with the head `d1`.

Each refusal gives a `StartupException` with this message, and leaves GitHub without a change:

| Condition | Message |
|---|---|
| `MISSING` | `The feature issue #170 does not exist.` |
| `CLOSED_ISSUE` | `The feature issue #170 is closed. Open it, and start the worker again.` |
| `PULL_REQUEST` | `#170 is a pull request, not an issue.` |
| The branch is `main` | `The feature branch main is the default branch. Give another branch.` |
| The branch is `develop` | `The feature branch develop is the target branch of the definition. Give another branch.` |
| The branch is `factory/x` | `The feature branch factory/x starts with factory/. These names are for the branches of the issues.` |
| No current version | `No version of the definition loads, so the worker does not know its target branch.` |
| `develop` is not on GitHub | `The target branch develop does not exist on GitHub.` |
| GitHub refuses the branch | `GitHub refuses to create the branch feature/isolation. Check its name.` |

Two more tests:

```java
    @Test
    void createsTheBranchFromTheNormalTargetBranchAndAddsTheLabel() throws Exception {
        start.prepare(FEATURE, version);

        assertThat(gitHub.createdBranches()).containsExactly(entry("feature/isolation", "d1"));
        assertThat(gitHub.createdLabels()).contains("factory:feature");
        assertThat(gitHub.labelsOf(170)).contains("factory:feature");
    }

    @Test
    void aSecondStartDoesNotMoveTheBranch() throws Exception {
        start.prepare(FEATURE, version);
        gitHub.addBranchHead("feature/isolation", "f9");

        start.prepare(FEATURE, version);

        assertThat(gitHub.findBranchHead("feature/isolation")).contains("f9");
        assertThat(gitHub.createdBranches()).hasSize(1);
    }
```

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=FeatureStartTest`. Expected: a compilation failure.
- [ ] **Step 3: Implement.** The order is: the checks, the branch, `ensureLabel`, `addLabel`. The description of the
  label is `The factory of this feature works on the sub-issues.`, and its color is `5319e7`.
  In `runWorker`, after the first `definitions.refresh()`, call `prepare` and wrap the source when the configuration
  has a feature. The printed definition, the workflow, the worker, and the board use the wrapped source.
- [ ] **Step 4: Correct the order in the spec**, in "The actions at start": the branch, the label of the repository,
  the label of the issue. Add the reason from this plan in one sentence.
- [ ] **Step 5: Run** `./mvnw -q test -Dtest='FeatureStartTest,MainTest'`. Expected: PASS.
- [ ] **Step 6: Commit.** Message: `Check the feature and create its branch at start`

---

### Task 5: Which factory takes which issue

**Files:**
- Create: `M/feature/FeatureScope.java`
- Modify: `M/worker/Worker.java` (`readLabeledIssues`, `runIssue`), `M/Main.java` (the warning of the board),
  `T/worker/GitHubRequestBudgetTest.java`
- Test: `T/feature/FeatureScopeTest.java` (new), `T/worker/FeatureFactoryTest.java` (new)

**Interfaces, produced:**
- `FeatureScope(Optional<FeatureTarget> ownFeature)`
  - `void rememberOpenFeatures(List<Issue> openFeatures)`: replaces the list of the last poll
  - `boolean contains(Issue issue)`
  - `Optional<String> findWarning()`: empty before the first poll and for a normal factory
- `Optional<String> Worker.findFeatureWarning()`

- [ ] **Step 1: Write the failing tests** in `FeatureScopeTest`. The open features are #170 and #200. Check each cell:

| Issue | Normal factory | Factory of #170 |
|---|---|---|
| #170, with the label `factory:feature` | false | false |
| A sub-issue of #170 | false | true |
| A sub-issue of #200 | false | false |
| A sub-issue of #300, which has no label | true | false |
| No parent | true | false |

Then, for the factory of #170 without #170 in the list: `contains` gives false for its sub-issue, and `findWarning()` is
`The feature issue #170 is closed, or it does not have the label factory:feature. The factory starts no action.`
A normal factory gives true for this sub-issue.

- [ ] **Step 2: Write the failing tests** in `FeatureFactoryTest`. Use the setup of `WorkerTest`: a fake GitHub, real
  local git repositories, and one login for all the workers. Each worker has its own clone, gatekeeper, and work folder.
  - `eachIssueGetsWorkFromOneWorkerOnly`: #7 is a sub-issue of #170, and #8 has no parent. Poll the two workers. The
    record of #7 has the feature, the record of #8 has none, and each issue has one status comment.
  - `ignoresAnIssueOutsideTheFeature`: the feature worker leaves #8 without an assignee, a comment, and a card.
  - `stopsAfterTheActionWhenTheFeatureCloses`: the feature closes during the action `coding`, and a poll runs. The
    action ends, no next action starts, and `findFeatureWarning()` is present.
  - `continuesWhenTheFeatureOpensAgain`: after `reopenIssue(170)`, the next poll continues the issue, and the warning is
    empty.
  - `aFailedReadOfTheFeaturesStopsThePoll`: the second list fails with a `GitHubException`, and no issue starts.
- [ ] **Step 3: Run** the two classes. Expected: a compilation failure.
- [ ] **Step 4: Implement.** `readLabeledIssues` reads the list of `factory` first, and then the open issues with
  `factory:feature`. It then filters with `isForAHuman` and with the scope. `runIssue` checks the scope at the same
  place as `isForAHuman`. `FeatureScope` keeps the numbers in a `volatile` immutable set, because the issue threads read
  it. The board gets the warning of the feature, or else `definitions.warning()`. The worker logs the warning one time
  for each change.
- [ ] **Step 5: Correct** the counts of `GitHubRequestBudgetTest`: each poll has one more conditional read of the list
  of issues. No other count can change.
- [ ] **Step 6: Run** `./mvnw -q test -Dtest='Feature*Test,WorkerTest,GitHubRequestBudgetTest'`. Expected: PASS.
- [ ] **Step 7: Commit.** Message: `Take only the sub-issues of the feature`

---

### Task 6: The block of a record of another target

**Files:**
- Create: `M/worker/OtherTargetBlock.java`
- Modify: `M/worker/Worker.java` (`findStartableRecord`)
- Test: `T/worker/FeatureFactoryTest.java`

**Interfaces, produced:** `OtherTargetBlock` with
`Optional<IssueRecord> blockIfNeeded(Issue issue, IssueRecord record)`. It gives the blocked record when the record has
another target, and empty when the normal work continues. The builder selects the constructor parameters.

- [ ] **Step 1: Write the failing tests**
  - `blocksARecordOfTheNormalFactory`: the normal worker starts #7. Then #7 becomes a sub-issue of #170. The feature
    worker moves it to `blocked`. The newest note is exactly:
    ``This issue started for another target branch. To start it again for `feature/isolation`, delete the branch `factory/issue-7` on GitHub, and then add the label `factory:start-again`.``
  - `blocksARecordOfAFeatureInTheNormalFactory`: the other direction. The note names `main`.
  - `blocksARecordOfAnotherFeatureBranch`: the same feature issue, and another branch.
  - `continueBlocksTheIssueAgain`: a continue request on the blocked card runs no action, and the request goes away.
  - `aBlockedRecordCostsNoMoreWrites`: a second poll writes no comment.
  - `blocksARecordWhoseDefinitionDoesNotLoad`: the record has the version `local:` and 64 zeros. The issue goes to
    `blocked`, and Start again then makes a queued record with the current version.
  - `startAgainTakesTheCurrentFeature`: after the deletion of the branch, the label `factory:start-again` gives a record
    with the feature of this worker. The new pull request has the base `feature/isolation`.
  - `aLateResultOfTheOtherFactoryGetsASecondBlock`: write the old record over the block. The next poll blocks again.
  - `aMergedOrFinishedRecordGetsNoBlock`: a record in the finish state, and a record with a merged pull request, end in
    the finish state.
  - `aTakeoverOfAnotherTargetIsBlocked`: the earlier record is from the account `alice` and has no feature.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=FeatureFactoryTest`. Expected: the new tests fail.
- [ ] **Step 3: Implement.** Call `blockIfNeeded` in `findStartableRecord` after Start again and before Enter. A present
  result goes to the board, and the issue does not start. The steps of the block:
  1. Return empty when the features are equal, or the record is in the finish state.
  2. Return the record without a write when it is in the block target, has this note as its newest note, and has no
     continue request.
  3. Return empty when GitHub merged the pull request of the record.
  4. When the definition of the record does not load, give the record the current definition version. Without a current
     version, return the record without a write, so that a later poll tries again.
  5. Close an open live session. Move the record to the block target, set the newest note, publish, and clear the
     continue request. The record keeps its old feature. `moveToBlockTarget` adds no note to a record that is in the
     block target already, so set the note separately.
- [ ] **Step 4: Run** `./mvnw -q test -Dtest='FeatureFactoryTest,WorkerTest'`. Expected: PASS.
- [ ] **Step 5: Commit.** Message: `Block an issue that started for another target branch`

---

### Task 7: The merge and the end of a sub-issue

**Files:**
- Modify: `M/merge/Merger.java` (`pushAndSquashMerge`), `M/workflow/FinishAction.java`
- Test: `T/merge/MergerTest.java`, `T/worker/FeatureFactoryTest.java`

- [ ] **Step 1: Write the failing tests**

```java
    @Test
    void refusesAPullRequestWithAnotherBase() {
        gitHub.changeBaseByAPerson(pullRequest.number(), "develop");

        MergeResult result = merger.merge(worktree, record);

        assertThat(result).isEqualTo(new MergeResult.Failed("The pull request #" + pullRequest.number()
                + " goes to the branch develop, and not to the target branch main."));
        assertThat(gitHub.squashMergeCalls()).isEmpty();
    }
```

Use the names and the setup of `mergesWhenTheBaseDidNotMove`. In `FeatureFactoryTest`:
  - `mergesASubIssueIntoTheFeatureBranchAndClosesIt`: run #7 to its end. The base of the pull request is
    `feature/isolation`, `main` does not move, `closedByTheFactory()` is `[7]`, #7 has no label `factory`, and #170 stays
    open.
  - `closesTheSubIssueAgainAfterAFailedClose`: after `failTheNextClose()`, #7 is open and keeps the label `factory`. The
    next poll closes it and removes the label.
  - `theNormalFactoryClosesNoIssue`: `closedByTheFactory()` is empty after #8 ends.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest='MergerTest,FeatureFactoryTest'`. Expected: the new tests fail.
- [ ] **Step 3: Implement.** The merger reads the base in each merge attempt, directly before `squashMerge`, so that a
  late change by a person also counts. `FinishAction` calls `closeIssue` only when the configuration has a feature. The
  call is between the withdrawal of the approval and the removal of the label `factory`.
- [ ] **Step 4: Run** the same classes and `IssueWorkflowTest`. Expected: PASS.
- [ ] **Step 5: Commit.** Message: `Check the base before the merge, and close a finished sub-issue`

---

### Task 8: The board and the documents

**Files:**
- Modify: `M/web/PageModel.java`, `PageModelSource.java`, `BoardPage.java`, and the style of the class `repository`
- Create: `docs/feature-factory.md`
- Modify: `README.md`, `docs/glossary.md`, `docs/issues-and-labels.md`, `docs/multiple-factories.md`,
  `docs/configuration.md`, `docs/web-page.md`
- Test: `T/web/BoardPageTest.java`, `T/web/PageModelSourceTest.java`

**Interfaces, produced:** `PageModel` gets the last component `Optional<FeatureTarget> feature`.

- [ ] **Step 1: Write the failing tests.** `BoardPageTest.showsTheFeature`: the header contains
  `<span class="feature">Feature #170, branch feature/isolation</span>`. A branch with `<` is escaped. Without a feature,
  the page has no `class="feature"`. `PageModelSourceTest.readsTheFeatureOfTheConfiguration`.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest='BoardPageTest,PageModelSourceTest'`. Expected: a compilation failure.
- [ ] **Step 3: Implement**, and run the same tests. Expected: PASS.
- [ ] **Step 4: Write the documents.** Add the five terms of the spec to the glossary first. `docs/feature-factory.md`
  has these sections:
  1. When to use a feature factory.
  2. Start: upgrade all the factories first, create the feature issue and its sub-issues, start the worker, and then add
     the label `factory` to the sub-issues.
  3. Which factory takes which issue: the table of the spec.
  4. The folders, the board with a new port at each start, the slots of each worker, and the daily budget of each worker.
  5. `required-checks`: the workflows of GitHub must also run for pull requests to the feature branch.
  6. Update the feature branch: a person merges the normal target branch into it.
  7. Move a started issue: `factory:block`, wait for Blocked, delete `factory/issue-<n>`, change the parent, and add
     `factory:start-again`.
  8. End: open the last pull request, merge it, and close the feature issue. When it closes, a normal factory can take
     the open sub-issues that have the label `factory`.

  `README.md` gets a short section "A factory for one feature" with the command and the link, and a row in "Documents".
  The other pages get the new label, the options, and a link.
- [ ] **Step 5: Run all the tests.** Run `./mvnw verify -DforkCount=6`. Expected: `BUILD SUCCESS`. When a test fails only
  with 6 processes, run its class alone before you change code.
- [ ] **Step 6: Commit.** Message: `Show the feature on the board, and document the feature factory`

---

## Before the release

A person does this test, because it needs a real GitHub repository and real sessions:

1. Create a feature issue with two small sub-issues.
2. Start a normal factory and a feature factory on the same machine.
3. Add the label `factory` to the two sub-issues and to one normal issue.
4. Check that the sub-issues merge into the feature branch and close, and that the normal issue merges into `main`.
5. Repeat step 2 with the native program, because the record uses a new class.
