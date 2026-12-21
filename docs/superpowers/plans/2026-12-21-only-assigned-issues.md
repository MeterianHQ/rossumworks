# Only assigned issues: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** By default, the factory takes a new issue only when the issue is assigned to the account of its token.

**Architecture:** The key `only-assigned-issues` goes from `worker.yaml` into `FactoryConfiguration`. `Worker.claimIssue`
already leaves a new issue without an assignee when the factory is stopped. The same check now also applies when the
key is `true`. A small class remembers which issues have the log line.

**Tech Stack:** Java 21, Maven, JUnit 5, AssertJ, Jackson YAML.

**Spec:** `docs/superpowers/specs/2026-12-21-only-assigned-issues-design.md`

## Rules for all the tasks

- Work in `.worktree/only-assigned-issues`, on the branch `feature/only-assigned-issues`.
- Write all the text in Simplified Technical English. Use full names in the code, not `ctx` or `repo`.
- Run the full tests with `-DforkCount=6`. Surefire then runs the test classes in 6 processes. With one process, the
  tests need 5 minutes. When a test fails only with 6 processes, run its class alone before you change code.
- End each commit message with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Files

`M` is `src/main/java/com/meterian/factory`. `T` is `src/test/java/com/meterian/factory`.

| File | Responsibility |
|---|---|
| `M/configuration/FactoryConfiguration.java` | Holds the value and its default. |
| `M/configuration/ConfigurationSection.java` | Reads a boolean. |
| `M/configuration/ConfigurationLoader.java`, `M/setup/DefaultConfiguration.java` | Give the value. |
| `M/configuration/ConfigurationReport.java` | Prints the value. |
| `M/state/StatusComment.java` | Tells if the worker has a status comment, also a broken one. |
| `M/worker/UnassignedIssueNotices.java` (new) | Remembers the issues with the log line. |
| `M/worker/Worker.java` | Leaves a new issue without an assignee. |

---

### Task 1: The key in the configuration

**Files:** the five configuration files above, `factory.example.yaml`, and the tests that call
`new FactoryConfiguration(`.

- [ ] **Step 1: Write the failing tests**

Add to `T/configuration/ConfigurationLoaderTest.java`:

```java
    @Test
    void takesOnlyAssignedIssuesByDefault() throws Exception {
        assertThat(load(REQUIRED_KEYS).onlyAssignedIssues()).isTrue();
    }

    @Test
    void readsTheKeyOnlyAssignedIssues() throws Exception {
        assertThat(load(REQUIRED_KEYS + "only-assigned-issues: false\n").onlyAssignedIssues()).isFalse();
        assertThat(load(REQUIRED_KEYS + "only-assigned-issues: true\n").onlyAssignedIssues()).isTrue();
    }

    @Test
    void refusesAValueOfOnlyAssignedIssuesThatIsNotABoolean() {
        assertThatThrownBy(() -> load(REQUIRED_KEYS + "only-assigned-issues: sometimes\n"))
                .isInstanceOf(ConfigurationException.class)
                .hasMessage("Configuration key only-assigned-issues must be true or false.");
    }
```

Add to `T/configuration/ConfigurationReportTest.java`:

```java
    @Test
    void showsTheKeyOnlyAssignedIssues() {
        assertThat(ConfigurationReport.describe(DEFAULTS, Set.of()))
                .contains("  only-assigned-issues: true (default)");
        assertThat(ConfigurationReport.describe(DEFAULTS, Set.of("only-assigned-issues")))
                .contains("  only-assigned-issues: true (worker.yaml)");
    }
```

Add to `T/setup/DefaultConfigurationTest.java`:

```java
    @Test
    void takesOnlyAssignedIssues() {
        FactoryConfiguration configuration = DefaultConfiguration.forRepository(REPOSITORY, Path.of("/home/user"));

        assertThat(configuration.onlyAssignedIssues()).isTrue();
    }
```

- [ ] **Step 2: Run the tests and see the failure**

Run: `./mvnw -q test -Dtest='Configuration*Test,DefaultConfigurationTest'`
Expected: a compilation error, because `onlyAssignedIssues()` does not exist.

- [ ] **Step 3: Write the code**

`FactoryConfiguration.java`: add the last component and the constant.

```java
        Optional<WebSettings> web,
        List<String> terminalCommand,
        boolean onlyAssignedIssues) {

    public static final List<String> DEFAULT_TERMINAL_COMMAND = List.of("gnome-terminal", "--");
    public static final boolean DEFAULT_ONLY_ASSIGNED_ISSUES = true;
```

`ConfigurationSection.java`, after `findNumber`:

```java
    Optional<Boolean> findBoolean(String key) throws ConfigurationException {
        if (!containsKey(key)) {
            return Optional.empty();
        }
        JsonNode child = node.get(key);
        if (!child.isBoolean()) {
            throw createInvalidKeyException(key, "must be true or false");
        }
        return Optional.of(child.asBoolean());
    }
```

`ConfigurationLoader.load`: replace the last argument `readTerminalCommand(root));` with:

```java
                readTerminalCommand(root),
                root.findBoolean("only-assigned-issues").orElse(FactoryConfiguration.DEFAULT_ONLY_ASSIGNED_ISSUES));
```

`DefaultConfiguration.forRepository`: replace the last argument with:

```java
                FactoryConfiguration.DEFAULT_TERMINAL_COMMAND,
                FactoryConfiguration.DEFAULT_ONLY_ASSIGNED_ISSUES);
```

`ConfigurationReport.writeLines`, after the line of `live-directory`:

```java
        addLine("only-assigned-issues", String.valueOf(configuration.onlyAssignedIssues()));
```

`factory.example.yaml`, after the line of `live-directory`:

```yaml
# only-assigned-issues: false           # optional, default: true; false also takes an issue without an assignee
```

- [ ] **Step 4: Change the existing constructor calls in the tests**

Give `false` in the tests of the worker and of the page. These tests use issues without an assignee, and they test
other behaviour.

```bash
sed -i -E '/new FactoryConfiguration\(/,/;$/ s/FactoryConfiguration\.DEFAULT_TERMINAL_COMMAND\)/FactoryConfiguration.DEFAULT_TERMINAL_COMMAND, false)/' \
  $(grep -rl 'new FactoryConfiguration(' src/test/java)
sed -i 's/DEFAULTS\.terminalCommand())/DEFAULTS.terminalCommand(), DEFAULTS.onlyAssignedIssues())/' \
  src/test/java/com/meterian/factory/configuration/ConfigurationReportTest.java
```

- [ ] **Step 5: Run the tests and see them pass**

Run: `./mvnw -q test -Dtest='Configuration*Test,DefaultConfigurationTest,MainTest'`
Expected: exit code 0.

- [ ] **Step 6: Commit**

```bash
git add src factory.example.yaml
git commit -m "Add the key only-assigned-issues to the configuration"
```

---

### Task 2: A broken status comment is not a new issue

**Files:** `M/state/StatusComment.java`, `M/worker/Worker.java`, `T/worker/WorkerTest.java`.

- [ ] **Step 1: Write the failing test**

Add to `WorkerTest`, after `aStoppedFactoryAssignsAgainAnIssueWithItsRecord`:

```java
    @Test
    void aStoppedFactoryAssignsAgainAnIssueWithABrokenRecord() {
        gitHub.addCommentBy(ISSUE, WORKER_LOGIN, BROKEN_STATUS_COMMENT);
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        factorySwitch().requestStop();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
    }
```

Add the constant next to `BROKEN_RECORD_NOTE`. Use it also in `neverQueuesAnIssueWithABrokenRecordAgain`:

```java
    private static final String BROKEN_STATUS_COMMENT =
            "**Factory status:** Queued\n\n<!-- factory-record\n{broken\n-->";
```

- [ ] **Step 2: Run the test and see the failure**

Run: `./mvnw -q test -Dtest='WorkerTest#aStoppedFactoryAssignsAgain*'`
Expected: the new test fails, because the list of the assignees is empty.

- [ ] **Step 3: Write the code**

`StatusComment.java`, after `hasBrokenRecord`:

```java
    /** True when the worker has a status comment, also when its record does not parse. */
    public static boolean hasStatusComment(List<IssueComment> comments, String workerLogin) {
        return findNewestStatusComment(comments, workerLogin).isPresent();
    }
```

`Worker.java`: replace `isNewIssueOfAStoppedFactory` and its Javadoc with:

```java
    /** An issue is not new when the factory works on it, or has a status comment on it. */
    private boolean isNewIssueWithoutAssignee(Issue issue) {
        return issue.assignees().isEmpty() && !isInWork(issue.number())
                && !StatusComment.hasStatusComment(gitHub.comments(issue.number()), workerLogin);
    }
```

In `claimIssue`, replace the first condition with:

```java
        if (factorySwitch.isStopRequested() && isNewIssueWithoutAssignee(issue)) {
            return Optional.empty();
        }
```

- [ ] **Step 4: Run the tests and see them pass**

Run: `./mvnw -q test -Dtest='WorkerTest#aStoppedFactory*+neverQueuesAnIssueWithABrokenRecordAgain'`
Expected: exit code 0.

- [ ] **Step 5: Commit**

```bash
git add src
git commit -m "Count a broken status comment as a status comment in the claim"
```

---

### Task 3: The memory of the log line

**Files:** create `M/worker/UnassignedIssueNotices.java` and `T/worker/UnassignedIssueNoticesTest.java`.

- [ ] **Step 1: Write the failing test**

```java
package com.meterian.factory.worker;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class UnassignedIssueNoticesTest {

    private final UnassignedIssueNotices notices = new UnassignedIssueNotices();

    @Test
    void eachIssueGetsOneNotice() {
        assertThat(notices.remember(7)).isTrue();
        assertThat(notices.remember(7)).isFalse();
        assertThat(notices.remember(8)).isTrue();
    }

    @Test
    void aForgottenIssueGetsItsNoticeAgain() {
        notices.remember(7);

        notices.forget(7);

        assertThat(notices.remember(7)).isTrue();
    }

    @Test
    void onlyTheKeptIssuesRememberTheirNotice() {
        notices.remember(7);
        notices.remember(8);

        notices.forgetAllExcept(Set.of(8));

        assertThat(notices.remember(7)).isTrue();
        assertThat(notices.remember(8)).isFalse();
    }
}
```

- [ ] **Step 2: Run the test and see the failure**

Run: `./mvnw -q test -Dtest=UnassignedIssueNoticesTest`
Expected: a compilation error, because the class does not exist.

- [ ] **Step 3: Write the class**

Only the thread of the poll uses the class, so it needs no lock.

```java
package com.meterian.factory.worker;

import java.util.HashSet;
import java.util.Set;

/** The issues with a log line about their missing assignee, so that each poll does not write the line again. */
final class UnassignedIssueNotices {

    private final Set<Integer> issuesWithNotice = new HashSet<>();

    /** @return true when the issue has no notice yet */
    boolean remember(int issueNumber) {
        return issuesWithNotice.add(issueNumber);
    }

    void forget(int issueNumber) {
        issuesWithNotice.remove(issueNumber);
    }

    /** An issue that left the poll needs no memory. */
    void forgetAllExcept(Set<Integer> issueNumbers) {
        issuesWithNotice.retainAll(issueNumbers);
    }
}
```

- [ ] **Step 4: Run the test and see it pass**

Run: `./mvnw -q test -Dtest=UnassignedIssueNoticesTest`
Expected: exit code 0.

- [ ] **Step 5: Commit**

```bash
git add src
git commit -m "Add the memory of the notices for issues without an assignee"
```

---

### Task 4: The worker leaves a new issue without an assignee

**Files:** `M/worker/Worker.java`, `T/worker/WorkerTest.java`, `T/worker/GitHubRequestBudgetTest.java`.

- [ ] **Step 1: Write the failing tests of the behaviour**

In `WorkerTest`, replace `createConfiguration` with these two methods:

```java
    private FactoryConfiguration createConfiguration(int parallelIssues, Duration pollInterval) {
        return createConfiguration(parallelIssues, pollInterval, false);
    }

    private FactoryConfiguration createConfiguration(int parallelIssues, Duration pollInterval,
                                                     boolean onlyAssignedIssues) {
        return new FactoryConfiguration(createRepositoryName(),
                temporaryDirectory.resolve("work"), temporaryDirectory.resolve("gatekeeper.git"),
                temporaryDirectory.resolve("live"), new WorkerLimits(parallelIssues, pollInterval, 0.90), Map.of(),
                IsolationMode.SAME_USER, ClaudeSettings.createDefaults(), Optional.empty(),
                FactoryConfiguration.DEFAULT_TERMINAL_COMMAND, onlyAssignedIssues);
    }

    private Worker createWorkerForAssignedIssues() {
        return createWorker(new FakeAgentRunner(), createConfiguration(0, Duration.ofSeconds(60), true));
    }
```

Add these tests after `pollAssignsAnIssueWithoutAssignee`. That test covers the value `false`.

```java
    @Test
    void leavesANewIssueWithoutAssigneeUntouched() {
        Worker worker = createWorkerForAssignedIssues();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).isEmpty();
        assertThat(gitHub.commentsOf(ISSUE)).isEmpty();
        assertThat(gitHub.columnOf(ISSUE)).isEmpty();
        assertThat(findCard(board, ISSUE)).isEmpty();
    }

    @Test
    void takesTheIssueAfterTheAssignmentToTheWorker() {
        Worker worker = createWorkerForAssignedIssues();
        worker.pollOnce();
        gitHub.assignBy(ISSUE, WORKER_LOGIN);

        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isPresent();
        assertThat(findCard(board, ISSUE)).isPresent();
    }

    @Test
    void assignsAStartedIssueAgainWhenItLosesItsAssignee() {
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        Worker worker = createWorkerForAssignedIssues();
        worker.pollOnce();
        gitHub.unassign(ISSUE, WORKER_LOGIN);

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
        assertThat(findCard(board, ISSUE)).isPresent();
    }

    @Test
    void assignsAndBlocksAnUnassignedIssueWithABrokenRecord() {
        gitHub.addCommentBy(ISSUE, WORKER_LOGIN, BROKEN_STATUS_COMMENT);
        Worker worker = createWorkerForAssignedIssues();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
        assertThat(readRecord(ISSUE).orElseThrow().state()).isEqualTo("blocked");
    }

    @Test
    void leavesAnUnassignedIssueOfAnEarlierFactoryUntouched() {
        recordAnEarlierAssignmentOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review"));
        Worker worker = createWorkerForAssignedIssues();

        worker.pollOnce();

        assertThat(gitHub.assigneesOf(ISSUE)).isEmpty();
        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(statusComments(ISSUE)).hasSize(1);
    }
```

- [ ] **Step 2: Write the failing test of the log line**

`GitHubRequestBudgetTest` already collects the log of the worker in `workerLog`. Give its `createWorker` the new value:

```java
    private Worker createWorker(FakeAgentRunner agent, String mainFile) {
        return createWorker(agent, mainFile, false);
    }

    private Worker createWorker(FakeAgentRunner agent, String mainFile, boolean onlyAssignedIssues) {
```

The second method keeps the earlier body. Replace `false` with `onlyAssignedIssues` in its
`new FactoryConfiguration(` call. Then add:

```java
    private static final String NO_ASSIGNEE_LINE = "The issue #7 has the label factory but no assignee."
            + " Assign it to factory-bot to start the work.";

    private long countNoAssigneeLines() {
        return workerLog.stream().filter(NO_ASSIGNEE_LINE::equals).count();
    }

    @Test
    void anUnassignedIssueGetsOneLogLineAndCheapReads() {
        worker = createWorker(new FakeAgentRunner(), mainFileFor(BUILD_COMMAND), true);
        worker.pollOnce();

        List<Map<String, Integer>> countsByPoll = measurePolls(MEASURED_POLLS);

        assertThat(countNoAssigneeLines()).isEqualTo(1);
        assertThat(countsByPoll).allSatisfy(counts ->
                assertThat(counts).doesNotContainKey(COMMENTS_REQUEST));
        assertThat(countAllAnswers(countsByPoll, COMMENTS_REQUEST)).isEqualTo(MEASURED_POLLS);
    }

    @Test
    void anIssueThatComesBackGetsTheLogLineAgain() {
        worker = createWorker(new FakeAgentRunner(), mainFileFor(BUILD_COMMAND), true);
        worker.pollOnce();
        fakeGitHub.assignBy(ISSUE, "alice");
        worker.pollOnce();
        fakeGitHub.unassign(ISSUE, "alice");

        worker.pollOnce();

        assertThat(countNoAssigneeLines()).isEqualTo(2);
    }

    @Test
    void aStoppedFactoryWritesNoLineAboutTheAssignee() {
        worker = createWorker(new FakeAgentRunner(), mainFileFor(BUILD_COMMAND), true);
        new FactorySwitch(temporaryDirectory.resolve("work")).requestStop();
        worker = createWorker(new FakeAgentRunner(), mainFileFor(BUILD_COMMAND), true);

        worker.pollOnce();

        assertThat(countNoAssigneeLines()).isZero();
    }
```

- [ ] **Step 3: Run the tests and see the failure**

Run: `./mvnw -q test -DforkCount=2 -Dtest='WorkerTest,GitHubRequestBudgetTest'`
Expected: these tests fail, because the worker assigns the issue: `leavesANewIssueWithoutAssigneeUntouched`,
`leavesAnUnassignedIssueOfAnEarlierFactoryUntouched`, `anUnassignedIssueGetsOneLogLineAndCheapReads`, and
`anIssueThatComesBackGetsTheLogLineAgain`. The other new tests pass already: they protect behaviour that stays.

- [ ] **Step 4: Write the code in `Worker.java`**

Add the field next to `startRefusals`:

```java
    private final UnassignedIssueNotices unassignedIssueNotices = new UnassignedIssueNotices();
```

In `pollOnce`, after `startRefusals.forgetAllExcept(labeledNumbers);`:

```java
            unassignedIssueNotices.forgetAllExcept(labeledNumbers);
```

In `claimIssue`, replace the first condition with:

```java
        if (leavesNewIssuesWithoutAssignee() && isNewIssueWithoutAssignee(issue)) {
            reportMissingAssignee(issue.number());
            return Optional.empty();
        }
        unassignedIssueNotices.forget(issue.number());
```

Add before `isNewIssueWithoutAssignee`:

```java
    /** Another factory, or a person, can then take the issue. */
    private boolean leavesNewIssuesWithoutAssignee() {
        return configuration.onlyAssignedIssues() || factorySwitch.isStopRequested();
    }

    /** An assignment does not start the work of a stopped factory, so a stopped factory writes no line. */
    private void reportMissingAssignee(int issueNumber) {
        if (!factorySwitch.isStopRequested() && unassignedIssueNotices.remember(issueNumber)) {
            LOGGER.log(System.Logger.Level.INFO, "The issue #{0} has the label factory but no assignee."
                    + " Assign it to {1} to start the work.", String.valueOf(issueNumber), workerLogin);
        }
    }
```

In the Javadoc of `pollOnce`, replace the last sentence with:

```java
     * request. A stopped factory starts no issue. A stopped factory, and a factory with only-assigned-issues, leave
     * a new issue without an assignee untouched.
```

- [ ] **Step 5: Run the tests and see them pass**

Run: `./mvnw -q test -DforkCount=2 -Dtest='WorkerTest,GitHubRequestBudgetTest'`
Expected: exit code 0.

- [ ] **Step 6: Commit**

```bash
git add src
git commit -m "Take a new issue only when it is assigned to the account of the token"
```

---

### Task 5: The documents

**Files:** `README.md`, and in `docs`: `configuration.md`, `issues-and-labels.md`, `multiple-factories.md`, `faq.md`,
`web-page.md`, `tutorial.md`.

- [ ] **Step 1: `configuration.md`**

In the table of `worker.yaml`, after `live-directory`:

```markdown
| `only-assigned-issues` | `true` (the default) or `false`. With `true`, the factory takes a new issue only when the issue is assigned to the account of its token. With `false`, the factory also takes a new issue without an assignee. See [More than one factory](multiple-factories.md). |
```

In the table of the default values, after `live-directory`:

```markdown
| `only-assigned-issues` | `true` |
```

In the example of the printed configuration, after the line of `work-directory`:

```
  only-assigned-issues: true (default)
```

- [ ] **Step 2: `issues-and-labels.md`**

Replace the two paragraphs of "Give an issue to the factory" with:

```markdown
1. Assign the issue to the GitHub account of the token of the worker.
2. Add the label `factory` to the issue.

At its next poll, the worker writes the status comment on the issue. Then the issue follows the
[workflow](../README.md).

The worker does not touch a new issue without an assignee. It writes one line about the issue in its output. To let
the factory also take these issues, set `only-assigned-issues: false`. See [Configuration](configuration.md).

The factory needs no GitHub Project. An issue that is assigned to another person gets no work. See
[More than one factory](multiple-factories.md).
```

In the table of the GitHub app, replace the first row with:

```markdown
| Give an issue to the factory | Assign the issue to the account of the token. Then add the label `factory`. |
```

- [ ] **Step 3: `multiple-factories.md`**

In the introduction, replace "each factory assigns an issue to the account of its token" with "each factory works only
on the issues of the account of its token".

Replace the first two items of "How a factory takes an issue" with:

```markdown
- A factory takes an issue that has the label `factory` and that is assigned to the account of its token.
- A factory does not touch a new issue without an assignee. An issue is new when it has no status comment of this
  factory.
- With `only-assigned-issues: false`, a factory also takes a new issue without an assignee. It assigns the issue to
  the account of its token. Then it reads the issue again. See [Configuration](configuration.md).
```

Replace the item about the stopped factory with:

```markdown
- An issue with a status comment of this factory is not new. When this issue loses its assignee, the factory assigns
  it to the account of its token again. To stop the work, add the label `factory:block`.
- A stopped factory never takes a new issue without an assignee. It does not assign the issue, and it writes nothing
  on it.
```

In "Give an issue to another person", replace the second item and the paragraph after it with:

```markdown
- If you remove the old assignee first, the issue has no assignee. The old factory can then assign the issue to its
  account again. A factory with `only-assigned-issues: false` can also take the issue.

Always assign the issue in one edit.
```

At the start of "Upgrade", add:

```markdown
From the version 0.8.0, a factory does not take a new issue without an assignee. The issues that the factory started
continue. After the upgrade, assign the waiting issues, or set `only-assigned-issues: false`.
```

- [ ] **Step 4: `faq.md` and `web-page.md`**

`faq.md`, in "Is the board a Trello board": replace "A card shows when you add the label `factory` to an issue on
GitHub." with "A card shows when you assign an issue to the account of the token and add the label `factory`."

`faq.md`, in "can more than one factory start work on it": replace the first two items with:

```markdown
- A factory takes an issue with the label `factory` that is assigned to the account of its token. By default, it does
  not touch a new issue without an assignee.
- With `only-assigned-issues: false`, a factory also takes a new issue without an assignee. Two factories can then
  assign the issue at the same time. The factory with the earliest "assigned" event wins. The other factory removes
  its account from the assignees, and does no work on the issue.
```

`web-page.md`: replace the item "The worker does not touch a new issue ..." with:

```markdown
- The worker does not touch a new issue with the label `factory` and no assignee. It does not assign the issue, writes no
  status comment, and shows no card. Thus another factory can take the issue. With `only-assigned-issues: false`, the
  worker takes it at the first poll after **Start**, if no other factory took it first.
```

- [ ] **Step 5: `README.md` and `tutorial.md`**

`README.md`, the first two steps of the workflow:

```markdown
1. You assign an issue to the GitHub account of the token of the worker, and you add the label `factory`.
2. At its next poll, the worker takes the issue. It writes the status comment on the issue.
```

`README.md`: replace "To give the factory an issue, add the label `factory` to the issue on GitHub." with "To give the
factory an issue, assign the issue to the account of the token on GitHub, and add the label `factory`."

`tutorial.md`: put a step before each step that adds the label. Use the text "Assign the issue to the account of the
token." Then number the later steps again. In the section about the two parallel issues, the new first step is:
"Assign the two new issues to the account of the token." In that section, the text "Do steps 4 to 6 again" becomes
"Do steps 5 to 7 again".
In the section about the block, the text "Wait as in step 2" becomes "Wait as in step 3".

`tutorial.md`, in "Problems": replace "Make sure that the issue has no assignee." with "Make sure that the issue is
assigned to the account of the token."

- [ ] **Step 6: Check the other documents**

Run: `grep -rnE 'no assignee|without an assignee|label .factory. ' README.md docs/*.md`
Expected: each result agrees with the spec. The spec names `getting-started.md`, `comparison.md`, and `cool-parts.md`
for a check. Their current text is correct, so they need no change.

- [ ] **Step 7: Commit**

```bash
git add README.md docs
git commit -m "Describe the key only-assigned-issues"
```

---

### Task 6: The full check

- [ ] **Step 1: Run the full build**

Run: `./mvnw -q verify -DforkCount=6`
Expected: exit code 0.

- [ ] **Step 2: Look at the full change**

Run: `git diff origin/main --stat && git status --short`
Expected: only the files of this plan and of the spec, and a clean worktree.

- [ ] **Step 3: Ask the owner before the push and the pull request**

The description of the pull request must tell that the change is not compatible with the earlier behaviour. GitHub
writes the first release notes of 0.8.0 from the pull requests. Give the two solutions: assign the issues, or set
`only-assigned-issues: false`.
