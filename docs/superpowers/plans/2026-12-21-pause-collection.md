# Pause the Collection of New Issues Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A second control on the board pauses the collection of new issues. The cards on the board continue.

**Architecture:** A new class `CollectionSwitch` holds the setting in a marker file, as `FactorySwitch` does. The
worker asks one method, `collectsNewIssues`, at the three places where it takes a new issue. The page shows the
setting and changes it with two POST paths.

**Tech Stack:** Java 21, JUnit 5, AssertJ, the HTTP server of the JDK, plain CSS. Build: `./mvnw verify`.

**Spec:** `docs/superpowers/specs/2026-12-21-pause-collection-design.md`

**Rules for all tasks:**

- Work in `/home/bbossola/projects/rocksolid/code/rossumworks/.worktree/pause-collection`.
- Obey `CLAUDE.md`: Simplified Technical English, full names, small methods, comments of one line.
- Lines have 120 characters or less in new code.
- End each commit message with the attribution lines of the session.

## File structure

| File | Change |
|---|---|
| `src/main/java/com/meterian/factory/board/CollectionSwitch.java` | New. Holds the setting and its marker file. |
| `src/main/java/com/meterian/factory/worker/Worker.java` | Collects a new issue only when the collection is on. |
| `src/main/java/com/meterian/factory/Main.java` | Makes the switch once, and gives it to the worker and the page. |
| `src/main/java/com/meterian/factory/web/SwitchHandler.java` | The new name of `FactorySwitchHandler`. Serves the four paths. |
| `src/main/java/com/meterian/factory/web/{WebServer,PageActions,PageModel,PageModelSource,BoardPage}.java` | Actions, value, and HTML. |
| `src/main/resources/web/page.css` | The layout of the two controls on all widths. |
| `docs/web-page.md`, `docs/glossary.md` | The documents. |

---

### Task 1: The switch

**Files:**
- Create: `src/main/java/com/meterian/factory/board/CollectionSwitch.java`
- Test: `src/test/java/com/meterian/factory/board/CollectionSwitchTest.java`

- [ ] **Step 1: Write the failing test**

```java
package com.meterian.factory.board;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CollectionSwitchTest {

    @TempDir
    Path temporaryDirectory;

    private Path workDirectory() {
        return temporaryDirectory.resolve("work");
    }

    @Test
    void aNewFactoryCollectsNewIssues() {
        assertThat(new CollectionSwitch(workDirectory()).isPaused()).isFalse();
    }

    @Test
    void aPauseStaysAfterARestart() {
        CollectionSwitch collectionSwitch = new CollectionSwitch(workDirectory());

        collectionSwitch.pause();

        assertThat(collectionSwitch.isPaused()).isTrue();
        assertThat(new CollectionSwitch(workDirectory()).isPaused()).isTrue();
    }

    @Test
    void aResumeStaysAfterARestart() {
        CollectionSwitch collectionSwitch = new CollectionSwitch(workDirectory());
        collectionSwitch.pause();

        collectionSwitch.resume();

        assertThat(collectionSwitch.isPaused()).isFalse();
        assertThat(new CollectionSwitch(workDirectory()).isPaused()).isFalse();
    }

    @Test
    void aPauseDoesNotStopTheFactory() {
        new CollectionSwitch(workDirectory()).pause();

        assertThat(new FactorySwitch(workDirectory()).isStopRequested()).isFalse();
    }

    @Test
    void aPauseWithoutItsMarkerFileChangesNothing() throws IOException {
        Files.writeString(workDirectory(), "a file in the place of the work folder");
        CollectionSwitch collectionSwitch = new CollectionSwitch(workDirectory());

        assertThatThrownBy(collectionSwitch::pause).isInstanceOf(UncheckedIOException.class);

        assertThat(collectionSwitch.isPaused()).isFalse();
    }

    @Test
    void aResumeThatCannotDeleteTheMarkerFileChangesNothing() throws IOException {
        Path marker = workDirectory().resolve(CollectionSwitch.MARKER_NAME);
        Files.createDirectories(marker.resolve("a folder that is not empty"));
        CollectionSwitch collectionSwitch = new CollectionSwitch(workDirectory());

        assertThatThrownBy(collectionSwitch::resume).isInstanceOf(UncheckedIOException.class);

        assertThat(collectionSwitch.isPaused()).isTrue();
    }
}
```

- [ ] **Step 2: Run the test and see the failure**

Run: `./mvnw -q test -Dtest=CollectionSwitchTest`
Expected: a compile error, `cannot find symbol: class CollectionSwitch`.

- [ ] **Step 3: Write the class**

```java
package com.meterian.factory.board;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Tells if the owner paused the collection of new issues. A pause changes nothing for the cards on the board. A
 * local marker file keeps the pause after a restart of the worker.
 */
public final class CollectionSwitch {

    static final String MARKER_NAME = "collection-paused";

    private final Path markerFile;
    private boolean paused;

    public CollectionSwitch(Path workDirectory) {
        this.markerFile = workDirectory.resolve(MARKER_NAME);
        this.paused = Files.exists(markerFile);
    }

    public synchronized boolean isPaused() {
        return paused;
    }

    /** @throws UncheckedIOException when the marker file cannot be written: the state does not change */
    public synchronized void pause() {
        try {
            Files.createDirectories(markerFile.getParent());
            Files.writeString(markerFile, "");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        paused = true;
    }

    /** @throws UncheckedIOException when the marker file cannot be deleted: the state does not change */
    public synchronized void resume() {
        try {
            Files.deleteIfExists(markerFile);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        paused = false;
    }
}
```

- [ ] **Step 4: Run the test**

Run: `./mvnw -q test -Dtest=CollectionSwitchTest`
Expected: PASS, 6 tests.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/meterian/factory/board/CollectionSwitch.java src/test/java/com/meterian/factory/board/CollectionSwitchTest.java
git commit -m "Add the switch that pauses the collection of new issues"
```

---

### Task 2: The worker

**Files:**
- Modify: `src/main/java/com/meterian/factory/worker/Worker.java`
- Modify: `src/main/java/com/meterian/factory/Main.java:129-145,392-394`
- Test: `src/test/java/com/meterian/factory/worker/WorkerTest.java`
- Test: `src/test/java/com/meterian/factory/worker/GitHubRequestBudgetTest.java:199-201`

- [ ] **Step 1: Give the switch to the worker in the tests**

In `WorkerTest`, import `com.meterian.factory.board.CollectionSwitch`. Add this method after `factorySwitch()`,
and add the field `private CollectionSwitch collectionSwitch;` after the field `factorySwitch`:

```java
    private CollectionSwitch collectionSwitch() {
        if (collectionSwitch == null) {
            collectionSwitch = new CollectionSwitch(temporaryDirectory.resolve("work"));
        }
        return collectionSwitch;
    }
```

In the last `createWorker` method, replace `board, factorySwitch(), lostIssues,` with
`board, factorySwitch(), collectionSwitch(), lostIssues,`.

In `GitHubRequestBudgetTest`, import `CollectionSwitch`, and replace the end of `createWorker` with:

```java
        return new Worker(configuration, gitHub, workflow, versions, phaseStopper, pageRequests, WORKER_LOGIN,
                executor, liveSessions, clock, board, new FactorySwitch(temporaryDirectory.resolve("work")),
                new CollectionSwitch(temporaryDirectory.resolve("work")), lostIssues, CollectedEvents.discarded());
```

- [ ] **Step 2: Write the failing tests**

Add to `WorkerTest`, after `anIssueStartsAtTheFirstPollAfterTheStart`:

```java
    @Test
    void aPausedCollectionLeavesANewIssueUntouched() {
        FakeAgentRunner agent = new FakeAgentRunner();
        Worker worker = createWorker(agent, 2);
        collectionSwitch().pause();

        worker.pollOnce();

        assertThatTheIssueIsUntouched();
        assertThat(gitHub.assigneesOf(ISSUE)).isEmpty();
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void aPausedCollectionLeavesANewIssueThatAPersonAssignsToTheWorker() {
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        FakeAgentRunner agent = new FakeAgentRunner();
        Worker worker = createWorker(agent, 2);
        collectionSwitch().pause();

        worker.pollOnce();

        assertThatTheIssueIsUntouched();
        assertThat(gitHub.assigneesOf(ISSUE)).containsExactly(WORKER_LOGIN);
        assertThat(agent.requests()).isEmpty();
    }

    @Test
    void aPausedCollectionDoesNotTakeOverAnIssueOfAnEarlierOwner() {
        recordAnEarlierAssignmentOfAlice();
        addRecordOfAlice(RecordStates.move(RecordStates.queued(ISSUE), "review"));
        gitHub.assignBy(ISSUE, WORKER_LOGIN);
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        collectionSwitch().pause();

        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isEmpty();
        assertThat(statusComments(ISSUE)).hasSize(1);
    }

    @Test
    void aQueuedCardStartsWhileTheCollectionIsPaused() throws InterruptedException {
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        assertThat(readRecord(ISSUE).orElseThrow().column()).isEqualTo("queued");
        addLabeledIssue(OTHER_ISSUE);
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 2);
        collectionSwitch().pause();

        worker.pollOnce();
        waitUntil(() -> !agent.requests().isEmpty());
        waitForTheLoops();

        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).containsOnly(ISSUE);
        assertThat(readRecord(OTHER_ISSUE)).isEmpty();
    }

    @Test
    void aStartedCardContinuesWhileTheCollectionIsPaused() throws InterruptedException {
        createWorker(new FakeAgentRunner(), 0).pollOnce();
        IssueRecord started = RecordStates.move(readRecord(ISSUE).orElseThrow().withAgentSessionStarted(),
                "implement");
        gitHub.editComment(started.statusCommentId().orElseThrow(),
                StatusComment.render(started, LIMITS, RecordStates.REVIEW_NAMES));
        FakeAgentRunner agent = new FakeAgentRunner().thenChangeNothing();
        Worker worker = createWorker(agent, 2);
        collectionSwitch().pause();

        worker.pollOnce();
        waitUntil(() -> !agent.requests().isEmpty());
        waitForTheLoops();

        assertThat(agent.requests()).extracting(PhaseRequest::issueNumber).containsOnly(ISSUE);
    }

    @Test
    void theWorkerCollectsTheIssueAtTheFirstPollAfterTheResume() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        collectionSwitch().pause();
        worker.pollOnce();

        collectionSwitch().resume();
        worker.pollOnce();

        assertThat(readRecord(ISSUE)).isPresent();
        assertThat(findCard(board, ISSUE)).isPresent();
    }

    @Test
    void aStartOfTheFactoryDoesNotResumeTheCollection() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        collectionSwitch().pause();
        factorySwitch().requestStop();
        worker.pollOnce();

        factorySwitch().start();
        worker.pollOnce();

        assertThatTheIssueIsUntouched();
    }

    @Test
    void aResumeOfTheCollectionDoesNotStartTheFactory() {
        Worker worker = createWorker(new FakeAgentRunner(), 0);
        collectionSwitch().pause();
        factorySwitch().requestStop();
        worker.pollOnce();

        collectionSwitch().resume();
        worker.pollOnce();

        assertThatTheIssueIsUntouched();
    }

    private void assertThatTheIssueIsUntouched() {
        assertThat(gitHub.commentsOf(ISSUE)).isEmpty();
        assertThat(gitHub.columnOf(ISSUE)).isEmpty();
        assertThat(findCard(board, ISSUE)).isEmpty();
    }
```

Add to `GitHubRequestBudgetTest`, after `aStoppedFactoryWritesNoLineAboutTheAssignee`:

```java
    @Test
    void aPausedCollectionWritesNoLineAboutTheAssignee() {
        new CollectionSwitch(temporaryDirectory.resolve("work")).pause();
        worker = createWorker(new FakeAgentRunner(), mainFileFor(BUILD_COMMAND), true);

        worker.pollOnce();

        assertThat(countNoAssigneeLines()).isZero();
    }
```

- [ ] **Step 3: Add the constructor parameter only, and see the tests fail**

In `Worker`, import `com.meterian.factory.board.CollectionSwitch`. Add the field after `factorySwitch`:

```java
    private final CollectionSwitch collectionSwitch;
```

Change the last constructor line of parameters, and set the field after `this.factorySwitch = factorySwitch;`:

```java
                  BoardUpdates board, FactorySwitch factorySwitch, CollectionSwitch collectionSwitch,
                  LostIssues lostIssues, WorkerEvents events) {
```

```java
        this.collectionSwitch = collectionSwitch;
```

In `Main`, import `CollectionSwitch`. Add the component to `SharedState`, and give it its value:

```java
    record SharedState(BoardState board, ContextTracker contexts, PageRequests pageRequests, UsageTracker usage,
                       PhaseGuard guard, FactorySwitch factorySwitch, CollectionSwitch collectionSwitch,
                       LostIssues lostIssues, WorkerEvents events) {
```

```java
                    new FactorySwitch(configuration.workDirectory()),
                    new CollectionSwitch(configuration.workDirectory()), new LostIssues(), events);
```

Give it to the worker:

```java
                workerLogin, executor, liveSessions, Clock.systemUTC(), shared.board(), shared.factorySwitch(),
                shared.collectionSwitch(), shared.lostIssues(), shared.events());
```

Run: `./mvnw -q test -Dtest='WorkerTest,GitHubRequestBudgetTest'`
Expected: the new tests about an untouched issue, the takeover, the queued card, and the log line FAIL. All the
other tests pass.

- [ ] **Step 4: Use the switch at the places that take a new issue**

In `Worker`, replace `leavesNewIssuesWithoutAssignee` and `reportMissingAssignee`, and add `collectsNewIssues`:

```java
    /** Another factory, or a person, can then take the issue. */
    private boolean leavesNewIssuesWithoutAssignee() {
        return configuration.onlyAssignedIssues() || !collectsNewIssues();
    }

    /** A new issue has no record of this factory. The cards on the board do not depend on the collection. */
    private boolean collectsNewIssues() {
        return !factorySwitch.isStopRequested() && !collectionSwitch.isPaused();
    }

    /** Without the collection, an assignment does not start the work, so the worker writes no line. */
    private void reportMissingAssignee(int issueNumber) {
        if (collectsNewIssues() && unassignedIssueNotices.remember(issueNumber)) {
```

In `findStartableRecord`, replace the return of the branch `ownRecord.isEmpty()`:

```java
            return collectsNewIssues() ? takeIntoQueue(issue) : Optional.empty();
```

Replace the comment and the last line of `isTakeOverNeeded`:

```java
    /**
     * A newer record of another owner makes the own record out of date. Without an own record, the issue is new, so
     * a factory that does not collect new issues leaves it untouched.
     */
```

```java
        return ownRecord.isPresent() || collectsNewIssues();
```

Replace the last sentence of the comment of `pollOnce`:

```java
     * request. A stopped factory starts no issue. A stopped factory and a paused collection leave a new issue
     * untouched. With only-assigned-issues, the worker leaves a new issue without an assignee untouched.
```

- [ ] **Step 5: Run the tests**

Run: `./mvnw -q test -Dtest='WorkerTest,GitHubRequestBudgetTest'`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/meterian/factory/worker/Worker.java src/main/java/com/meterian/factory/Main.java src/test/java/com/meterian/factory/worker
git commit -m "Leave the new issues untouched while the collection is paused"
```

---

### Task 3: The two POST paths

**Files:**
- Rename: `src/main/java/com/meterian/factory/web/FactorySwitchHandler.java` to `SwitchHandler.java`
- Modify: `src/main/java/com/meterian/factory/web/WebServer.java`, `PageActions.java`, `src/main/java/com/meterian/factory/Main.java:490-491`
- Test: `src/test/java/com/meterian/factory/web/WebServerTest.java`

- [ ] **Step 1: Write the failing tests**

In `WebServerTest`, import `CollectionSwitch`, `java.nio.file.Files`, and `java.nio.file.Path` if they are not
there. Add the field `private CollectionSwitch collectionSwitch;` after `factorySwitch`. In `startServer`, add this
line after the line that sets `factorySwitch`:

```java
        collectionSwitch = new CollectionSwitch(temporaryDirectory.resolve("work"));
```

In `createPageActions(boolean)`, replace the second line:

```java
                factorySwitch, collectionSwitch, earlyPollRequests::incrementAndGet,
                DefinitionLookup.builtInOnly(BuiltInDefinition.load()));
```

Add the tests after `theFactorySwitchKnowsOnlyTwoActions`:

```java
    @Test
    void theOwnerPausesTheCollection() {
        HttpResponse<String> answer = postForm("/collection/pause", logIn(), "");

        assertThat(answer.statusCode()).isEqualTo(303);
        assertThat(answer.headers().firstValue("Location")).contains("/");
        assertThat(collectionSwitch.isPaused()).isTrue();
        assertThat(factorySwitch.isStopRequested()).isFalse();
    }

    @Test
    void theOwnerResumesTheCollectionAndTheWorkerPollsEarly() {
        collectionSwitch.pause();

        HttpResponse<String> answer = postForm("/collection/resume", logIn(), "");

        assertThat(answer.statusCode()).isEqualTo(303);
        assertThat(collectionSwitch.isPaused()).isFalse();
        assertThat(earlyPollRequests).hasValue(1);
    }

    @Test
    void theCollectionSwitchNeedsALogin() {
        assertThat(postForm("/collection/pause", Optional.empty(), "").statusCode()).isEqualTo(401);
        assertThat(collectionSwitch.isPaused()).isFalse();
    }

    @Test
    void theCollectionSwitchRefusesAnotherOrigin() {
        assertThat(post("/collection/pause", logIn(), "https://other.example").statusCode()).isEqualTo(403);
        assertThat(collectionSwitch.isPaused()).isFalse();
    }

    @Test
    void theCollectionSwitchKnowsOnlyTwoActions() {
        assertThat(postForm("/collection/other", logIn(), "").statusCode()).isEqualTo(404);
        assertThat(postForm("/collection/stop", logIn(), "").statusCode()).isEqualTo(404);
    }

    @Test
    void theCollectionSwitchAcceptsOnlyAPost() {
        assertThat(get("/collection/pause", logIn()).statusCode()).isEqualTo(405);
        assertThat(collectionSwitch.isPaused()).isFalse();
    }

    @Test
    void aPauseThatFailsGivesAMessage() throws IOException {
        Files.createDirectories(temporaryDirectory.resolve("work").resolve("collection-paused"));

        HttpResponse<String> answer = postForm("/collection/pause", logIn(), "");

        assertThat(answer.statusCode()).isEqualTo(500);
        assertThat(answer.body()).contains("The action failed. See the log of the worker.");
        assertThat(collectionSwitch.isPaused()).isFalse();
    }
```

- [ ] **Step 2: Run the tests and see the failure**

Run: `./mvnw -q test -Dtest=WebServerTest`
Expected: a compile error in the call of the constructor `PageActions`.

- [ ] **Step 3: Add the actions**

In `PageActions`, import `CollectionSwitch`, add the field `private final CollectionSwitch collectionSwitch;`
after `factorySwitch`, and change the constructor:

```java
    public PageActions(LabelWriter labels, PageRequests pageRequests, LiveSessions liveSessions,
            boolean liveModeAvailable, BoardState board, FactorySwitch factorySwitch,
            CollectionSwitch collectionSwitch, Runnable earlyPollRequest, DefinitionLookup definitions) {
```

```java
        this.collectionSwitch = collectionSwitch;
```

Add after `startFactory`:

```java
    /** The page shows the new state at once. The cards on the board continue. */
    public void pauseCollection() {
        collectionSwitch.pause();
        board.recordRequestChange();
    }

    /** The worker collects the waiting issues in about 2 seconds. */
    public void resumeCollection() {
        collectionSwitch.resume();
        board.recordRequestChange();
        earlyPollRequest.run();
    }
```

In `Main.createWebServer`, replace the last line of the `PageActions` call:

```java
                        shared.factorySwitch(), shared.collectionSwitch(), earlyPollRequest, definitions)));
```

- [ ] **Step 4: Make the handler general**

Run: `git mv src/main/java/com/meterian/factory/web/FactorySwitchHandler.java src/main/java/com/meterian/factory/web/SwitchHandler.java`

Replace its content:

```java
package com.meterian.factory.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.util.Map;

/** Serves the forms of the two controls in the header: the state of the factory, and the collection of new issues. */
final class SwitchHandler implements HttpHandler {

    private static final System.Logger LOGGER = System.getLogger(SwitchHandler.class.getName());
    private static final String FAILED_MESSAGE = "The action failed. See the log of the worker.";

    private final PageLogin login;
    private final Map<String, Runnable> actionsByPath;

    SwitchHandler(PageLogin login, PageActions actions) {
        this.login = login;
        this.actionsByPath = Map.of(
                "/factory/stop", actions::stopFactory,
                "/factory/start", actions::startFactory,
                "/collection/pause", actions::pauseCollection,
                "/collection/resume", actions::resumeCollection);
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Runnable action = actionsByPath.get(exchange.getRequestURI().getPath());
            if (action == null) {
                HttpAnswers.sendStatus(exchange, 404);
            } else if (!"POST".equals(exchange.getRequestMethod())) {
                HttpAnswers.sendMethodNotAllowed(exchange, "POST");
            } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
                HttpAnswers.sendStatus(exchange, 401);
            } else {
                runAction(exchange, action);
            }
        }
    }

    /** An unexpected failure goes to the log. The page shows only a fixed message. */
    private void runAction(HttpExchange exchange, Runnable action) throws IOException {
        try {
            action.run();
            HttpAnswers.sendRedirect(exchange, "/");
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "The action " + exchange.getRequestURI().getPath() + " failed.",
                    exception);
            HttpAnswers.sendMessagePage(exchange, 500, FAILED_MESSAGE);
        }
    }
}
```

In `WebServer`, rename the field `factorySwitchHandler` to `switchHandler`, and use the class `SwitchHandler`:

```java
    private final HttpHandler switchHandler;
```

```java
        this.switchHandler = new SwitchHandler(login, actions);
```

```java
        addContext("/factory/", switchHandler);
        addContext("/collection/", switchHandler);
```

- [ ] **Step 5: Run the tests**

Run: `./mvnw -q test -Dtest=WebServerTest`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add -A src/main/java/com/meterian/factory src/test/java/com/meterian/factory/web/WebServerTest.java
git commit -m "Pause and resume the collection from the page"
```

---

### Task 4: The control in the header

**Files:**
- Modify: `src/main/java/com/meterian/factory/web/PageModel.java`, `PageModelSource.java`, `BoardPage.java`, `src/main/java/com/meterian/factory/Main.java:484`
- Test: `src/test/java/com/meterian/factory/web/BoardPageTest.java`, `PageModelSourceTest.java`, `WebServerTest.java:128`

- [ ] **Step 1: Prepare the fixtures**

In `BoardPageTest`, each call of `new PageModel(...)` gets the new value between the state and the columns:

```bash
sed -i -e 's/FactoryState\.RUNNING, DEFAULT_COLUMNS)/FactoryState.RUNNING, false,\n                DEFAULT_COLUMNS)/' \
  -e 's/model\.factoryState(), \(model\.columns()\|columns\))/model.factoryState(),\n                model.collectionPaused(), \1)/' \
  -e 's/definitionWarning(), factoryState, model\.columns())/definitionWarning(), factoryState, model.collectionPaused(), model.columns())/' \
  src/test/java/com/meterian/factory/web/BoardPageTest.java
```

Add this method after `withFactoryState`:

```java
    private static PageModel withPausedCollection(PageModel model) {
        return new PageModel(model.board(), model.renderedAt(), model.issuesInWork(), model.parallelLimit(),
                model.limits(), model.reviewNames(), model.inBlockTarget(), model.isolationMode(), model.pollInterval(),
                model.usageWindows(), model.phasesResumeAt(), model.budget(), model.contexts(),
                model.continueRequested(), model.rememberedLabels(), model.enterPlaces(), model.repositoryFullName(),
                model.viewerOnThisMachine(), model.liveModeAvailable(), model.definitionWarning(),
                model.factoryState(), true, model.columns());
    }
```

In `PageModelSourceTest`, import `CollectionSwitch`, add the field `private CollectionSwitch collectionSwitch;`,
and in `source()` set it after `factorySwitch`:

```java
        collectionSwitch = new CollectionSwitch(workDirectory);
```

In `PageModelSourceTest` and in `WebServerTest.createModelSource`, replace `board, factorySwitch, usage, usage,`
with `board, factorySwitch, collectionSwitch, usage, usage,`.

- [ ] **Step 2: Write the failing tests**

In `BoardPageTest`, in `aRunningFactoryShowsItsStateAndAStopButtonAtTheEndOfTheHeader`, replace the line
`+ "</header>");` with `+ "</div></header>");`. Add after `aStoppedFactoryHasAStartButtonAndANotice`:

```java
    private static final String PAUSED_NOTICE = "The collection of new issues is paused.";

    @Test
    void theCollectionShowsItsStateAndAPauseButtonBeforeTheFactoryState() {
        String html = page.renderBoard(model(List.of()));

        assertThat(html).contains("<div class=\"controls\"><div class=\"collection collection-on\">"
                + "<span class=\"collection-value\">New issues: On</span>"
                + "<form method=\"post\" action=\"/collection/pause\" data-key=\"collection-pause\">"
                + "<button>Pause</button></form></div><div class=\"factory-state");
        assertThat(html).doesNotContain("/collection/resume").doesNotContain(PAUSED_NOTICE);
    }

    @Test
    void aPausedCollectionHasAResumeButtonAndANotice() {
        String html = page.renderBoard(withPausedCollection(model(List.of())));

        assertThat(html).contains("<div class=\"collection collection-off\">"
                        + "<span class=\"collection-value\">New issues: Off</span>"
                        + "<form method=\"post\" action=\"/collection/resume\" data-key=\"collection-resume\">"
                        + "<button>Resume</button></form></div>")
                .contains("<p class=\"notice\">" + PAUSED_NOTICE + " The cards on the board continue.</p>")
                .contains("<span class=\"factory-state-value\">Running</span>");
        assertThat(html).doesNotContain("/collection/pause");
    }

    @Test
    void aPausedCollectionOfAStoppedFactoryDoesNotTellThatTheCardsContinue() {
        for (FactoryState state : List.of(FactoryState.STOPPING, FactoryState.STOPPED)) {
            String html = page.renderBoard(withPausedCollection(withFactoryState(model(List.of()), state)));

            assertThat(html).contains("<p class=\"notice\">" + PAUSED_NOTICE + "</p>");
        }
    }
```

Add to `PageModelSourceTest` after `readsTheStateOfTheFactory`:

```java
    @Test
    void readsTheStateOfTheCollection() {
        PageModelSource source = source();
        assertThat(source.read(true).collectionPaused()).isFalse();

        collectionSwitch.pause();

        assertThat(source.read(true).collectionPaused()).isTrue();
        assertThat(source.read(true).factoryState()).isEqualTo(FactoryState.RUNNING);
    }
```

- [ ] **Step 3: Run the tests and see the failure**

Run: `./mvnw -q test -Dtest='BoardPageTest,PageModelSourceTest,WebServerTest'`
Expected: compile errors about `collectionPaused` and the two constructors.

- [ ] **Step 4: Carry the value to the page**

In `PageModel`, add the component between `FactoryState factoryState,` and `List<String> columns`, and its
documentation line after the line of `factoryState`:

```java
 * @param collectionPaused  true when the owner paused the collection of new issues
```

```java
        boolean collectionPaused,
```

In `PageModelSource`, import `CollectionSwitch`, add the field `private final CollectionSwitch collectionSwitch;`
after `factorySwitch`, set it in the constructor, and change these lines:

```java
    public PageModelSource(BoardState board, FactorySwitch factorySwitch, CollectionSwitch collectionSwitch,
            UsageTracker usage, PhaseGuard guard, ContextTracker contexts,
```

```java
        this.collectionSwitch = collectionSwitch;
```

```java
                FactoryState.find(factorySwitch.isStopRequested(), runningWork.getAsInt()),
                collectionSwitch.isPaused(), readColumns());
```

In `Main.createWebServer`:

```java
                new PageModelSource(shared.board(), shared.factorySwitch(), shared.collectionSwitch(), shared.usage(),
                        shared.guard(),
```

- [ ] **Step 5: Show the control and the notice**

In `BoardPage.appendHeader`, replace `appendFactoryState(html, model.factoryState());` with
`appendControls(html, model);`. Add these lines after the statement that shows the notice of the factory state:

```java
        describePausedCollection(model)
                .ifPresent(notice -> html.append("<p class=\"notice\">").append(notice).append("</p>"));
```

Replace `appendFactoryState` with these methods:

```java
    /** The state of the factory is the last item of the header, so it shows in the top right corner. */
    private void appendControls(StringBuilder html, PageModel model) {
        html.append("<div class=\"controls\">");
        appendCollection(html, model.collectionPaused());
        appendFactoryState(html, model.factoryState());
        html.append("</div>");
    }

    private void appendCollection(StringBuilder html, boolean paused) {
        String state = paused ? "off" : "on";
        html.append("<div class=\"collection collection-").append(state).append("\">")
                .append("<span class=\"collection-value\">New issues: ").append(paused ? "Off" : "On")
                .append("</span>");
        if (paused) {
            appendControlButton(html, "collection", "resume", "Resume");
        } else {
            appendControlButton(html, "collection", "pause", "Pause");
        }
        html.append("</div>");
    }

    private void appendFactoryState(StringBuilder html, FactoryState state) {
        html.append("<div class=\"factory-state state-").append(toClassName(state)).append("\">")
                .append("<span class=\"factory-state-value\">").append(state.displayName()).append("</span>");
        if (state == FactoryState.RUNNING) {
            appendControlButton(html, "factory", "stop", "Stop");
        } else {
            appendControlButton(html, "factory", "start", "Start");
        }
        html.append("</div>");
    }

    /**
     * The key of the form lets page.js replace the button with its opposite, for example Stop with Start, so that
     * the focus does not go from one action to the other.
     */
    private void appendControlButton(StringBuilder html, String control, String action, String label) {
        html.append("<form method=\"post\" action=\"/").append(control).append("/").append(action)
                .append("\" data-key=\"").append(control).append("-").append(action).append("\"><button>")
                .append(label).append("</button></form>");
    }

    /** The cards of a stopped factory do not continue, so the notice does not tell it. */
    private Optional<String> describePausedCollection(PageModel model) {
        if (!model.collectionPaused()) {
            return Optional.empty();
        }
        String notice = "The collection of new issues is paused.";
        return Optional.of(model.factoryState() == FactoryState.RUNNING
                ? notice + " The cards on the board continue." : notice);
    }
```

- [ ] **Step 6: Run the tests**

Run: `./mvnw -q test -Dtest='BoardPageTest,PageModelSourceTest,WebServerTest,PageScriptTest'`
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/meterian/factory src/test/java/com/meterian/factory/web
git commit -m "Show the state of the collection in the header of the page"
```

---

### Task 5: The layout on narrow and wide screens

**Files:**
- Modify: `src/main/resources/web/page.css`
- Create in the scratchpad only: `RenderBoards.java`, `check-layout.html`

The browser check comes first, so that it fails before the change of the styles.

- [ ] **Step 1: Write the page generator**

Set `CHECK=<scratchpad>/layout` and make this folder. Write `$CHECK/RenderBoards.java`:

```java
import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.board.BoardSnapshot;
import com.meterian.factory.board.FactoryState;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.web.BoardPage;
import com.meterian.factory.web.PageModel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class RenderBoards {

    public static void main(String[] arguments) throws Exception {
        Path folder = Path.of(arguments[0]);
        String longName = "a-long-organization-name-of-39-characters/" + "a-very-long-repository-name-".repeat(3);
        for (boolean paused : List.of(false, true)) {
            for (FactoryState state : FactoryState.values()) {
                write(folder, "short", "MeterianHQ/target", paused, state);
                write(folder, "long", longName, paused, state);
            }
        }
    }

    private static void write(Path folder, String kind, String repository, boolean paused, FactoryState state)
            throws Exception {
        Instant now = Instant.now();
        List<UsageWindow> windows = List.of(
                new UsageWindow("five_hour", 0.42, now, "allowed", now),
                new UsageWindow("seven_day", 0.93, now, "allowed", now));
        PageModel model = new PageModel(new BoardSnapshot(now, Optional.of(now), List.of(), 1), now, 1, 2, Map.of(),
                Map.of(), Set.of(), IsolationMode.SAME_USER, Duration.ofSeconds(60), windows, Optional.empty(),
                Optional.empty(), Map.of(), Set.of(), Map.of(), Map.of(), repository, true, true, Optional.empty(),
                state, paused, List.of("queued", "in-progress", "in-review", "waits-for-you", "blocked", "done"));
        String name = kind + "-" + (paused ? "off" : "on") + "-" + state.name().toLowerCase() + ".html";
        Files.writeString(folder.resolve(name), new BoardPage(ZoneOffset.UTC).renderPage(model)
                .replace("<script src=\"/page.js\" defer></script>", ""));
    }
}
```

- [ ] **Step 2: Write the measurement page**

`$CHECK/check-layout.html`. An iframe has its own width, so the media queries use this width:

```html
<!DOCTYPE html>
<title>Layout check</title>
<pre id="result">wait</pre>
<script>
const widths = [320, 390, 768, 800, 801, 1280, 2560];
const states = ["running", "stopping", "stopped"];

function loadFrame(name, width) {
    return new Promise((resolve) => {
        const frame = document.createElement("iframe");
        frame.style.cssText = "border:0;height:900px;width:" + width + "px";
        frame.onload = () => resolve(frame);
        frame.src = "/" + name;
        document.body.append(frame);
    });
}

function findProblems(page, width) {
    const problems = [];
    const root = page.documentElement;
    const header = page.querySelector(".topbar");
    const right = header.getBoundingClientRect().right;
    if (root.scrollWidth > width) {
        problems.push("horizontal scroll " + root.scrollWidth);
    }
    for (const element of header.querySelectorAll("*")) {
        const box = element.getBoundingClientRect();
        if (box.right > right + 0.5 || box.left < -0.5) {
            problems.push("outside the header: " + element.className);
        }
        if (element.scrollWidth > element.clientWidth + 1 && element.clientWidth > 0) {
            problems.push("cut text: " + element.className);
        }
    }
    const group = page.querySelector(".controls").getBoundingClientRect();
    const collection = page.querySelector(".collection").getBoundingClientRect();
    const factory = page.querySelector(".factory-state").getBoundingClientRect();
    const sameRow = Math.abs(collection.top - factory.top) < 1;
    if (width <= 800) {
        if (Math.abs(group.width - header.clientWidth + 2 * parseFloat(getComputedStyle(header).paddingLeft)) > 1) {
            problems.push("the group does not have the full width");
        }
        if (!sameRow && (Math.abs(collection.width - group.width) > 1 || Math.abs(factory.width - group.width) > 1)) {
            problems.push("a control on its own row does not have the full width");
        }
        for (const button of page.querySelectorAll(".controls button")) {
            if (button.getBoundingClientRect().height < 44) {
                problems.push("small button: " + button.textContent);
            }
        }
    } else {
        if (!sameRow) {
            problems.push("the controls are not side by side");
        }
        if (collection.width > 260 || factory.width > 260) {
            problems.push("a control stretches");
        }
        if (Math.abs(right - factory.right - parseFloat(getComputedStyle(header).paddingRight)) > 1) {
            problems.push("the factory state is not at the right end");
        }
    }
    return { problems, sameRow };
}

async function check() {
    const lines = [];
    for (const width of widths) {
        for (const kind of ["short", "long"]) {
            for (const collection of ["on", "off"]) {
                for (const state of states) {
                    const name = kind + "-" + collection + "-" + state + ".html";
                    const frame = await loadFrame(name, width);
                    const { problems, sameRow } = findProblems(frame.contentDocument, width);
                    lines.push((problems.length ? "FAIL " : "ok   ") + width + " " + name
                        + (sameRow ? " one row " : " two rows ") + [...new Set(problems)].join("; "));
                    frame.remove();
                }
            }
        }
    }
    document.getElementById("result").textContent = lines.join("\n") + "\nEND";
}
check();
</script>
```

- [ ] **Step 3: Run the check and see the failure**

```bash
./mvnw -q test-compile
java -cp target/classes "$CHECK/RenderBoards.java" "$CHECK"
cp src/main/resources/web/page.css "$CHECK/page.css"
python3 -m http.server 8765 --bind 127.0.0.1 --directory "$CHECK" &
SERVER=$!; sleep 1
google-chrome --headless --disable-gpu --user-data-dir="$CHECK/profile" --virtual-time-budget=60000 \
  --dump-dom http://127.0.0.1:8765/check-layout.html | sed -n '/<pre/,/<\/pre>/p'
kill $SERVER
```

Expected: 84 result lines, with FAIL on the narrow widths ("small button", and others).

- [ ] **Step 4: Write the styles**

In `page.css`, add to the rule `.brand`:

```css
    flex-wrap: wrap;
    min-width: 0;
```

Add to the rule `.repository`:

```css
    min-width: 0;
    overflow-wrap: anywhere;
```

Replace the comment and the rule `.factory-state` (not the rules `.state-…`) with:

```css
/* The two controls are at the right end of the header. The state of the factory is in the top right corner. */
.controls {
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 0.5rem;
    margin-left: auto;
}

.collection,
.factory-state {
    display: flex;
    align-items: center;
    gap: 0.6rem;
    padding: 0.35rem 0.5rem 0.35rem 0.8rem;
    border: 2px solid var(--border-strong);
    border-radius: 8px;
    background: var(--surface-raised);
}

.collection-value {
    font-weight: 600;
    white-space: nowrap;
}

/* The text also tells that the collection is off, so the color is not the only sign. */
.collection-off {
    border-color: var(--yellow);
}

.collection-off .collection-value {
    color: var(--yellow);
}

/* Its color tells the state at a glance. */
.factory-state {
    border-color: var(--factory-state-color);
}
```

In the block `@media (max-width: 800px)`, add after the rule `#board`:

```css
    /* The controls have their own row. When they do not fit in it, each control gets the full width. */
    .controls {
        flex: 1 1 100%;
        margin-left: 0;
    }

    .collection,
    .factory-state {
        flex: 1 1 auto;
        justify-content: space-between;
    }

    /* A finger needs a large button. */
    .controls button {
        min-width: 44px;
        min-height: 44px;
    }
```

- [ ] **Step 5: Run the check again**

Run the commands of Step 3 again.
Expected: 84 lines with `ok`, no `FAIL`, and `END`.

- [ ] **Step 6: Look at the page**

Start the server of Step 3 again. Make a page `$CHECK/view-<width>.html` for 320, 390, 800, and 1280, each with one
iframe of that width that shows `long-off-stopping.html`. Take a screenshot of each page:

```bash
for width in 320 390 800 1280; do
  echo "<!DOCTYPE html><body style='margin:0'><iframe src='/long-off-stopping.html' style='border:0;height:900px;width:${width}px'></iframe>" > "$CHECK/view-$width.html"
  google-chrome --headless --disable-gpu --user-data-dir="$CHECK/profile" --window-size=1400,900 \
    --screenshot="$CHECK/view-$width.png" "http://127.0.0.1:8765/view-$width.html"
done
google-chrome --headless --disable-gpu --user-data-dir="$CHECK/profile" --window-size=2560,900 \
  --screenshot="$CHECK/view-2560.png" http://127.0.0.1:8765/short-on-running.html
```

Read each image. Verify that the texts are complete, that no item is on top of another item, and that the two
controls look like one group. Stop the server.

- [ ] **Step 7: Commit**

```bash
git add src/main/resources/web/page.css
git commit -m "Fit the two controls of the header on narrow and wide screens"
```

---

### Task 6: The documents and the full build

**Files:**
- Modify: `docs/glossary.md`, `docs/web-page.md`

- [ ] **Step 1: Add the terms to the glossary**

In alphabetical order, after `coding agent`:

```markdown
| collection | The step where the worker takes a new issue: it assigns the issue to its account, writes the status comment, and shows the card in Queued. You can pause it on the board. See [Web page](web-page.md#pause-the-collection-of-new-issues). |
```

After `native program`:

```markdown
| new issue | An issue with the label `factory` on which this factory has no record. |
```

- [ ] **Step 2: Change the web page document**

At the end of the list in "The header", add:

```markdown
- The two controls: the [collection](glossary.md) of new issues, and the state of the factory.
```

After "On a narrow screen, the columns go one under the other, and "Waits for you" is at the top.", add:

```markdown
The two controls of the header then have their own row, with large buttons.
```

In "Stop and start the factory", replace the end of the second list item, from "After **Start**":

```markdown
  status comment, and shows no card. Thus another factory can take the issue. After **Start**, the worker takes the
  issue only when a person assigns it to the account of the token. With `only-assigned-issues: false`, the worker takes
  it at the first poll after **Start**, if no other factory took it first. If the collection is paused, the worker
  takes no new issue after **Start**.
```

Before "## Known limits", add:

```markdown
## Pause the collection of new issues

The control "New issues" is next to the state of the factory. It pauses only the collection of new issues. Use it to
let the factory finish the issues on its board.

| Control | Button | Meaning |
|---|---|---|
| New issues: On | **Pause** | The worker takes the new issues. |
| New issues: Off | **Resume** | The worker takes no new issue. |

While the collection is paused:

- The worker does not touch a new issue: it writes no status comment and shows no card. This includes an issue that
  a person assigns to the account of the token, and an issue with a record of another factory only.
- The worker does not assign a new issue to its account, so another factory can take the issue.
- All the cards on the board continue. A card in Queued starts when a slot is free. All the buttons work.

**Resume** turns the collection on again. The worker then takes the waiting issues in about 2 seconds. With
`only-assigned-issues: true`, it takes only the issues that are assigned to the account of the token.

The two controls are independent. **Start** does not resume the collection, and **Resume** does not start the
factory.

A click on **Pause** in the middle of a poll can leave a new issue with the account of the token as assignee, and
without a card. The worker takes this issue after **Resume**.

A pause stays after a restart of the worker. The marker file is `<work folder>/collection-paused`.
```

- [ ] **Step 3: Run the full build**

Run: `./mvnw verify`
Expected: `BUILD SUCCESS`, no failed test.

- [ ] **Step 4: Commit**

```bash
git add docs
git commit -m "Document the pause of the collection of new issues"
```
