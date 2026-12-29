# Board views Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Each person selects a view of the board (Stages or Classic) on the Settings page. A cookie keeps the choice,
and `?view=` opens a view (issue #185).

**Architecture:** The server groups the cards. `BoardView` names the views. `BoardColumns` gives the columns of a view
and the column of each card. `BoardViewSelection` reads the view of a request from `?view=` and then from the cookie
`board-view`. `BoardViewHandler` takes `POST /board-view` from a `<select>` on the Settings page and sets the cookie.
page.js does not change: it fetches the address in `data-source`, and the board writes `?view=` there.

**Tech Stack:** Java 21, the JDK `com.sun.net.httpserver.HttpServer`, JUnit 5 and AssertJ, Node `node --test` with
`src/test/javascript/fake-dom.js`. Build: `./mvnw verify`.

**Spec:** `docs/superpowers/specs/2026-12-29-board-views-design.md`.

**Worktree:** `/home/bbossola/projects/rocksolid/code/rossumworks/.worktree/board-views`, branch
`feature/board-views`. Run all the commands in this folder.

**Rules of the repository (read `CLAUDE.md`):** Simplified Technical English in the docs and the comments. Full names,
no abbreviations. A code comment has one line. A Javadoc can have more lines. Each commit message ends with
`(#185)`, has no prefix such as `feat:`, and has the line
`Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` at the end.

---

## File structure

| File | Change | Responsibility |
|---|---|---|
| `src/main/java/com/meterian/factory/web/BoardView.java` | Create | The enum of the views, with the value for the address and the cookie, and the display name. |
| `src/main/java/com/meterian/factory/web/BoardColumns.java` | Create | The columns of a view, and the column of each card. No HTML. |
| `src/main/java/com/meterian/factory/web/BoardViewSelection.java` | Create | The view of one request: the parameter, then the cookie. Writes the cookie. |
| `src/main/java/com/meterian/factory/web/BoardViewHandler.java` | Create | `POST /board-view`. |
| `src/main/java/com/meterian/factory/web/PageModel.java` | Modify | Remove `columnOf`: it moves into `BoardColumns`. |
| `src/main/java/com/meterian/factory/web/BoardPage.java` | Modify | Uses `BoardColumns` and the selection. |
| `src/main/java/com/meterian/factory/web/CardRenderer.java` | Modify | The line "Stopped in:" in Classic. |
| `src/main/java/com/meterian/factory/web/PageFrame.java` | Modify | Accepts the content address of the page. |
| `src/main/java/com/meterian/factory/web/PageHandler.java` | Modify | Reads the selection and gives it to the pages. |
| `src/main/java/com/meterian/factory/web/SettingsPage.java` | Modify | The panel Board view. |
| `src/main/java/com/meterian/factory/web/ActionFormReader.java` | Modify | Reads any field, not only the fingerprint. |
| `src/main/java/com/meterian/factory/web/WebServer.java` | Modify | Adds the address `/board-view`. |
| `src/main/java/com/meterian/factory/BoardSelfCheck.java` | Modify | Requests `/board?view=classic`. |
| `src/main/resources/web/page.css` | Modify | The line "Stopped in:" and the `<select>`. |
| `src/test/java/com/meterian/factory/web/BoardViewTest.java` | Create | |
| `src/test/java/com/meterian/factory/web/BoardColumnsTest.java` | Create | |
| `src/test/java/com/meterian/factory/web/BoardViewSelectionTest.java` | Create | |
| `src/test/java/com/meterian/factory/web/PageModelBuilder.java` | Modify | Adds `cards` and `columns`. |
| `src/test/java/com/meterian/factory/web/PageModelSourceTest.java` | Modify | Uses `BoardColumns` in place of `columnOf`. |
| `src/test/java/com/meterian/factory/web/BoardPageTest.java` | Modify | Classic tests. |
| `src/test/java/com/meterian/factory/web/SettingsPageTest.java` | Modify | The panel. |
| `src/test/java/com/meterian/factory/web/WebServerTest.java` | Modify | The parameter, the cookie, and the form. |
| `src/test/javascript/page.test.js` | Modify | `data-source` with `?view=`, and the select stays. |
| `docs/web-page.md`, `docs/glossary.md` | Modify | The docs. |

---

### Task 1: The enum BoardView

**Files:**
- Create: `src/main/java/com/meterian/factory/web/BoardView.java`
- Test: `src/test/java/com/meterian/factory/web/BoardViewTest.java`

- [ ] **Step 1: Write the failing test**

```java
package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BoardViewTest {

    @Test
    void eachValueGivesItsView() {
        assertThat(BoardView.find("stages")).contains(BoardView.STAGES);
        assertThat(BoardView.find("classic")).contains(BoardView.CLASSIC);
    }

    @Test
    void anUnknownValueGivesNoView() {
        assertThat(BoardView.find("Classic")).isEmpty();
        assertThat(BoardView.find("")).isEmpty();
        assertThat(BoardView.find("my-work")).isEmpty();
    }

    @Test
    void eachViewHasItsValueAndItsDisplayName() {
        assertThat(BoardView.STAGES.value()).isEqualTo("stages");
        assertThat(BoardView.STAGES.displayName()).isEqualTo("Stages");
        assertThat(BoardView.CLASSIC.value()).isEqualTo("classic");
        assertThat(BoardView.CLASSIC.displayName()).isEqualTo("Classic");
    }

    @Test
    void theSettingsPageShowsTheViewsInThisOrder() {
        assertThat(BoardView.values()).containsExactly(BoardView.STAGES, BoardView.CLASSIC);
    }
}
```

- [ ] **Step 2: Run the test to make sure it fails**

Run: `./mvnw -q test -Dtest=BoardViewTest`
Expected: a compilation failure, "cannot find symbol: class BoardView".

- [ ] **Step 3: Write the enum**

```java
package com.meterian.factory.web;

import java.util.Arrays;
import java.util.Optional;

/** A view of the board: a rule that puts the cards in the columns. The engine and the labels do not change. */
enum BoardView {
    /** The default. A stopped card stays in the column of its stage, with a badge. */
    STAGES("stages", "Stages"),
    /** The columns Waits for you and Blocked come before the last stage, as in version 1. */
    CLASSIC("classic", "Classic");

    private final String value;
    private final String displayName;

    BoardView(String value, String displayName) {
        this.value = value;
        this.displayName = displayName;
    }

    /** The value in the parameter view of the address, in the cookie, and in the form. */
    String value() {
        return value;
    }

    String displayName() {
        return displayName;
    }

    /** Empty for a value that is not a view. */
    static Optional<BoardView> find(String value) {
        return Arrays.stream(values()).filter(view -> view.value.equals(value)).findFirst();
    }
}
```

- [ ] **Step 4: Run the test to make sure it passes**

Run: `./mvnw -q test -Dtest=BoardViewTest`
Expected: the build passes, with no test failure.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/meterian/factory/web/BoardView.java src/test/java/com/meterian/factory/web/BoardViewTest.java
git commit -F - <<'EOF'
Add the views Stages and Classic of the board (#185)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
EOF
```

---

### Task 2: BoardColumns, the columns of a view

**Files:**
- Create: `src/main/java/com/meterian/factory/web/BoardColumns.java`
- Modify: `src/test/java/com/meterian/factory/web/PageModelBuilder.java`
- Test: `src/test/java/com/meterian/factory/web/BoardColumnsTest.java`

`BoardPage` does not use `BoardColumns` yet. Task 4 does that.

- [ ] **Step 1: Add `cards` and `columns` to the test builder**

In `PageModelBuilder.java`, add the two fields after `repositoryFullName`:

```java
    private List<IssueCard> cards = List.of();
    private List<String> columns = List.of("queued", "in-progress", "in-review", "done");
```

Add the two methods before `build()`:

```java
    PageModelBuilder cards(IssueCard... issueCards) {
        cards = List.of(issueCards);
        return this;
    }

    PageModelBuilder columns(String... names) {
        columns = List.of(names);
        return this;
    }
```

In `build()`, replace `List.of()` in `new BoardSnapshot(...)` with `cards`, and replace the literal list
`List.of("queued", "in-progress", "in-review", "done")` with `columns`. Add `import com.meterian.factory.board.IssueCard;`
if the file does not have it.

- [ ] **Step 2: Write the failing test**

```java
package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.board.IssueRecord;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.testing.RecordStates;
import com.meterian.factory.workflow.WorkStop;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BoardColumnsTest {

    private static final WorkStop WAITING_IN_REVIEW = new WorkStop(Condition.WAITING, "review", "in-review");
    private static final WorkStop LIVE_IN_PROGRESS = new WorkStop(Condition.LIVE, "implement", "in-progress");
    private static final WorkStop BLOCKED_IN_REVIEW = new WorkStop(Condition.BLOCKED, "review", "in-review");

    private static IssueCard queuedCard(int issueNumber) {
        IssueRecord record = RecordStates.queued(issueNumber);
        return new IssueCard(issueNumber, "Title " + issueNumber, Set.of("factory"), record, Optional.empty());
    }

    @Test
    void stagesShowsQueuedAndTheStages() {
        PageModel model = new PageModelBuilder().build();

        assertThat(new BoardColumns(model, BoardView.STAGES).columns())
                .containsExactly("queued", "in-progress", "in-review", "done");
    }

    @Test
    void classicPutsWaitsForYouAndBlockedBeforeTheLastStage() {
        PageModel model = new PageModelBuilder().build();

        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns()).containsExactly("queued", "in-progress",
                "in-review", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED, "done");
    }

    @Test
    void classicWithOneStagePutsTheTwoColumnsBeforeIt() {
        PageModel model = new PageModelBuilder().columns("queued", "finished").build();

        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns())
                .containsExactly("queued", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED, "finished");
    }

    @Test
    void classicWithoutADefinitionPutsTheTwoColumnsAfterQueued() {
        PageModel model = new PageModelBuilder().columns("queued").build();

        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns())
                .containsExactly("queued", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED);
    }

    @Test
    void stagesPutsAStoppedCardInTheColumnOfItsStage() {
        PageModel model = new PageModelBuilder().cards(queuedCard(1), queuedCard(2), queuedCard(3))
                .stops(Map.of(1, WAITING_IN_REVIEW, 2, LIVE_IN_PROGRESS, 3, BLOCKED_IN_REVIEW)).build();
        BoardColumns columns = new BoardColumns(model, BoardView.STAGES);

        assertThat(columns.columnOf(model.board().cards().get(0))).isEqualTo("in-review");
        assertThat(columns.columnOf(model.board().cards().get(1))).isEqualTo("in-progress");
        assertThat(columns.columnOf(model.board().cards().get(2))).isEqualTo("in-review");
    }

    @Test
    void classicPutsWaitingAndLiveInWaitsForYouAndBlockedInBlocked() {
        PageModel model = new PageModelBuilder().cards(queuedCard(1), queuedCard(2), queuedCard(3))
                .stops(Map.of(1, WAITING_IN_REVIEW, 2, LIVE_IN_PROGRESS, 3, BLOCKED_IN_REVIEW)).build();
        BoardColumns columns = new BoardColumns(model, BoardView.CLASSIC);

        assertThat(columns.columnOf(model.board().cards().get(0))).isEqualTo(BoardColumns.WAITS_FOR_YOU);
        assertThat(columns.columnOf(model.board().cards().get(1))).isEqualTo(BoardColumns.WAITS_FOR_YOU);
        assertThat(columns.columnOf(model.board().cards().get(2))).isEqualTo(BoardColumns.BLOCKED);
    }

    @Test
    void aCardThatWorksHasTheColumnOfItsStageInEachView() {
        PageModel model = new PageModelBuilder().cards(queuedCard(4)).build();
        IssueCard card = model.board().cards().getFirst();

        assertThat(new BoardColumns(model, BoardView.STAGES).columnOf(card)).isEqualTo("queued");
        assertThat(new BoardColumns(model, BoardView.CLASSIC).columnOf(card)).isEqualTo("queued");
    }

    @Test
    void aStageThatIsNotInTheNewestDefinitionGetsAnExtraColumnAtTheEndInEachView() {
        WorkStop stopInOldStage = new WorkStop(Condition.WAITING, "check", "old-stage");
        PageModel model = new PageModelBuilder().cards(queuedCard(5)).stops(Map.of(5, stopInOldStage)).build();

        assertThat(new BoardColumns(model, BoardView.STAGES).columns()).endsWith("done", "old-stage");
        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns()).endsWith("done")
                .doesNotContain("old-stage");
    }

    @Test
    void aStageNamedBlockedKeepsItsOwnColumnNextToTheClassicColumn() {
        PageModel model = new PageModelBuilder().columns("queued", "blocked", "done").build();

        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns())
                .containsExactly("queued", "blocked", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED, "done");
    }

    @Test
    void theClassicColumnsHaveTheNamesAndTheStylesOfVersionOne() {
        assertThat(BoardColumns.displayName(BoardColumns.WAITS_FOR_YOU)).isEqualTo("Waits for you");
        assertThat(BoardColumns.displayName(BoardColumns.BLOCKED)).isEqualTo("Blocked");
        assertThat(BoardColumns.displayName("in-review")).isEqualTo("In review");
        assertThat(BoardColumns.styleName(BoardColumns.WAITS_FOR_YOU)).isEqualTo("waits-for-you");
        assertThat(BoardColumns.styleName(BoardColumns.BLOCKED)).isEqualTo("blocked");
        assertThat(BoardColumns.styleName("in-review")).isEqualTo("in-review");
    }
}
```

In Classic, the stopped card of the test `aStageThatIsNotInTheNewestDefinitionGetsAnExtraColumnAtTheEndInEachView`
goes to Waits for you, so Classic has no extra column for it. Check the import of `IssueRecord`: use the package where
`IssueRecord` is (`grep -rn "record IssueRecord" src/main/java`).

- [ ] **Step 3: Run the test to make sure it fails**

Run: `./mvnw -q test -Dtest=BoardColumnsTest`
Expected: a compilation failure, "cannot find symbol: class BoardColumns".

- [ ] **Step 4: Write BoardColumns**

```java
package com.meterian.factory.web;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.definition.StageNames;
import com.meterian.factory.workflow.WorkStop;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The columns of a view of the board, and the column of each card. It writes no HTML. */
final class BoardColumns {

    /** The keys of the Classic columns are not stage names, so they do not mix with a stage of the definition. */
    static final String WAITS_FOR_YOU = "view:waits-for-you";
    static final String BLOCKED = "view:blocked";

    private static final Map<String, String> CLASSIC_STAGE_NAMES = Map.of(WAITS_FOR_YOU, "waits-for-you",
            BLOCKED, "blocked");

    private final PageModel model;
    private final BoardView view;

    BoardColumns(PageModel model, BoardView view) {
        this.model = model;
        this.view = view;
    }

    /** The columns of the model, the Classic columns before the last stage, then an extra column for each other column of a card. */
    List<String> columns() {
        List<String> columns = new ArrayList<>(model.columns());
        if (view == BoardView.CLASSIC) {
            int place = columns.size() > 1 ? columns.size() - 1 : columns.size();
            columns.addAll(place, List.of(WAITS_FOR_YOU, BLOCKED));
        }
        model.board().cards().stream()
                .sorted(Comparator.comparingInt(IssueCard::issueNumber))
                .map(this::columnOf)
                .filter(column -> !columns.contains(column))
                .forEach(columns::add);
        return columns;
    }

    /** In Stages, a stopped card stays in the column where its work stopped. In Classic, it goes to the column of its condition. */
    String columnOf(IssueCard card) {
        Optional<WorkStop> stop = model.findStop(card.issueNumber());
        if (view == BoardView.CLASSIC && stop.isPresent()) {
            return stop.get().condition() == Condition.BLOCKED ? BLOCKED : WAITS_FOR_YOU;
        }
        return stop.map(WorkStop::stage).orElse(card.record().stage());
    }

    /** For example "Waits for you" for the Classic column, and "In review" for in-review. */
    static String displayName(String column) {
        return StageNames.displayName(CLASSIC_STAGE_NAMES.getOrDefault(column, column));
    }

    /** The Classic columns use the colors of the columns of version 1 in page.css. */
    static String styleName(String column) {
        return CLASSIC_STAGE_NAMES.getOrDefault(column, column);
    }
}
```

The Javadoc of `columns()` and `columnOf` can wrap to two lines if a line is longer than the line limit of the
repository.

- [ ] **Step 5: Run the test to make sure it passes**

Run: `./mvnw -q test -Dtest=BoardColumnsTest`
Expected: the build passes, with no test failure.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/meterian/factory/web/BoardColumns.java src/test/java/com/meterian/factory/web/BoardColumnsTest.java src/test/java/com/meterian/factory/web/PageModelBuilder.java
git commit -F - <<'EOF'
Give the columns of each view of the board (#185)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
EOF
```

---

### Task 3: BoardViewSelection, the view of a request

**Files:**
- Create: `src/main/java/com/meterian/factory/web/BoardViewSelection.java`
- Test: `src/test/java/com/meterian/factory/web/BoardViewSelectionTest.java`

- [ ] **Step 1: Write the failing test**

```java
package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.Headers;
import java.net.URI;
import org.junit.jupiter.api.Test;

class BoardViewSelectionTest {

    private static Headers cookies(String value) {
        Headers headers = new Headers();
        headers.add("Cookie", value);
        return headers;
    }

    @Test
    void withoutAParameterAndACookieTheViewIsStages() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/board"), new Headers());

        assertThat(selection).isEqualTo(BoardViewSelection.DEFAULT);
        assertThat(selection.boardContentAddress()).isEqualTo("/board");
    }

    @Test
    void theCookieGivesTheShownViewAndTheSavedView() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/"),
                cookies("factory-session=abc; board-view=classic"));

        assertThat(selection.shown()).isEqualTo(BoardView.CLASSIC);
        assertThat(selection.saved()).isEqualTo(BoardView.CLASSIC);
        assertThat(selection.inAddress()).isFalse();
        assertThat(selection.boardContentAddress()).isEqualTo("/board");
    }

    @Test
    void theParameterHasPriorityOverTheCookieAndDoesNotChangeTheSavedView() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/?view=stages"),
                cookies("board-view=classic"));

        assertThat(selection.shown()).isEqualTo(BoardView.STAGES);
        assertThat(selection.saved()).isEqualTo(BoardView.CLASSIC);
        assertThat(selection.boardContentAddress()).isEqualTo("/board?view=stages");
    }

    @Test
    void anUnknownParameterGivesStages() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/?view=other"),
                cookies("board-view=classic"));

        assertThat(selection.shown()).isEqualTo(BoardView.STAGES);
        assertThat(selection.boardContentAddress()).isEqualTo("/board?view=stages");
    }

    @Test
    void anUnknownCookieGivesStages() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/"), cookies("board-view=other"));

        assertThat(selection.shown()).isEqualTo(BoardView.STAGES);
        assertThat(selection.saved()).isEqualTo(BoardView.STAGES);
    }

    @Test
    void theParameterCanComeAfterOtherParameters() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/board?x=1&view=classic"), new Headers());

        assertThat(selection.shown()).isEqualTo(BoardView.CLASSIC);
    }

    @Test
    void theCookieHasTheAttributesOfTheLoginCookieAndLastsOneYear() {
        assertThat(BoardViewSelection.writeCookie(BoardView.CLASSIC))
                .isEqualTo("board-view=classic; Max-Age=31536000; Path=/; HttpOnly; SameSite=Strict");
    }
}
```

- [ ] **Step 2: Run the test to make sure it fails**

Run: `./mvnw -q test -Dtest=BoardViewSelectionTest`
Expected: a compilation failure, "cannot find symbol: class BoardViewSelection".

- [ ] **Step 3: Write BoardViewSelection**

```java
package com.meterian.factory.web;

import com.sun.net.httpserver.Headers;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The view of the board for one request. The parameter view of the address has priority over the cookie board-view.
 * An unknown value gives Stages.
 *
 * @param shown     the view that the board shows
 * @param saved     the view of the cookie, which the Settings page shows as selected
 * @param inAddress true when the address has the parameter view
 */
record BoardViewSelection(BoardView shown, BoardView saved, boolean inAddress) {

    static final String PARAMETER_NAME = "view";
    static final String COOKIE_NAME = "board-view";
    static final BoardViewSelection DEFAULT = new BoardViewSelection(BoardView.STAGES, BoardView.STAGES, false);

    private static final Duration COOKIE_LIFETIME = Duration.ofDays(365);

    static BoardViewSelection read(URI address, Headers requestHeaders) {
        BoardView saved = readCookie(requestHeaders).flatMap(BoardView::find).orElse(BoardView.STAGES);
        Optional<String> parameter = readParameter(address);
        BoardView shown = parameter.map(value -> BoardView.find(value).orElse(BoardView.STAGES)).orElse(saved);
        return new BoardViewSelection(shown, saved, parameter.isPresent());
    }

    /** The live updates fetch this address, so that they keep the view of the address of the page. */
    String boardContentAddress() {
        String address = PageName.BOARD.contentAddress();
        return inAddress ? address + "?" + PARAMETER_NAME + "=" + shown.value() : address;
    }

    /** The cookie has the same attributes as the login cookie. */
    static String writeCookie(BoardView view) {
        return COOKIE_NAME + "=" + view.value() + "; Max-Age=" + COOKIE_LIFETIME.toSeconds()
                + "; Path=/; HttpOnly; SameSite=Strict";
    }

    private static Optional<String> readParameter(URI address) {
        String query = address.getRawQuery();
        if (query == null) {
            return Optional.empty();
        }
        String prefix = PARAMETER_NAME + "=";
        return Arrays.stream(query.split("&"))
                .filter(field -> field.startsWith(prefix))
                .map(field -> field.substring(prefix.length()))
                .findFirst();
    }

    private static Optional<String> readCookie(Headers requestHeaders) {
        String prefix = COOKIE_NAME + "=";
        List<String> cookieHeaders = Optional.ofNullable(requestHeaders.get("Cookie")).orElse(List.of());
        return cookieHeaders.stream()
                .flatMap(header -> Arrays.stream(header.split(";")))
                .map(String::trim)
                .filter(cookie -> cookie.startsWith(prefix))
                .map(cookie -> cookie.substring(prefix.length()))
                .findFirst();
    }
}
```

- [ ] **Step 4: Run the test to make sure it passes**

Run: `./mvnw -q test -Dtest=BoardViewSelectionTest`
Expected: the build passes, with no test failure.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/meterian/factory/web/BoardViewSelection.java src/test/java/com/meterian/factory/web/BoardViewSelectionTest.java
git commit -F - <<'EOF'
Read the view of the board from the address and from a cookie (#185)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
EOF
```

---

### Task 4: The board shows the view of the request

**Files:**
- Modify: `src/main/java/com/meterian/factory/web/BoardPage.java`
- Modify: `src/main/java/com/meterian/factory/web/CardRenderer.java`
- Modify: `src/main/java/com/meterian/factory/web/PageFrame.java`
- Modify: `src/main/java/com/meterian/factory/web/PageHandler.java`
- Modify: `src/main/java/com/meterian/factory/web/SettingsPage.java` (only the signatures, the panel is Task 5)
- Modify: `src/main/java/com/meterian/factory/web/PageModel.java`
- Modify: `src/main/resources/web/page.css`
- Test: `src/test/java/com/meterian/factory/web/BoardPageTest.java`
- Test: `src/test/java/com/meterian/factory/web/PageModelSourceTest.java`

- [ ] **Step 1: Write the failing tests in BoardPageTest**

Add these tests at the end of `BoardPageTest`. They use the helpers of the class: `card`, `record`, `waitsForApproval`,
`liveRecord`, `model`, and `LINK`. The built-in record in the state `blocked` is a blocked card. Read
`aStoppedCardShowsTheStateWhereItsWorkStoppedAndTheReason` (near line 444) for the way the class makes a stopped card,
and use the same records.

```java
    private static final BoardViewSelection CLASSIC = new BoardViewSelection(BoardView.CLASSIC, BoardView.CLASSIC,
            false);

    @Test
    void classicShowsTheColumnsWaitsForYouAndBlockedBeforeDone() {
        String html = page.renderBoard(model(List.of()), CLASSIC);

        assertThat(html).containsSubsequence("data-key=\"in-review\"",
                "<section class=\"column status-waits-for-you\" data-key=\"view:waits-for-you\"><h2>"
                        + "<span class=\"column-name\">Waits for you</span>",
                "<section class=\"column status-blocked\" data-key=\"view:blocked\"><h2>"
                        + "<span class=\"column-name\">Blocked</span>",
                "data-key=\"done\"");
    }

    @Test
    void stagesHasNoClassicColumn() {
        String html = page.renderBoard(model(List.of()));

        assertThat(html).doesNotContain("view:waits-for-you").doesNotContain("view:blocked");
    }

    @Test
    void classicPutsACardThatWaitsInWaitsForYouWithItsBadgeAndTheStageWhereItStopped() {
        String html = page.renderBoard(model(List.of(card(waitsForApproval(12)))), CLASSIC);

        String column = html.substring(html.indexOf("data-key=\"view:waits-for-you\""),
                html.indexOf("data-key=\"view:blocked\""));
        assertThat(column).contains("data-key=\"12\"").contains("<span class=\"badge\">")
                .contains("<p class=\"stopped-in\">Stopped in: In review</p>");
    }

    @Test
    void classicKeepsTheRemoteControlLinkOfALiveCard() {
        String html = page.renderBoard(model(List.of(card(liveRecord(13, LINK)))), CLASSIC);

        String column = html.substring(html.indexOf("data-key=\"view:waits-for-you\""),
                html.indexOf("data-key=\"view:blocked\""));
        assertThat(column).contains("data-key=\"13\"").contains(LINK);
    }

    @Test
    void stagesDoesNotShowTheLineStoppedIn() {
        String html = page.renderBoard(model(List.of(card(waitsForApproval(12)))));

        assertThat(html).doesNotContain("stopped-in");
    }

    @Test
    void theBoardPageWithTheViewInItsAddressFetchesTheSameView() {
        BoardViewSelection fromAddress = new BoardViewSelection(BoardView.CLASSIC, BoardView.STAGES, true);

        assertThat(page.renderPage(model(List.of()), fromAddress))
                .contains("<div id=\"board\" data-source=\"/board?view=classic\">");
        assertThat(page.renderPage(model(List.of()), CLASSIC)).contains("<div id=\"board\" data-source=\"/board\">");
    }
```

The stage of `waits-for-approval` in the built-in definition gives "In review" if its previous state is `review`. If the
record of `waitsForApproval` has another previous state, change the expected text to the display name of
`FACTS.findStop(record).get().stage()`. Do not change the record to make the test pass.

- [ ] **Step 2: Run the tests to make sure they fail**

Run: `./mvnw -q test -Dtest=BoardPageTest`
Expected: a compilation failure, because `renderBoard(PageModel, BoardViewSelection)` does not exist.

- [ ] **Step 3: Change PageFrame**

In `PageFrame.java`, replace the method `render` with two methods:

```java
    String render(PageModel model, PageName page, String content) {
        return render(model, page, page.contentAddress(), content);
    }

    /** The board gives a content address with the parameter view, so that the live updates keep the view. */
    String render(PageModel model, PageName page, String contentAddress, String content) {
        return "<!DOCTYPE html>"
                + "<html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<meta name=\"color-scheme\" content=\"dark\">"
                + "<title>" + writeTitle(model, page) + "</title>"
                + "<link rel=\"stylesheet\" href=\"/page.css\">"
                + "<script src=\"/page.js\" defer></script>"
                + "</head><body><div class=\"frame\">" + sideBar.render(page)
                + "<div id=\"board\" data-source=\"" + Html.escape(contentAddress) + "\">" + content + "</div>"
                + "</div></body></html>";
    }
```

- [ ] **Step 4: Change CardRenderer**

Change the signature of `render` to `String render(IssueCard card, PageModel model, BoardView view)`. After the line
`appendTitle(html, card, model.repositoryFullName());`, add:

```java
        if (view == BoardView.CLASSIC) {
            stop.ifPresent(found -> appendStoppedIn(html, found));
        }
```

Add the method after `appendTitle`:

```java
    /** In Classic, the column of a stopped card gives its condition, so the card tells the stage where its work stopped. */
    private static void appendStoppedIn(StringBuilder html, WorkStop stop) {
        html.append("<p class=\"stopped-in\">Stopped in: ").append(Html.escape(StageNames.displayName(stop.stage())))
                .append("</p>");
    }
```

Add `import com.meterian.factory.definition.StageNames;` if the file does not have it.

- [ ] **Step 5: Change BoardPage**

Replace the body of `BoardPage` after the constructor with:

```java
    public String renderPage(PageModel model) {
        return renderPage(model, BoardViewSelection.DEFAULT);
    }

    String renderPage(PageModel model, BoardViewSelection selection) {
        return frame.render(model, PageName.BOARD, selection.boardContentAddress(), renderBoard(model, selection));
    }

    /** The board in the default view, Stages. */
    public String renderBoard(PageModel model) {
        return renderBoard(model, BoardViewSelection.DEFAULT);
    }

    /** The board has the header and the columns, so that one fetch of /board updates all the values. */
    String renderBoard(PageModel model, BoardViewSelection selection) {
        BoardColumns columns = new BoardColumns(model, selection.shown());
        StringBuilder html = new StringBuilder(header.render(model))
                .append("<h1 class=\"visually-hidden\">Board</h1><main class=\"columns\">");
        for (String column : columns.columns()) {
            appendColumn(html, column, columns, model, selection.shown());
        }
        return html.append("</main>").toString();
    }

    /** The key lets page.js find the same column in the next board, so that the column keeps its scroll position. */
    private void appendColumn(StringBuilder html, String column, BoardColumns columns, PageModel model,
            BoardView view) {
        List<IssueCard> cards = findCardsOfColumn(column, columns, model);
        html.append("<section class=\"column status-").append(Html.escape(BoardColumns.styleName(column)))
                .append("\" data-key=\"").append(Html.escape(column)).append("\"><h2>")
                .append("<span class=\"column-name\">").append(Html.escape(BoardColumns.displayName(column)))
                .append("</span>")
                .append("<span class=\"count\">").append(cards.size()).append("</span></h2>")
                .append("<div class=\"cards\">");
        if (cards.isEmpty()) {
            html.append("<p class=\"empty\">No issues</p>");
        }
        for (IssueCard card : cards) {
            html.append(cardRenderer.render(card, model, view));
        }
        html.append("</div></section>");
    }

    /** The stopped cards go first, then the cards with a done date, the newest first. The other cards go by issue number. */
    private List<IssueCard> findCardsOfColumn(String column, BoardColumns columns, PageModel model) {
        Comparator<IssueCard> newestDoneFirst = Comparator.comparing(
                (IssueCard card) -> card.doneAt().orElse(Instant.MIN)).reversed();
        Comparator<IssueCard> order = Comparator
                .comparing((IssueCard card) -> model.findStop(card.issueNumber()).isEmpty())
                .thenComparing(card -> card.doneAt().isEmpty())
                .thenComparing(newestDoneFirst)
                .thenComparingInt(IssueCard::issueNumber);
        return model.board().cards().stream()
                .filter(card -> columns.columnOf(card).equals(column))
                .sorted(order)
                .toList();
    }
```

Remove the method `findColumnsToShow`, and remove the imports that the compiler says are not used
(`StageNames`, `ArrayList`).

- [ ] **Step 6: Remove PageModel.columnOf**

In `PageModel.java`, remove the method `columnOf` and its Javadoc. In `PageModelSourceTest.java` near line 206,
replace:

```java
        assertThat(model.columnOf(model.board().cards().getFirst())).isEqualTo("in-review");
```

with:

```java
        assertThat(new BoardColumns(model, BoardView.STAGES).columnOf(model.board().cards().getFirst()))
                .isEqualTo("in-review");
```

Run `grep -rn "columnOf" src` and make sure that only `BoardColumns`, `BoardPage`, and the tests use it.

- [ ] **Step 7: Change the signatures of SettingsPage**

In `SettingsPage.java`, replace `renderPage` and `renderContent` with:

```java
    public String renderPage(PageModel model) {
        return renderPage(model, BoardViewSelection.DEFAULT);
    }

    String renderPage(PageModel model, BoardViewSelection selection) {
        return frame.render(model, PageName.SETTINGS, renderContent(model, selection));
    }

    public String renderContent(PageModel model) {
        return renderContent(model, BoardViewSelection.DEFAULT);
    }

    String renderContent(PageModel model, BoardViewSelection selection) {
        StringBuilder html = new StringBuilder(header.render(model))
                .append("<main class=\"settings\"><h1>Settings</h1><div class=\"panels\">");
        appendFactoryPanel(html, model);
        appendWorkerPanel(html, model);
        appendCapacityPanel(html, model);
        appendAboutPanel(html);
        return html.append("</div></main>").toString();
    }
```

Task 5 uses `selection` for the panel. Until then, the compiler can warn that `selection` is not used: that is
correct for this task.

- [ ] **Step 8: Change PageHandler**

In `PageHandler.java`, change the type of the two maps to
`Map<String, BiFunction<PageModel, BoardViewSelection, String>>`, and fill them so:

```java
        this.pagesByAddress = Map.of(
                PageName.BOARD.address(), pages.board()::renderPage,
                PageName.CONSOLE.address(), (model, selection) -> pages.console().renderPage(model),
                PageName.SETTINGS.address(), pages.settings()::renderPage);
        this.contentsByAddress = Map.of(
                PageName.BOARD.contentAddress(), pages.board()::renderBoard,
                PageName.CONSOLE.contentAddress(), (model, selection) -> pages.console().renderContent(model),
                PageName.SETTINGS.contentAddress(), pages.settings()::renderContent);
```

Change the parameter type of `servePage` and `serveContent` to `BiFunction<PageModel, BoardViewSelection, String>`.
In both methods, replace `page.apply(readModel(exchange))` and `content.apply(readModel(exchange))` with
`page.apply(readModel(exchange), readSelection(exchange))` and `content.apply(readModel(exchange), readSelection(exchange))`.
Add the method after `readModel`:

```java
    private static BoardViewSelection readSelection(HttpExchange exchange) {
        return BoardViewSelection.read(exchange.getRequestURI(), exchange.getRequestHeaders());
    }
```

Replace `import java.util.function.Function;` with `import java.util.function.BiFunction;`.

The two-argument methods of `BoardPage` and `SettingsPage` are package-private, and `PageHandler` is in the same
package. If the method reference `pages.board()::renderPage` is ambiguous for the compiler, use the lambda
`(model, selection) -> pages.board().renderPage(model, selection)`, and the same for the other three.

- [ ] **Step 9: Add the CSS of the line Stopped in**

In `page.css`, after the rule `.done { ... }` (near line 946), add:

```css
.stopped-in {
    margin: 0.2rem 0;
    color: var(--text-muted);
    font-size: 0.85rem;
}
```

- [ ] **Step 10: Run the tests**

Run: `./mvnw -q test -Dtest='BoardPageTest,PageModelSourceTest,BoardColumnsTest,SettingsPageTest,WebServerTest'`
Expected: the build passes, with no test failure.

- [ ] **Step 11: Commit**

```bash
git add src/main/java/com/meterian/factory/web/ src/main/resources/web/page.css src/test/java/com/meterian/factory/web/
git commit -F - <<'EOF'
Show the board in the view of the request (#185)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
EOF
```

---

### Task 5: The panel Board view on the Settings page

**Files:**
- Modify: `src/main/java/com/meterian/factory/web/SettingsPage.java`
- Modify: `src/main/resources/web/page.css`
- Test: `src/test/java/com/meterian/factory/web/SettingsPageTest.java`

- [ ] **Step 1: Write the failing tests**

Add to `SettingsPageTest`. The class has the field `page`, a `SettingsPage`. Read the top of the file for its name.

```java
    @Test
    void theBoardViewPanelHasASelectWithEachViewAndTheButtonApply() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).contains("<section class=\"panel\"><h2>Board view</h2>"
                + "<form method=\"post\" action=\"/board-view\" data-key=\"board-view\" class=\"panel-row\">"
                + "<label for=\"board-view\">View of the board</label>"
                + "<select id=\"board-view\" name=\"view\">"
                + "<option value=\"stages\" selected>Stages</option>"
                + "<option value=\"classic\">Classic</option>"
                + "</select><button>Apply</button></form></section>");
    }

    @Test
    void theSelectedOptionIsTheViewOfTheCookieAndNotTheViewOfTheAddress() {
        BoardViewSelection selection = new BoardViewSelection(BoardView.STAGES, BoardView.CLASSIC, true);

        String html = page.renderContent(new PageModelBuilder().build(), selection);

        assertThat(html).contains("<option value=\"stages\">Stages</option>")
                .contains("<option value=\"classic\" selected>Classic</option>");
    }

    @Test
    void theBoardViewPanelComesAfterTheFactoryPanel() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).containsSubsequence("<h2>Factory</h2>", "<h2>Board view</h2>", "<h2>Worker</h2>");
    }
```

- [ ] **Step 2: Run the tests to make sure they fail**

Run: `./mvnw -q test -Dtest=SettingsPageTest`
Expected: the three new tests fail, because the page has no panel Board view.

- [ ] **Step 3: Write the panel**

In `SettingsPage.renderContent(PageModel, BoardViewSelection)`, add `appendBoardViewPanel(html, selection.saved());`
after `appendFactoryPanel(html, model);`. Add the method after `appendCollectionSwitch`:

```java
    /**
     * The options come from BoardView, so a new view needs no change here. The button Apply sends the form: a change
     * of the selection alone does nothing, so the arrow keys do not send a request at each view.
     */
    private static void appendBoardViewPanel(StringBuilder html, BoardView saved) {
        html.append("<section class=\"panel\"><h2>Board view</h2>")
                .append("<form method=\"post\" action=\"").append(BoardViewHandler.ADDRESS)
                .append("\" data-key=\"board-view\" class=\"panel-row\">")
                .append("<label for=\"board-view\">View of the board</label>")
                .append("<select id=\"board-view\" name=\"").append(BoardViewSelection.PARAMETER_NAME).append("\">");
        for (BoardView view : BoardView.values()) {
            html.append("<option value=\"").append(view.value()).append('"')
                    .append(view == saved ? " selected" : "").append('>')
                    .append(Html.escape(view.displayName())).append("</option>");
        }
        html.append("</select><button>Apply</button></form></section>");
    }
```

`BoardViewHandler.ADDRESS` comes in Task 6. For this task, add the class now with only the constant, so that the code
compiles:

```java
package com.meterian.factory.web;

/** Takes the form of the board view on the Settings page, and keeps the chosen view in a cookie of the browser. */
final class BoardViewHandler {

    static final String ADDRESS = "/board-view";
}
```

Save it as `src/main/java/com/meterian/factory/web/BoardViewHandler.java`.

- [ ] **Step 4: Add the CSS of the select**

In `page.css`, after the rule `.panel-row + .panel-row { ... }` (near line 412), add:

```css
.panel select {
    margin-left: auto;
    padding: 0.3rem 0.5rem;
    color: var(--text);
    font: inherit;
    background: var(--surface-raised);
    border: 1px solid var(--border-strong);
    border-radius: 6px;
}
```

The rule `:focus-visible` of the page already gives the focus ring to the select. Check it with
`grep -n "focus-visible" src/main/resources/web/page.css`. If the rule names only some elements, add `select` to it.

- [ ] **Step 5: Run the tests to make sure they pass**

Run: `./mvnw -q test -Dtest=SettingsPageTest`
Expected: the build passes, with no test failure.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/meterian/factory/web/SettingsPage.java src/main/java/com/meterian/factory/web/BoardViewHandler.java src/main/resources/web/page.css src/test/java/com/meterian/factory/web/SettingsPageTest.java
git commit -F - <<'EOF'
Select the view of the board on the Settings page (#185)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
EOF
```

---

### Task 6: POST /board-view sets the cookie

**Files:**
- Modify: `src/main/java/com/meterian/factory/web/ActionFormReader.java`
- Modify: `src/main/java/com/meterian/factory/web/BoardViewHandler.java`
- Modify: `src/main/java/com/meterian/factory/web/WebServer.java`
- Test: `src/test/java/com/meterian/factory/web/WebServerTest.java`

- [ ] **Step 1: Write the failing tests**

Add to `WebServerTest`. The class has the helpers `get`, `post`, `postForm`, `logIn`, and `sameOrigin`. `logIn()`
gives the value of the Cookie header of a session.

```java
    @Test
    void theFormOfTheBoardViewSetsTheCookieAndGoesBackToTheSettings() {
        HttpResponse<String> answer = postForm("/board-view", logIn(), "view=classic");

        assertThat(answer.statusCode()).isEqualTo(303);
        assertThat(answer.headers().firstValue("Location")).contains("/settings");
        assertThat(answer.headers().firstValue("Set-Cookie"))
                .contains("board-view=classic; Max-Age=31536000; Path=/; HttpOnly; SameSite=Strict");
    }

    @Test
    void theFormOfTheBoardViewRefusesAnUnknownViewAGetAnotherOriginAndNoLogin() {
        assertThat(postForm("/board-view", logIn(), "view=other").statusCode()).isEqualTo(400);
        assertThat(postForm("/board-view", logIn(), "").statusCode()).isEqualTo(400);
        assertThat(postForm("/board-view", Optional.empty(), "view=classic").statusCode()).isEqualTo(401);
        assertThat(post("/board-view", logIn(), "https://other.example").statusCode()).isEqualTo(403);
        assertThat(get("/board-view", logIn()).statusCode()).isEqualTo(405);
        assertThat(postForm("/board-views", logIn(), "view=classic").statusCode()).isEqualTo(404);
    }

    @Test
    void theParameterViewHasPriorityOverTheCookieAndAnUnknownValueGivesStages() {
        String session = logIn().orElseThrow();
        Optional<String> classicCookie = Optional.of(session + "; board-view=classic");

        assertThat(get("/board", classicCookie).body()).contains("data-key=\"view:blocked\"");
        assertThat(get("/board?view=stages", classicCookie).body()).doesNotContain("data-key=\"view:blocked\"");
        assertThat(get("/board?view=other", classicCookie).body()).doesNotContain("data-key=\"view:blocked\"");
        assertThat(get("/board?view=classic", Optional.of(session)).body()).contains("data-key=\"view:blocked\"");
        assertThat(get("/?view=classic", Optional.of(session)).body())
                .contains("data-source=\"/board?view=classic\"").contains("data-key=\"view:blocked\"");
    }

    @Test
    void twoBrowsersWithTwoCookiesSeeTwoViewsOfTheSameBoardAtTheSameTime() {
        String session = logIn().orElseThrow();

        String classicBoard = get("/board", Optional.of(session + "; board-view=classic")).body();
        String stagesBoard = get("/board", Optional.of(session + "; board-view=stages")).body();

        assertThat(classicBoard).contains("data-key=\"view:waits-for-you\"");
        assertThat(stagesBoard).doesNotContain("data-key=\"view:waits-for-you\"");
    }

    @Test
    void theSettingsPageSelectsTheViewOfTheCookie() {
        String session = logIn().orElseThrow();

        assertThat(get("/settings", Optional.of(session + "; board-view=classic")).body())
                .contains("<option value=\"classic\" selected>Classic</option>");
    }
```

If the test class sends the cookie of `logIn()` in another form, for example with more than one cookie, build the
two-cookie header in the same form. The 403 of another origin comes from `SameOriginCheck`, which `WebServer` adds to
each address.

- [ ] **Step 2: Run the tests to make sure they fail**

Run: `./mvnw -q test -Dtest=WebServerTest`
Expected: the tests of the form fail: `/board-view` gives the answer of the page handler (404), not 303. The tests
of the parameter and the cookie pass already, because Task 4 did that part.

- [ ] **Step 3: Let ActionFormReader read any field**

In `ActionFormReader.java`, replace `readState` and the constant `FIELD_PREFIX` with:

```java
    Optional<String> readState(InputStream body) throws IOException, BodyTooLargeException {
        return readField(body, CardFingerprint.FIELD_NAME);
    }

    /** The value is not decoded: the fields of the forms of the page have only letters, digits, and hyphens. */
    Optional<String> readField(InputStream body, String name) throws IOException, BodyTooLargeException {
        String form = readBounded(body);
        String prefix = name + "=";
        return Arrays.stream(form.split("&"))
                .filter(field -> field.startsWith(prefix))
                .map(field -> field.substring(prefix.length()))
                .findFirst();
    }
```

Change the Javadoc of the class to: "Reads one field of a form in application/x-www-form-urlencoded. The reader reads
at most 4 KiB. The value is not decoded: a value with an escape is different from every fingerprint and every view."

- [ ] **Step 4: Write BoardViewHandler**

Replace the content of `BoardViewHandler.java` with:

```java
package com.meterian.factory.web;

import com.meterian.factory.web.ActionFormReader.BodyTooLargeException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.util.Optional;

/** Takes the form of the board view on the Settings page, and keeps the chosen view in a cookie of the browser. */
final class BoardViewHandler implements HttpHandler {

    static final String ADDRESS = "/board-view";

    private final PageLogin login;
    private final ActionFormReader formReader = new ActionFormReader();

    BoardViewHandler(PageLogin login) {
        this.login = login;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!ADDRESS.equals(exchange.getRequestURI().getPath())) {
                HttpAnswers.sendStatus(exchange, 404);
            } else if (!"POST".equals(exchange.getRequestMethod())) {
                HttpAnswers.sendMethodNotAllowed(exchange, "POST");
            } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
                HttpAnswers.sendStatus(exchange, 401);
            } else {
                saveView(exchange);
            }
        }
    }

    /** After the change, the browser goes back to the Settings page, as after the other controls. */
    private void saveView(HttpExchange exchange) throws IOException {
        Optional<BoardView> view;
        try {
            view = formReader.readField(exchange.getRequestBody(), BoardViewSelection.PARAMETER_NAME)
                    .flatMap(BoardView::find);
        } catch (BodyTooLargeException exception) {
            HttpAnswers.sendMessagePage(exchange, 413, exception.getMessage());
            return;
        }
        if (view.isEmpty()) {
            HttpAnswers.sendStatus(exchange, 400);
            return;
        }
        exchange.getResponseHeaders().set("Set-Cookie", BoardViewSelection.writeCookie(view.get()));
        HttpAnswers.sendRedirect(exchange, PageName.SETTINGS.address());
    }
}
```

- [ ] **Step 5: Add the address to WebServer**

In `WebServer.java`, add the field `private final HttpHandler boardViewHandler;` after `switchHandler`. In the
constructor, after `this.switchHandler = ...`, add `this.boardViewHandler = new BoardViewHandler(login);`. In
`start()`, after `addContext("/collection/", switchHandler);`, add:

```java
        addContext(BoardViewHandler.ADDRESS, boardViewHandler);
```

- [ ] **Step 6: Run the tests to make sure they pass**

Run: `./mvnw -q test -Dtest='WebServerTest,BoardViewSelectionTest'`
Expected: the build passes, with no test failure.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/meterian/factory/web/ActionFormReader.java src/main/java/com/meterian/factory/web/BoardViewHandler.java src/main/java/com/meterian/factory/web/WebServer.java src/test/java/com/meterian/factory/web/WebServerTest.java
git commit -F - <<'EOF'
Keep the view of the board in a cookie after a click on Apply (#185)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
EOF
```

---

### Task 7: The page.js tests and the self-check

**Files:**
- Test: `src/test/javascript/page.test.js`
- Modify: `src/main/java/com/meterian/factory/BoardSelfCheck.java`

page.js does not change. These tests make sure that it keeps the view and the selection.

- [ ] **Step 1: Write the tests**

Add to `page.test.js`, after the test "the page reads its content from the address of the page":

```js
test("a board with a view in its address fetches the same view at each update", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued", renderCards([1]))]), "/board?view=classic");
    await waitForAnswers();

    await sendBoardEvent(page, renderBoard("10:05", [renderColumn("queued", renderCards([1]))]));

    assert.deepStrictEqual(page.requests, ["/board?view=classic"]);
});

test("an update of the Settings content keeps the select of the board view and its options", async () => {
    const settings = "<main class=\"settings\"><form method=\"post\" action=\"/board-view\" data-key=\"board-view\">"
            + "<label for=\"board-view\">View of the board</label><select id=\"board-view\" name=\"view\">"
            + "<option value=\"stages\" selected>Stages</option><option value=\"classic\">Classic</option>"
            + "</select><button>Apply</button></form></main>";
    const page = openPage(settings, "/settings/content");
    await waitForAnswers();
    const select = page.board.querySelector("select");
    const options = select.querySelectorAll("option");

    await sendBoardEvent(page, settings);

    assertSameNode(page.board.querySelector("select"), select, "The select");
    assertSameNode(page.board.querySelectorAll("option")[1], options[1], "The option Classic");
    assert.ok(options[0].hasAttribute("selected"));
    assert.ok(!options[1].hasAttribute("selected"));
});
```

A browser keeps the option that the user chose when page.js does not replace the select and does not change the
attribute `selected`. The second test checks this.

If `page.requests` in the first test also has the fetch of the open of the event stream, compare with the list that
the test "the page reads its content from the address of the page" uses, and use the same form.

If `fake-dom.js` does not read an attribute without a value, such as `selected`, or does not find nodes by the tag
`select` or `option`, add that to `fake-dom.js` in the smallest form. Do not change `page.js`.

- [ ] **Step 2: Run the tests**

Run: `node --test src/test/javascript/page.test.js`
Expected: all the tests pass, with the two new tests.

- [ ] **Step 3: Add the address to the self-check**

In `BoardSelfCheck.java`, add `"/board?view=classic"` to `OTHER_PATHS`, after `"/board"`. The method `fetch`
gives an error message with `address.getPath()`: replace `address.getPath()` with `address.getRawPath()
+ Optional.ofNullable(address.getRawQuery()).map(query -> "?" + query).orElse("")`, so that the message names the
view. Add `import java.util.Optional;` if the file does not have it.

- [ ] **Step 4: Run the checks**

Run: `./mvnw -q verify`
Expected: exit code 0. The self-check is part of the tests of `BoardSelfCheck` (see `grep -rn "verifyBoard" src/test`).

- [ ] **Step 5: Commit**

```bash
git add src/test/javascript/page.test.js src/test/javascript/fake-dom.js src/main/java/com/meterian/factory/BoardSelfCheck.java
git commit -F - <<'EOF'
Test that the live updates keep the view and the selection of the board (#185)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
EOF
```

`git add` of `fake-dom.js` does nothing if the file did not change.

---

### Task 8: The docs

**Files:**
- Modify: `docs/web-page.md`
- Modify: `docs/glossary.md`

- [ ] **Step 1: Change the table of the Settings page**

In `docs/web-page.md`, section "The settings page", change "The settings page has four panels:" to "The settings
page has five panels:". In the table, after the row `| Factory | ... |`, add:

```markdown
| Board view | The view of the board in this browser: Stages or Classic. See [The board views](#the-board-views). |
```

- [ ] **Step 2: Add the section of the views**

In `docs/web-page.md`, after the section "The columns" and before the section "The cards", add:

```markdown
### The board views

Each person selects the view of the board on the settings page. A view puts the same cards in other columns. The
work of the factory, the labels, and the status comments do not change.

| View | Columns | Stopped cards |
|---|---|---|
| Stages (the default) | Queued and the stages. | In the column of their stage, with a badge. |
| Classic | Queued, the stages, Waits for you, Blocked, and the last stage. | `waiting` and `live` go to Waits for you. `blocked` goes to Blocked. |

In Classic, the columns Waits for you and Blocked come before the last stage of the workflow. For the default
workflow, the columns are Queued, In progress, In review, Waits for you, Blocked, and Done. A stopped card keeps its
badge, and it shows the stage where its work stopped, for example "Stopped in: In review".

To select a view:

1. Open the settings page.
2. In the panel Board view, select the view.
3. Click **Apply**.

The browser keeps the view in the cookie `board-view` for one year. Each browser has its own view, so two people can
see two views of the same board at the same time. An open board changes to the new view at its next update.

To open a view with a link, add `?view=classic` or `?view=stages` to the address of the board, for example
`http://127.0.0.1:8090/?view=classic`. The link does not change the view of the cookie. An unknown value opens Stages.
```

- [ ] **Step 3: Add the term to the glossary**

In `docs/glossary.md`, after the row `| board | ... |`, add:

```markdown
| board view | A rule that puts the cards of the board in columns: Stages (the default) or Classic. Each browser keeps its own view. See [Web page](web-page.md#the-board-views). |
```

- [ ] **Step 4: Check the links**

Run: `grep -n "the-board-views" docs/web-page.md docs/glossary.md`
Expected: the two links, and the heading "### The board views" in `docs/web-page.md`.

- [ ] **Step 5: Commit**

```bash
git add docs/web-page.md docs/glossary.md
git commit -F - <<'EOF'
Describe the board views (#185)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
EOF
```

---

### Added after Task 8: the card forms keep the view

The review of Task 8 found that a card button sent the browser back to `/` without `?view=`. Commit 54226fa adds the
parameter to each card form when the address of the board has it, and `ActionHandler` sends the browser back to
`/?view=<view>`. See section 2 of the spec.

### Task 9: The final checks

- [ ] **Step 1: Run all the checks**

Run: `./mvnw -q verify; echo EXIT $?` and `node --test src/test/javascript/page.test.js`
Expected: `EXIT 0`, and all the Node tests pass.

- [ ] **Step 2: Check the acceptance of #185**

| Acceptance | Where |
|---|---|
| A person selects Stages or Classic, and the selection stays after a new load | Task 5, Task 6 (`theSettingsPageSelectsTheViewOfTheCookie`) |
| `?view=` opens the view, and an unknown value opens Stages | Task 3, Task 6 |
| Two browsers show two views at the same time | Task 6 (`twoBrowsersWithTwoCookiesSeeTwoViewsOfTheSameBoardAtTheSameTime`) |
| Tests cover the grouping of each view, with `waiting`, `live`, and `blocked` | Task 2 |
| `docs/web-page.md` describes the views | Task 8 |

- [ ] **Step 3: Look at the page**

Start the board of the self-check or a test factory, and open `/settings`. Select Classic, click Apply, and open the
board. Check the columns, a stopped card, and the focus ring of the select. On a narrow screen, check that the panel
Board view fits.
