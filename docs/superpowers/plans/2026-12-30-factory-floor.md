# Factory floor Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add the board view Factory floor: each issue is a robot on one conveyor belt through the rooms of the stages.

**Architecture:** `BoardPage` gives the content to the `BoardViewContent` of the selected view. The package `web.floor`
writes its own HTML. `floor.js` copies the drawings and the details from that HTML into an element that `page.js` does
not touch, and it moves the robots there.

**Tech Stack:** Java 21, JUnit 5, AssertJ, plain JavaScript (the style of `page.js`), Node test runner. No new
dependency.

**Spec:** `docs/superpowers/specs/2026-12-30-factory-floor-design.md`

## Global Constraints

- A view does not read the HTML, the styles, or the classes of another view.
- The HTML of the cards of Stages and Classic does not change. Only `data-view` is new on `<main>`.
- The Content Security Policy does not change: no inline style in the HTML, no inline script, no external file.
- The value of the view is `factory-floor`, and its name is "Factory floor". The default view stays Stages.
- All text from GitHub and from the agents goes through `Html.escape`.
- A ride takes 1.3 seconds or less. The dialog opens in less than 100 ms.
- The clean code rules and the writing rules of `CLAUDE.md` apply to the code, the comments, and the docs.
- Do not commit, push, or open a pull request before the owner asks for it.

## Review Focus

- A title with `<`, `"`, or 200 characters shows as text, and it does not break the dialog (Task 4).
- The issue of the open dialog leaves the board: the dialog closes, and the page has no error (Task 7).
- A second live update comes during a ride: the robot goes to the newest place (Task 7).
- The window changes from wide to narrow with an open dialog: the dialog stays at its robot (Task 7).
- `sessionStorage` is not available, or has a wrong value: the floor works without the saved places (Task 7).

## The files

All the Java files are in `src/main/java/com/meterian/factory/web/`, and their tests are in the same package below
`src/test/java/`. The resources are in `src/main/resources/web/`, and the script tests are in `src/test/javascript/`.

---

### Task 1: One content for each view

**Files:** Create `BoardViewContent.java`, `ColumnsContent.java`. Modify `BoardPage.java`, `PageFrame.java`.
Test `BoardPageTest.java`, `PageFrameTest.java`.

**Interfaces, produced:**

```java
public interface BoardViewContent {
    String render(PageModel model, BoardViewSelection selection);   // the <main> element
    List<String> styles();                                          // for example "/floor.css"
    List<String> scripts();
}
```

`ColumnsContent(ZoneId zone)` has no styles and no scripts. `PageFrame.render` gets the content's styles and scripts,
after `/page.css` and `/page.js`, with `defer` on each script.

- [ ] Write `BoardPageTest.theMainElementHasTheValueOfTheView`: Stages has `<main class="columns" data-view="stages">`,
  and Classic has `data-view="classic"`.
- [ ] Write `PageFrameTest.theHeadHasTheFilesOfTheView`: the order is `/page.css`, the styles, `/page.js`, the scripts.
- [ ] Run `./mvnw -q test -Dtest='BoardPageTest,PageFrameTest'`. The new tests fail.
- [ ] Move the code of the columns from `BoardPage` to `ColumnsContent`. `BoardPage` selects the content with a
  `switch` on `BoardView`, so a new view without a content does not compile.
- [ ] Run the same command. All the tests pass, and the old assertions of `BoardPageTest` did not change.

### Task 2: The shared buttons

**Files:** Create `CardActions.java`. Modify `CardRenderer.java`. Test `CardActionsTest.java`.

**Interfaces, produced:**

```java
public final class CardActions {
    public CardActions(IssueCard card, PageModel model, BoardViewSelection selection)
    public List<PageAction> possibleActions();     // Approve, Block, Start again, Continue, Terminal, Browser; the order of the card
    public boolean isPossible(PageAction action);
    public List<String> requestLines();            // the sentences of the sent requests
    public boolean isSuspended();                  // true when there is a sent request
    public String renderForm(PageAction action);   // the form with the fingerprint, the key, and the button
    public String renderPlaceForm(PageAction action, boolean current);
}
```

- [ ] Write `CardActionsTest`:
  - an issue that waits for approval gives `APPROVE`, `BLOCK`, and the two Enter actions
  - a blocked issue gives `START_AGAIN` and `CONTINUE`
  - an issue with a remembered `factory:approve` has `isSuspended()` true, and its buttons have `disabled`
  - the form of `BLOCK` has `class="confirm-block"` and `data-issue`
- [ ] Run `./mvnw -q test -Dtest=CardActionsTest`. It does not compile.
- [ ] Move the rules and the forms from `CardRenderer`. `CardRenderer` keeps only the look: the groups and their places.
- [ ] Run `./mvnw -q test -Dtest='CardActionsTest,BoardPageTest,PageActionTest'`. All the tests pass without a change of
  an old assertion.

### Task 3: The rooms and the moods

**Files:** Create `floor/FloorRoom.java`, `floor/FloorRooms.java`, `floor/RobotMood.java`. Modify `BoardView.java`
only in Task 4. Test `floor/FloorRoomsTest.java`, `floor/RobotMoodTest.java`.

**Interfaces, produced:**

```java
record FloorRoom(String stage, String name, RoomKind kind, List<IssueCard> cards)   // the robots in their order
enum RoomKind { DOCK, WORKSHOP, INSPECTION, SHIPPING, OTHER }
final class FloorRooms { static List<FloorRoom> of(PageModel model); }
enum RobotMood { APPROVAL, WAITING, LIVE, BLOCKED, SENT, SLEEPS, DELIVERED, CHECKS, WORKS;
    String bubble(); String styleClass();
    static RobotMood of(IssueCard card, FloorRoom room, PageModel model, CardActions actions); }
```

The order of the cards: the stopped cards, then the cards with a done date (the newest first), then the issue number.
The last room has the kind `SHIPPING` when there are two rooms or more. The kinds of the other rooms come from the
stages `queued`, `in-progress`, and `in-review`.

- [ ] Write `FloorRoomsTest`:
  - `queued, in-progress, in-review, done` gives "Loading dock", "Workshop", "Inspection", "Shipping"
  - `queued, design, build, live-test` gives "Loading dock", "Design", "Build", "Shipping"
  - only `queued` gives one room, "Loading dock"
  - a card with the stage `old-stage` gives the room "Old stage" before the last room
  - a card with a `WorkStop` in `in-review` is in "Inspection", and it is the first robot
- [ ] Write `RobotMoodTest`, one test for each row of the table in the section 2 of the spec, with the exact bubble. A
  sent request gives `SENT` and "Message received", also for a blocked issue.
- [ ] Run `./mvnw -q test -Dtest='FloorRoomsTest,RobotMoodTest'`. It does not compile. Implement. The tests pass.

### Task 4: The HTML of the floor

**Files:** Create `floor/FactoryFloorContent.java`, `floor/RobotDrawing.java`, `floor/RoomDrawing.java`,
`floor/RobotDetails.java`. Modify `BoardView.java`, `BoardPage.java`, and the visibility of the classes that the floor
needs. Test `floor/FactoryFloorContentTest.java`, `BoardViewTest.java`, `BoardViewSeparationTest.java`.

**Interfaces, produced:** `public FactoryFloorContent(ZoneId zone) implements BoardViewContent`, with the styles
`/floor.css` and the scripts `/floor-belt.js`, `/floor.js`. The HTML, which Tasks 6 and 7 read:

```html
<main class="floor" data-view="factory-floor" data-running="true">
  <div class="floor-stage" data-key="floor-stage" data-keep></div>
  <section class="floor-room room-workshop" data-key="in-progress">
    <h2 class="floor-sign">Workshop <span class="floor-count">In progress, 3</span></h2>
    <svg class="floor-drawing" viewBox="0 0 330 190" aria-hidden="true">…</svg>
    <div class="floor-robots">
      <article class="floor-robot mood-blocked" data-key="9" data-label="#9 Check a coupon code. In progress. Blocked!">
        <span class="floor-bubble">Blocked!</span>
        <svg class="robot" viewBox="0 0 142 158" aria-hidden="true">…</svg>
        <details class="floor-details"><summary>#9 Check a coupon code</summary><div class="floor-facts">…</div></details>
      </article>
    </div>
  </section>
</main>
```

`data-running` is `false` only in the state stopped. The SVG paths come from the mockup, with classes in place of colors.
The mockup is `/tmp/claude-1000/s/200601431186/scratchpad/views/index.html`.

- [ ] Write `FactoryFloorContentTest`:
  - the main element has the attributes above, and the stage area comes first and is empty
  - a lamp has the class `lamp-passed`, `lamp-failed`, or `lamp-none`, one for each review name of the issue
  - the details have the title link, the state, the note, the reviews with their links, the entries, the risk, the
    context, the pull request, the done date, and the live links
  - the details have the forms of `CardActions.possibleActions()`, for a waiting, a live, a blocked, and a working issue
  - the title `<b>"x"` is escaped in the text and in `data-label`
  - the HTML has no `style=`
- [ ] Write `BoardViewSeparationTest`: no file of `web/floor` contains `CardRenderer`, `ColumnsContent`, or
  `BoardColumns`, and those three files do not contain `web.floor`.
- [ ] Add `factory-floor` to `BoardViewTest`. Run the three tests. They fail. Implement. They pass.

### Task 5: The view in an open tab, and the files

**Files:** Modify `page.js`, `WebServer.java`, `BoardSelfCheck.java`. Create `floor.css`, and the first `floor-belt.js`
and `floor.js`. Test `page.test.js`, `WebServerTest.java`.

- [ ] Write in `page.test.js`:
  - an update with another `data-view` on `main` gives `page.reloads === 1`, and the content does not change
  - an update with the same `data-view`, or without it in the two contents, gives `page.reloads === 0`
- [ ] Write in `WebServerTest`: `/?view=factory-floor` contains `/floor.js`, `/` does not, and the three files give 200
  with the correct `Content-Type`.
- [ ] Run `node --test src/test/javascript/page.test.js` and `./mvnw -q test -Dtest=WebServerTest`. The new tests fail.
- [ ] Add the comparison to `updateBoard`, before `updateChildren`. Add the three addresses to `WebServer`, and those
  and `/board?view=factory-floor` to `BoardSelfCheck`.
- [ ] Write `floor.css` for the sections without the script: the rooms one under the other, with robots in rows. The
  rule `.floor-stage:not(:empty) ~ .floor-room` hides the sections.
- [ ] Run the two commands again. The tests pass.

### Task 6: The belt

**Files:** Create `floor-belt.js`. Test `floor-belt.test.js`. Modify `PageScriptTest.java` to run each `*.test.js` file.

**Interfaces, produced:** the global `FloorBelt`, with two functions that do not use the page:

```js
FloorBelt.create(roomCount, wide)
// { width, height, path, length, points: [{ distance, x, y }],
//   rooms: [{ x, y, width, height, signX, signY, drawingX, drawingY, start, end, above }] }
// start and end are distances on the belt. "above" tells that the dialog goes above the robot.
FloorBelt.findPlaces(room, robotCount, maximum)
// { distances: [...], hiddenCount }
```

Values: the width is 1400 (wide) or 640 (narrow). A robot is 122 wide. The space between two robots is 165, and 90 at
least. The points have 6 units between them. Wide has two rows for 6 rooms or less, and then 3 rooms in each row. Narrow
has one room in each row.

- [ ] Write `floor-belt.test.js`, for 2 to 8 rooms and the two widths:
  - the distances of the rooms grow in the order of the rooms, and do not overlap
  - each point is inside the width and the height, with the exception of the start of the belt
  - two neighbor points have 7 units or less between them, so the belt has no hole at a corner
  - 1 room also gives a belt
- [ ] Write the tests of `findPlaces`:
  - 1 robot is in the middle of the room
  - 3 robots have the space 165 when the room permits it
  - 30 robots give a space of 90 or more, and `distances.length + hiddenCount === 30`
  - 8 robots with the maximum 3 give `hiddenCount === 5`
- [ ] Run `node --test src/test/javascript/floor-belt.test.js`. It fails. Implement with lines and arcs. It passes.

### Task 7: The movement and the dialog

**Files:** Modify `floor.js`, `floor.css`, `fake-dom.js`. Test `floor.test.js`.

**Interfaces, consumed:** the HTML of Task 4, and `FloorBelt` of Task 6. **Produced:** in the stage area, a
`button.floor-robot-button` with `data-issue` for each robot, `div.floor-dialog` with `role="dialog"`, and
`button.floor-more` for the hidden robots. The key of `sessionStorage` is `factory-floor`, with
`{ places: { "14": 812 }, openIssue: 14 }`.

Extend `fake-dom.js` with only the functions that `floor.js` uses, for example `cloneNode`, `closest`, `style`, and a
`MutationObserver` that a test starts. The test controls the time of `requestAnimationFrame`.

- [ ] Write `floor.test.js`, the drawing: one button for each robot, with `data-label` as its `aria-label`. A room with
  too many issues has the button "+N". Its list opens the details of a hidden issue.
- [ ] Write the tests of the dialog: a click opens it with a copy of the facts and the forms. A second click, a click on
  the floor, the close button, and Escape close it, and the focus goes back to the robot.
- [ ] Write the tests of the update:
  - a robot that keeps its place does not move, and the open dialog stays the same node
  - new facts replace the old facts, and the focus stays on the button with the same `data-key`
  - an issue in another room rides, and it is at its place after 1.3 seconds
  - with reduced motion, it is there at once
- [ ] Write one test for each line of the Review Focus that names Task 7.
- [ ] Run `node --test src/test/javascript/floor.test.js`. It fails. Implement. It passes.
- [ ] Complete `floor.css` with the look of the mockup. The belt runs only with `data-running="true"`, and not with
  `prefers-reduced-motion`.

### Task 8: The check in Chrome, and the docs

**Files:** Modify `docs/web-page.md`, `docs/glossary.md`, `README.md`. Create `docs/images/factory-floor.png`.

- [ ] Start the real `WebServer` with demo cards on a free local port, from a program outside the repository.
- [ ] Look at the floor at the widths 1440, 1100, 720, and 400. Look at it also without JavaScript, and with 30 issues in
  Queued. Look at Stages and Classic, and compare them with the pages of `main`.
- [ ] Measure the time from a click to the open dialog. It is less than 100 ms.
- [ ] Use only the keyboard to open a robot, reach its buttons, and close the dialog.
- [ ] Make sure that the console of Chrome has no error of the security policy.
- [ ] Write the docs of the section 8 of the spec, and make the picture.
- [ ] Run `./mvnw verify`. It ends with `BUILD SUCCESS`.
