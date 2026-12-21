# The console of the board: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A button on the board opens a console on the right, which shows the log events of the factory live.

**Architecture:** `WorkerEvents` writes each log event to an `EventLines`. A fan-out now gives each line to
`events.jsonl`, to a memory of the last 200 lines, and to the board, which wakes the stream `/events`. `page.js` then
reads the new address `/console`, but only when the console is open.

**Tech Stack:** Java 21, Maven, JUnit 5, AssertJ, Jackson, the HTTP server of the JDK, JavaScript without a library.

**Spec:** `docs/superpowers/specs/2026-12-21-board-console-design.md`

## Rules for all the tasks

- Work in `.worktree/board-console`, on the branch `feature/board-console`.
- Write all the text in Simplified Technical English. Use full names in the code, not `ctx` or `repo`.
- Run the full tests with `-DforkCount=6`. When a test fails only with 6 processes, run its class alone first.
- End each commit message with the two attribution lines of the session.

## Files

`M` is `src/main/java/com/meterian/factory`. `T` is `src/test/java/com/meterian/factory`.

| File | Responsibility |
|---|---|
| `M/events/ConsoleLineType.java` (new) | The types that the console shows. |
| `M/events/ConsoleLine.java` (new) | One line of the console, read from its JSON. |
| `M/events/ConsoleLines.java` (new) | The last 200 lines in memory. |
| `M/events/EventLinesFanOut.java` (new) | Gives one line to more than one destination. |
| `M/web/ActionEndText.java` (new) | The text of an ended action. |
| `M/web/ConsoleRenderer.java` (new) | The HTML of the lines. |
| `M/web/ConsoleHandler.java` (new) | `GET /console`. |
| `M/web/WebServer.java`, `M/Main.java`, `M/BoardSelfCheck.java` | The connections. |
| `M/web/BoardPage.java`, `web/page.js`, `web/page.css` | The button and the panel. |

---

### Task 1: The lines in memory

**Files:** Create `M/events/ConsoleLineType.java`, `M/events/ConsoleLine.java`, `M/events/ConsoleLines.java`. Test:
`T/events/ConsoleLinesTest.java`.

- [ ] **Step 1: Write the failing test**

```java
package com.meterian.factory.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConsoleLinesTest {

    @TempDir
    Path folder;

    private static String blockedLine(int issueNumber) {
        return "{\"time\":\"2026-11-22T17:20:04Z\",\"type\":\"blocked\",\"issue\":" + issueNumber
                + ",\"reason\":\"No build\"}";
    }

    private static List<Integer> issueNumbersOf(ConsoleLines lines) {
        return lines.snapshot().stream().map(line -> line.fields().path("issue").asInt()).toList();
    }

    @Test
    void keepsTheLinesInTheirOrder() {
        ConsoleLines lines = new ConsoleLines();

        lines.append(blockedLine(1));
        lines.append(blockedLine(2));

        assertThat(issueNumbersOf(lines)).containsExactly(1, 2);
        assertThat(lines.snapshot().getFirst().type()).isEqualTo(ConsoleLineType.BLOCKED);
    }

    @Test
    void keepsOnlyTheNewestLinesAndTheirNumbers() {
        ConsoleLines lines = new ConsoleLines();

        for (int issueNumber = 1; issueNumber <= ConsoleLines.MAXIMUM_LINES + 1; issueNumber++) {
            lines.append(blockedLine(issueNumber));
        }

        assertThat(lines.snapshot()).hasSize(ConsoleLines.MAXIMUM_LINES);
        assertThat(lines.snapshot().getFirst().number()).isEqualTo(2);
        assertThat(issueNumbersOf(lines)).startsWith(2).endsWith(ConsoleLines.MAXIMUM_LINES + 1);
    }

    @Test
    void skipsTheLinesThatTheConsoleDoesNotShow() {
        ConsoleLines lines = new ConsoleLines();

        lines.append("{\"time\":\"2026-11-22T17:20:04Z\",\"type\":\"cost\",\"issue\":1,\"cost_usd\":0.5}");
        lines.append("{\"time\":\"2026-11-22T17:20:04Z\",\"type\":\"of a later version\"}");
        lines.append("{\"time\":\"yesterday\",\"type\":\"blocked\",\"reason\":\"No build\"}");
        lines.append("{\"time\":\"2026-11-22T17:2");
        lines.append("");

        assertThat(lines.snapshot()).isEmpty();
    }

    @Test
    void readsTheLinesOfTheEarlierRuns() throws Exception {
        Path file = folder.resolve("events.jsonl");
        Files.writeString(file, blockedLine(1) + "\nnot JSON\n" + blockedLine(2) + "\n");

        ConsoleLines lines = ConsoleLines.readFrom(file);
        lines.append(blockedLine(3));

        assertThat(issueNumbersOf(lines)).containsExactly(1, 2, 3);
    }

    @Test
    void startsEmptyWithoutAFile() {
        assertThat(ConsoleLines.readFrom(folder.resolve("events.jsonl")).snapshot()).isEmpty();
    }

    @Test
    void startsEmptyWhenTheFileCannotBeRead() {
        assertThat(ConsoleLines.readFrom(folder).snapshot()).isEmpty();
    }
}
```

- [ ] **Step 2: Run the test**

Run: `./mvnw -q test -Dtest=ConsoleLinesTest`
Expected: a compilation error, because `ConsoleLines` does not exist.

- [ ] **Step 3: Write the three classes**

`ConsoleLineType.java`:

```java
package com.meterian.factory.events;

import java.util.Arrays;
import java.util.Optional;

/** The types of the log events that the console of the board shows. The header of the board shows the cost. */
public enum ConsoleLineType {
    WORKER("worker"),
    MOVE("move"),
    ACTION_END("action-end"),
    PULL_REQUEST("pr"),
    BLOCKED("blocked"),
    QUESTION("question"),
    WAIT("wait");

    private final String fieldValue;

    ConsoleLineType(String fieldValue) {
        this.fieldValue = fieldValue;
    }

    static Optional<ConsoleLineType> find(String fieldValue) {
        return Arrays.stream(values()).filter(type -> type.fieldValue.equals(fieldValue)).findFirst();
    }
}
```

`ConsoleLine.java`:

```java
package com.meterian.factory.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * One log event that the console shows.
 *
 * @param number the position of the line, so that the page finds the same line again after an update
 * @param fields all the fields of the log event
 */
public record ConsoleLine(long number, Instant time, ConsoleLineType type, JsonNode fields) {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Empty for a type that the console does not show, and for a line that is not a log event. */
    static Optional<ConsoleLine> parse(long number, String jsonLine) {
        try {
            JsonNode fields = JSON.readTree(jsonLine);
            Optional<ConsoleLineType> type = ConsoleLineType.find(fields.path("type").asText());
            if (type.isEmpty()) {
                return Optional.empty();
            }
            Instant time = Instant.parse(fields.path("time").asText());
            return Optional.of(new ConsoleLine(number, time, type.get(), fields));
        } catch (JsonProcessingException | DateTimeParseException exception) {
            return Optional.empty();
        }
    }
}
```

`ConsoleLines.java`:

```java
package com.meterian.factory.events;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** The newest log events in memory, for the console of the board. */
public final class ConsoleLines implements EventLines {

    static final int MAXIMUM_LINES = 200;
    private static final System.Logger LOGGER = System.getLogger(ConsoleLines.class.getName());

    private final Deque<ConsoleLine> lines = new ArrayDeque<>();
    private long nextNumber = 1;

    /** Reads the history of the earlier runs. Without a readable file, the console starts empty. */
    public static ConsoleLines readFrom(Path eventsFile) {
        if (!Files.exists(eventsFile)) {
            return new ConsoleLines();
        }
        try {
            return readLines(eventsFile);
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The console of the board starts empty, because " + eventsFile
                    + " cannot be read: " + exception.getMessage());
            return new ConsoleLines();
        }
    }

    /** An InputStreamReader replaces the bytes that are not UTF-8, so one bad line does not stop the read. */
    private static ConsoleLines readLines(Path eventsFile) throws IOException {
        ConsoleLines history = new ConsoleLines();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(Files.newInputStream(eventsFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                history.append(line);
            }
        }
        return history;
    }

    @Override
    public synchronized void append(String line) {
        ConsoleLine.parse(nextNumber, line).ifPresent(this::keep);
    }

    /** The oldest line is the first. */
    public synchronized List<ConsoleLine> snapshot() {
        return List.copyOf(lines);
    }

    private void keep(ConsoleLine line) {
        lines.addLast(line);
        nextNumber++;
        if (lines.size() > MAXIMUM_LINES) {
            lines.removeFirst();
        }
    }
}
```

- [ ] **Step 4: Run the test**

Run: `./mvnw -q test -Dtest=ConsoleLinesTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src && git commit -m "Keep the newest log events in memory for the console"
```

---

### Task 2: The fan-out

**Files:** Create `M/events/EventLinesFanOut.java`. Test: `T/events/EventLinesFanOutTest.java`.

- [ ] **Step 1: Write the failing test**

```java
package com.meterian.factory.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventLinesFanOutTest {

    @Test
    void givesEachLineToEachDestinationInOrder() {
        List<String> calls = new ArrayList<>();
        EventLines fanOut = new EventLinesFanOut(List.of(line -> calls.add("first " + line),
                line -> calls.add("second " + line)));

        fanOut.append("a");
        fanOut.append("b");

        assertThat(calls).containsExactly("first a", "second a", "first b", "second b");
    }
}
```

- [ ] **Step 2: Run the test**

Run: `./mvnw -q test -Dtest=EventLinesFanOutTest`
Expected: a compilation error, because `EventLinesFanOut` does not exist.

- [ ] **Step 3: Write the class**

```java
package com.meterian.factory.events;

import java.util.List;

/** Gives each line to all the destinations, in their order. */
public final class EventLinesFanOut implements EventLines {

    private final List<EventLines> destinations;

    public EventLinesFanOut(List<EventLines> destinations) {
        this.destinations = List.copyOf(destinations);
    }

    /** The lock gives the lines of two threads to each destination in the same order. */
    @Override
    public synchronized void append(String line) {
        destinations.forEach(destination -> destination.append(line));
    }
}
```

- [ ] **Step 4: Run the test**

Run: `./mvnw -q test -Dtest=EventLinesFanOutTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src && git commit -m "Give each log event line to more than one destination"
```

---

### Task 3: The HTML of the lines

**Files:** Create `M/web/ActionEndText.java`, `M/web/ConsoleRenderer.java`. Test: `T/web/ConsoleRendererTest.java`.

- [ ] **Step 1: Write the failing test**

```java
package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.events.ConsoleLines;
import com.meterian.factory.testing.MutableClock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class ConsoleRendererTest {

    private static final Instant NOW = Instant.parse("2026-11-22T18:00:00Z");

    private final ConsoleLines lines = new ConsoleLines();
    private final ConsoleRenderer renderer = new ConsoleRenderer(lines, ZoneId.of("Europe/Rome"),
            new MutableClock(NOW));

    /** Renders one line of the issue 39, at 18:20:05 in Rome. */
    private String render(String type, String otherFields) {
        lines.append("{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"" + type + "\",\"issue\":39," + otherFields + "}");
        return renderer.render();
    }

    private String renderActionEnd(String action, String result, int seconds, String actionFields) {
        return render("action-end", "\"state\":\"any\",\"action\":\"" + action + "\",\"result\":\"" + result
                + "\",\"duration_s\":" + seconds + actionFields);
    }

    @Test
    void tellsThatThereIsNoEvent() {
        assertThat(renderer.render()).isEqualTo("<p class=\"empty\">No events yet</p>");
    }

    @Test
    void showsAMoveInTheColorOfItsColumn() {
        String html = render("move", "\"from\":\"build\",\"event\":\"passed\",\"to\":\"review\","
                + "\"column\":\"in-review\",\"entries\":{}");

        assertThat(html).isEqualTo("<ol class=\"console-lines\">"
                + "<li class=\"console-line status-in-review\" data-key=\"1\">"
                + "<span class=\"console-time\">18:20:05</span> <span class=\"console-issue\">#39</span>"
                + "<span class=\"console-text\">build → review, passed</span></li></ol>");
    }

    @Test
    void showsAMoveWithoutAnEvent() {
        assertThat(render("move", "\"from\":\"build\",\"to\":\"blocked\",\"column\":\"blocked\""))
                .contains(">build → blocked</span>");
    }

    @Test
    void showsTheStartAndTheStopOfTheWorkerWithoutAnIssue() {
        lines.append("{\"time\":\"2026-11-22T17:20:05Z\",\"type\":\"worker\",\"event\":\"start\","
                + "\"version\":\"0.8.0\",\"repository\":\"a/b\"}");
        lines.append("{\"time\":\"2026-11-22T17:20:06Z\",\"type\":\"worker\",\"event\":\"stop\","
                + "\"version\":\"0.8.0\",\"repository\":\"a/b\"}");

        assertThat(renderer.render()).contains(">Worker started, version 0.8.0<", ">Worker stopped<")
                .doesNotContain("console-issue");
    }

    @Test
    void showsABuildWithItsExitCodeOnlyWhenItFailed() {
        assertThat(renderActionEnd("build", "failed", 45, ",\"exit_code\":1"))
                .contains("class=\"console-line\"", ">build: failed, 45 s (exit code 1)<");
        assertThat(renderActionEnd("build", "passed", 60, ",\"exit_code\":0")).contains(">build: passed, 1 min<");
    }

    @Test
    void showsOnlyTheReviewsThatDidNotApprove() {
        assertThat(renderActionEnd("reviews", "rejected", 612, ",\"reviews\":{"
                + "\"correctness\":{\"verdict\":\"approve\",\"findings\":0},"
                + "\"security\":{\"verdict\":\"reject\",\"findings\":2},"
                + "\"quality\":{\"verdict\":\"reject\",\"findings\":1}}"))
                .contains(">reviews: rejected, 10 min (security: 2 findings, quality: 1 finding)<");
    }

    @Test
    void showsTheRiskAndTheReasonOfTheMergeGate() {
        assertThat(renderActionEnd("risk", "assessed", 3900, ",\"risk\":\"low\",\"small\":true"))
                .contains(">risk: assessed, 1 h 5 min (low)<");
        assertThat(renderActionEnd("merge-gate", "needs-approval", 1, ",\"reason\":\"The merge needs approval.\""))
                .contains(">merge-gate: needs-approval, 1 s (The merge needs approval.)<");
    }

    @Test
    void showsAnActionWithAnErrorInRed() {
        assertThat(renderActionEnd("coding", "error", 3, "")).contains("console-line console-problem");
        assertThat(renderActionEnd("coding", "blocked", 3, "")).contains("console-line console-problem");
    }

    @Test
    void showsAPullRequestWithItsLink() {
        assertThat(render("pr", "\"event\":\"opened\",\"url\":\"https://github.com/a/b/pull/4\""))
                .contains("class=\"console-line\"", "<a href=\"https://github.com/a/b/pull/4\" target=\"_blank\" "
                        + "rel=\"noopener noreferrer\">Pull request opened</a>");
        assertThat(render("pr", "\"event\":\"merged\",\"url\":\"https://github.com/a/b/pull/4\""))
                .contains("console-line console-success", ">Pull request merged</a>");
    }

    @Test
    void makesNoLinkForAnotherAddress() {
        assertThat(render("pr", "\"event\":\"opened\",\"url\":\"javascript:alert(1)\""))
                .contains(">Pull request opened</span>").doesNotContain("<a ", "javascript");
    }

    @Test
    void showsABlockAQuestionAndAWait() {
        assertThat(render("blocked", "\"reason\":\"No build\""))
                .contains("console-line console-problem", ">Blocked: No build<");
        assertThat(render("question", "\"first_line\":\"Which key?\""))
                .contains("console-line console-attention", ">Question: Which key?<");
        assertThat(render("wait", "\"reason\":\"usage limit\",\"until\":\"2026-11-22T19:00:00Z\""))
                .contains("console-line console-attention", ">The worker waits: usage limit, until 20:00:00<");
    }

    @Test
    void escapesTheTextFromOutside() {
        assertThat(render("question", "\"first_line\":\"<script>alert(1)</script>\""))
                .contains("&lt;script&gt;").doesNotContain("<script>");
        assertThat(render("move", "\"from\":\"a\",\"to\":\"b\",\"column\":\"x\\\"><b>\"")).doesNotContain("<b>");
    }

    @Test
    void showsTheDateOfAnotherDay() {
        lines.append("{\"time\":\"2026-11-20T17:20:05Z\",\"type\":\"blocked\",\"issue\":1,\"reason\":\"No build\"}");

        assertThat(renderer.render()).contains(">2026-11-20 18:20:05<");
    }
}
```

- [ ] **Step 2: Run the test**

Run: `./mvnw -q test -Dtest=ConsoleRendererTest`
Expected: a compilation error, because `ConsoleRenderer` does not exist.

- [ ] **Step 3: Write the two classes**

`ActionEndText.java`:

```java
package com.meterian.factory.web;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.Optional;
import java.util.stream.Collectors;

/** The text of an ended action for the console: the action, the result, the duration, and the details. */
final class ActionEndText {

    private static final String APPROVE_VERDICT = "approve";

    private ActionEndText() {
    }

    /** The text is not safe for HTML: the caller escapes it. */
    static String describe(JsonNode fields) {
        String details = describeDetails(fields).map(text -> " (" + text + ")").orElse("");
        return fields.path("action").asText() + ": " + fields.path("result").asText() + ", "
                + describeDuration(Duration.ofSeconds(fields.path("duration_s").asLong())) + details;
    }

    private static Optional<String> describeDetails(JsonNode fields) {
        return switch (fields.path("action").asText()) {
            case "build" -> describeExitCode(fields.path("exit_code").asInt(0));
            case "reviews" -> describeRejections(fields.path("reviews"));
            case "risk" -> findText(fields, "risk");
            case "merge-gate" -> findText(fields, "reason");
            default -> Optional.empty();
        };
    }

    private static Optional<String> describeExitCode(int exitCode) {
        return exitCode == 0 ? Optional.empty() : Optional.of("exit code " + exitCode);
    }

    private static Optional<String> describeRejections(JsonNode reviews) {
        String rejections = reviews.properties().stream()
                .filter(review -> !APPROVE_VERDICT.equals(review.getValue().path("verdict").asText()))
                .map(review -> review.getKey() + ": " + describeFindings(review.getValue().path("findings").asInt()))
                .collect(Collectors.joining(", "));
        return rejections.isEmpty() ? Optional.empty() : Optional.of(rejections);
    }

    private static String describeFindings(int count) {
        return count == 1 ? "1 finding" : count + " findings";
    }

    private static Optional<String> findText(JsonNode fields, String name) {
        return Optional.of(fields.path(name).asText()).filter(text -> !text.isEmpty());
    }

    private static String describeDuration(Duration duration) {
        if (duration.toMinutes() == 0) {
            return duration.toSeconds() + " s";
        }
        if (duration.toHours() == 0) {
            return duration.toMinutes() + " min";
        }
        return duration.toHours() + " h " + duration.toMinutesPart() + " min";
    }
}
```

`ConsoleRenderer.java`:

```java
package com.meterian.factory.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.meterian.factory.events.ConsoleLine;
import com.meterian.factory.events.ConsoleLines;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

/** Writes the HTML of the console of the board: one list item for each log event, the oldest first. */
public final class ConsoleRenderer {

    private static final Set<String> PROBLEM_RESULTS = Set.of("error", "blocked");
    private static final String SAFE_LINK_START = "https://";
    private static final String NO_CLASS = "";
    private static final String PROBLEM_CLASS = " console-problem";
    private static final String ATTENTION_CLASS = " console-attention";
    private static final String SUCCESS_CLASS = " console-success";

    private final ConsoleLines lines;
    private final ZoneId zone;
    private final Clock clock;
    private final DateTimeFormatter timeFormat;
    private final DateTimeFormatter dateAndTimeFormat;

    public ConsoleRenderer(ConsoleLines lines, ZoneId zone, Clock clock) {
        this.lines = lines;
        this.zone = zone;
        this.clock = clock;
        this.timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(zone);
        this.dateAndTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone);
    }

    public String render() {
        List<ConsoleLine> linesToShow = lines.snapshot();
        if (linesToShow.isEmpty()) {
            return "<p class=\"empty\">No events yet</p>";
        }
        StringBuilder html = new StringBuilder("<ol class=\"console-lines\">");
        linesToShow.forEach(line -> appendLine(html, line));
        return html.append("</ol>").toString();
    }

    /** The key lets page.js find the same line in the next list, so that the lines keep their place. */
    private void appendLine(StringBuilder html, ConsoleLine line) {
        html.append("<li class=\"console-line").append(findColorClass(line)).append("\" data-key=\"")
                .append(line.number()).append("\"><span class=\"console-time\">").append(formatTime(line.time()))
                .append("</span>");
        if (line.fields().has("issue")) {
            html.append(" <span class=\"console-issue\">#").append(line.fields().path("issue").asInt())
                    .append("</span>");
        }
        html.append("<span class=\"console-text\">").append(renderText(line)).append("</span></li>");
    }

    private static String findColorClass(ConsoleLine line) {
        JsonNode fields = line.fields();
        return switch (line.type()) {
            case WORKER -> NO_CLASS;
            case MOVE -> " status-" + Html.escape(fields.path("column").asText());
            case ACTION_END -> PROBLEM_RESULTS.contains(fields.path("result").asText()) ? PROBLEM_CLASS : NO_CLASS;
            case PULL_REQUEST -> isMerged(fields) ? SUCCESS_CLASS : NO_CLASS;
            case BLOCKED -> PROBLEM_CLASS;
            case QUESTION, WAIT -> ATTENTION_CLASS;
        };
    }

    private String renderText(ConsoleLine line) {
        JsonNode fields = line.fields();
        return switch (line.type()) {
            case WORKER -> Html.escape(describeWorker(fields));
            case MOVE -> Html.escape(describeMove(fields));
            case ACTION_END -> Html.escape(ActionEndText.describe(fields));
            case PULL_REQUEST -> renderPullRequest(fields);
            case BLOCKED -> Html.escape("Blocked: " + fields.path("reason").asText());
            case QUESTION -> Html.escape("Question: " + fields.path("first_line").asText());
            case WAIT -> Html.escape(describeWait(fields));
        };
    }

    private static String describeWorker(JsonNode fields) {
        return "start".equals(fields.path("event").asText())
                ? "Worker started, version " + fields.path("version").asText()
                : "Worker stopped";
    }

    private static String describeMove(JsonNode fields) {
        String event = fields.has("event") ? ", " + fields.path("event").asText() : "";
        return fields.path("from").asText() + " → " + fields.path("to").asText() + event;
    }

    private static String renderPullRequest(JsonNode fields) {
        String text = isMerged(fields) ? "Pull request merged" : "Pull request opened";
        String address = fields.path("url").asText();
        if (!address.startsWith(SAFE_LINK_START)) {
            return text;
        }
        return "<a href=\"" + Html.escape(address) + "\" target=\"_blank\" rel=\"noopener noreferrer\">" + text
                + "</a>";
    }

    private static boolean isMerged(JsonNode fields) {
        return "merged".equals(fields.path("event").asText());
    }

    private String describeWait(JsonNode fields) {
        return "The worker waits: " + fields.path("reason").asText() + ", until "
                + formatTimeText(fields.path("until").asText());
    }

    /** A line of the file can have a bad time, and one bad line must not hide the console. */
    private String formatTimeText(String timeText) {
        try {
            return formatTime(Instant.parse(timeText));
        } catch (DateTimeException exception) {
            return timeText;
        }
    }

    private String formatTime(Instant time) {
        boolean isToday = LocalDate.ofInstant(time, zone).equals(LocalDate.ofInstant(clock.instant(), zone));
        return (isToday ? timeFormat : dateAndTimeFormat).format(time);
    }
}
```

`JsonNode.properties()` needs Jackson 2.15 or later. If it does not compile, check the version in `pom.xml` first.

- [ ] **Step 4: Run the test**

Run: `./mvnw -q test -Dtest=ConsoleRendererTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src && git commit -m "Write the HTML of the console lines"
```

---

### Task 4: The address `/console` and the connections

**Files:** Create `M/web/ConsoleHandler.java`. Modify `M/web/WebServer.java`, `M/Main.java`, `M/BoardSelfCheck.java`.
Test: `T/web/WebServerTest.java`, `T/MainTest.java`.

- [ ] **Step 1: Write the failing tests**

In `WebServerTest`, import `com.meterian.factory.events.ConsoleLines`. Add the field below the field `board`:

```java
    private final ConsoleLines consoleLines = new ConsoleLines();
```

Change the two calls of `new WebServer(`. In `startServer`:

```java
        server = new WebServer(settings, login, createModelSource(), new BoardPage(ZoneOffset.UTC), board, actions,
                new ConsoleRenderer(consoleLines, ZoneOffset.UTC, clock));
```

In `startServerWithoutPassword`:

```java
        server = new WebServer(settings, new NoPasswordLogin(), createModelSource(), new BoardPage(ZoneOffset.UTC),
                board, createPageActions(), new ConsoleRenderer(consoleLines, ZoneOffset.UTC, clock));
```

Add the tests:

```java
    @Test
    void theConsoleGivesTheLogEvents() {
        consoleLines.append("{\"time\":\"2026-11-02T09:00:00Z\",\"type\":\"blocked\",\"issue\":12,"
                + "\"reason\":\"No build\"}");

        HttpResponse<String> console = get("/console", logIn());

        assertThat(console.statusCode()).isEqualTo(200);
        assertThat(console.body()).contains("Blocked: No build").doesNotContain("<html");
        assertThat(console.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(console.headers().firstValue("Content-Security-Policy")).contains(EXPECTED_POLICY);
    }

    @Test
    void theConsoleNeedsTheLogin() {
        assertThat(get("/console", Optional.empty()).statusCode()).isEqualTo(401);
    }

    @Test
    void theConsoleAcceptsOnlyGetOnItsAddress() {
        Optional<String> cookie = logIn();

        assertThat(post("/console", cookie, sameOrigin()).statusCode()).isEqualTo(405);
        assertThat(get("/console/other", cookie).statusCode()).isEqualTo(404);
    }
```

In `MainTest`, add the tests:

```java
    @Test
    void aLogEventGoesToTheConsoleAndWakesTheBoard() throws Exception {
        Main.SharedState shared = Main.SharedState.create(configuration(Optional.empty()));
        long versionBefore = shared.board().snapshot().version();

        shared.events().writeBlock(12, "No build");

        assertThat(shared.consoleLines().snapshot()).hasSize(1);
        assertThat(shared.board().snapshot().version()).isGreaterThan(versionBefore);
    }

    @Test
    void theConsoleShowsTheLogEventsOfTheEarlierRun() throws Exception {
        FactoryConfiguration configuration = configuration(Optional.empty());
        Files.createDirectories(configuration.workDirectory());
        Main.SharedState.create(configuration).events().writeBlock(12, "No build");

        assertThat(Main.SharedState.create(configuration).consoleLines().snapshot()).hasSize(1);
    }
```

If `MainTest` does not import `java.nio.file.Files`, add the import.

- [ ] **Step 2: Run the tests**

Run: `./mvnw -q test -Dtest='WebServerTest,MainTest'`
Expected: a compilation error at `new WebServer(` and at `consoleLines()`.

- [ ] **Step 3: Write the handler**

```java
package com.meterian.factory.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves the lines of the console at /console. page.js reads them only when the console is open. */
final class ConsoleHandler implements HttpHandler {

    private static final String CONSOLE_PATH = "/console";

    private final PageLogin login;
    private final ConsoleRenderer renderer;

    ConsoleHandler(PageLogin login, ConsoleRenderer renderer) {
        this.login = login;
        this.renderer = renderer;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!CONSOLE_PATH.equals(exchange.getRequestURI().getPath())) {
                HttpAnswers.sendStatus(exchange, 404);
            } else if (!"GET".equals(exchange.getRequestMethod())) {
                HttpAnswers.sendMethodNotAllowed(exchange, "GET");
            } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
                HttpAnswers.sendStatus(exchange, 401);
            } else {
                HttpAnswers.sendHtml(exchange, 200, renderer.render());
            }
        }
    }
}
```

- [ ] **Step 4: Connect the handler and the lines**

In `WebServer`:

```java
    private final HttpHandler consoleHandler;

    public WebServer(WebSettings settings, PageLogin login, PageModelSource models, BoardPage page,
            BoardState board, PageActions actions, ConsoleRenderer console) {
        // Keep the existing assignments, and add this line at the end:
        this.consoleHandler = new ConsoleHandler(login, console);
    }
```

In `WebServer.start`, after the line of `/events`:

```java
        addContext("/console", consoleHandler);
```

In `Main`, add the component `ConsoleLines consoleLines` at the end of the record `SharedState`:

```java
    record SharedState(BoardState board, ContextTracker contexts, PageRequests pageRequests, UsageTracker usage,
                       PhaseGuard guard, FactorySwitch factorySwitch, LostIssues lostIssues, WorkerEvents events,
                       ConsoleLines consoleLines) {
```

Replace the body of the second `create`:

```java
            UsageTracker usage = new UsageTracker(configuration.limits().usageThreshold(), Clock.systemUTC());
            BoardState board = new BoardState(Clock.systemUTC());
            EventsFile eventsFile = EventsFile.inWorkFolder(configuration.workDirectory());
            ConsoleLines consoleLines = ConsoleLines.readFrom(eventsFile.file());
            EventLines destinations = new EventLinesFanOut(List.of(eventsFile, consoleLines,
                    line -> board.recordRequestChange()));
            WorkerEvents events = new WorkerEvents(destinations, Clock.systemUTC());
            PhaseGuard guard = createGuard(provider, usage, new CostEvents(eventsFile.file(), events));
            return new SharedState(board, new ContextTracker(),
                    new PageRequests(Clock.systemUTC()), usage, guard,
                    new FactorySwitch(configuration.workDirectory()), new LostIssues(), events, consoleLines);
```

Import `ConsoleLines`, `EventLines`, and `EventLinesFanOut` of `com.meterian.factory.events`, and `ConsoleRenderer` of
`com.meterian.factory.web`. In `createWebServer`, give the renderer as the last argument of `new WebServer(`:

```java
                new PageActions(labels, shared.pageRequests(), liveSessions, liveModeAvailable, shared.board(),
                        shared.factorySwitch(), earlyPollRequest, definitions),
                new ConsoleRenderer(shared.consoleLines(), ZoneId.systemDefault(), Clock.systemUTC())));
```

In `BoardSelfCheck`, the native program must also serve the console. Rename `RESOURCE_PATHS` to `OTHER_PATHS`:

```java
    private static final List<String> OTHER_PATHS = List.of("/console", "/page.css", "/page.js", "/live.js");
```

- [ ] **Step 5: Run the tests**

Run: `./mvnw -q test -Dtest='WebServerTest,MainTest,SelfCheckTest'`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add src && git commit -m "Serve the log events of the factory at /console"
```

---

### Task 5: The button and the panel in the HTML

**Files:** Modify `M/web/BoardPage.java`. Test: `T/web/BoardPageTest.java`.

- [ ] **Step 1: Write the failing test**

```java
    @Test
    void theBoardHasTheConsoleButtonAndAnEmptyPanel() {
        String html = page.renderBoard(model(List.of()));

        assertThat(html).contains("<button type=\"button\" id=\"console-button\" class=\"console-button\" "
                        + "aria-expanded=\"false\" aria-controls=\"console\">Console</button>"
                        + "<div class=\"factory-state")
                .contains("<div class=\"workspace\"><main class=\"columns\">")
                .contains("<div id=\"console-content\" class=\"console-content\"></div></aside></div>")
                .contains("data-keep");
    }
```

- [ ] **Step 2: Run the test**

Run: `./mvnw -q test -Dtest=BoardPageTest`
Expected: FAIL in the new test.

- [ ] **Step 3: Write the HTML**

In `BoardPage`, add the two constants:

```java
    /** page.js shows the button and opens the panel. The stylesheet hides both without the script. */
    private static final String CONSOLE_BUTTON = "<button type=\"button\" id=\"console-button\" "
            + "class=\"console-button\" aria-expanded=\"false\" aria-controls=\"console\">Console</button>";
    /** An update of the board does not change an element with data-keep, so the lines stay. */
    private static final String CONSOLE_PANEL = "<aside id=\"console\" class=\"console\" aria-label=\"Console\" "
            + "data-keep><div class=\"console-head\"><h2>Console</h2><button type=\"button\" id=\"console-close\" "
            + "class=\"console-close\" aria-label=\"Close the console\">×</button></div>"
            + "<div id=\"console-content\" class=\"console-content\"></div></aside>";
```

In `renderBoard`:

```java
        html.append("<div class=\"workspace\"><main class=\"columns\">");
        for (String column : findColumnsToShow(model)) {
            appendColumn(html, column, model);
        }
        html.append("</main>").append(CONSOLE_PANEL).append("</div>");
```

In `appendHeader`, between `appendHealth` and `appendFactoryState`:

```java
        html.append(CONSOLE_BUTTON);
```

- [ ] **Step 4: Run the test**

Run: `./mvnw -q test -Dtest='BoardPageTest,WebServerTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src && git commit -m "Add the button and the panel of the console to the board"
```

---

### Task 6: The script

**Files:** Modify `src/main/resources/web/page.js`, `src/test/javascript/fake-dom.js`,
`src/test/javascript/page.test.js`.

- [ ] **Step 1: Prepare the fake DOM**

In `fake-dom.js`, replace the start of `getBoundingClientRect` and add the two heights in `FakeElement`:

```js
    // Each child of a scroll list has the height CARD_HEIGHT. Every other element starts at the top.
    getBoundingClientRect() {
        const parent = this.parentNode;
        if (parent === null || !parent.classList || !isScrollList(parent)) {
            return { top: 0, bottom: LIST_HEIGHT };
        }
        const top = parent.getBoundingClientRect().top + parent.children.indexOf(this) * CARD_HEIGHT
                - parent.scrollTop;
        return { top, bottom: top + CARD_HEIGHT };
    }

    get scrollHeight() {
        return this.children.length * CARD_HEIGHT;
    }

    get clientHeight() {
        return LIST_HEIGHT;
    }
```

Add the function below the class `FakeElement`, and export `LIST_HEIGHT`:

```js
function isScrollList(element) {
    return element.classList.contains("cards") || element.classList.contains("console-lines");
}
```

```js
module.exports = { FakeDocument, ELEMENT_NODE, TEXT_NODE, CARD_HEIGHT, LIST_HEIGHT };
```

- [ ] **Step 2: Prepare the page of the tests**

In `page.test.js`, import `LIST_HEIGHT` too. Replace `openPage` with this version. The second parameter is the
session storage of the tab:

```js
/** Loads page.js in a page that shows the board, with a fake fetch, event stream, and session storage. */
function openPage(boardHtml, storedValues) {
    const document = new FakeDocument();
    const board = document.createElement("div");
    board.setAttribute("id", "board");
    board.innerHTML = boardHtml;
    document.body.appendChild(board);
    const page = { document, board, serverHtml: boardHtml, consoleHtml: renderConsoleLines([]), eventSources: [],
        requests: [], storedValues: storedValues || new Map() };
    class FakeEventSource {
        constructor() {
            this.listeners = {};
            this.readyState = 1;
            page.eventSources.push(this);
        }

        addEventListener(type, listener) {
            this.listeners[type] = listener;
        }
    }
    FakeEventSource.CLOSED = 2;
    const fetch = (address) => {
        page.requests.push(address);
        return Promise.resolve({
            status: 200,
            ok: true,
            text: () => Promise.resolve(address === "/console" ? page.consoleHtml : page.serverHtml),
        });
    };
    const window = {
        addEventListener() {},
        setTimeout() {},
        confirm: () => true,
        location: { reload() {} },
        sessionStorage: {
            getItem: (name) => page.storedValues.has(name) ? page.storedValues.get(name) : null,
            setItem: (name, value) => page.storedValues.set(name, value),
            removeItem: (name) => page.storedValues.delete(name),
        },
    };
    const context = vm.createContext({ document, window, fetch, EventSource: FakeEventSource,
        Node: { ELEMENT_NODE, TEXT_NODE } });
    vm.runInContext(fs.readFileSync(PAGE_SCRIPT, "utf8"), context);
    return page;
}

function renderConsoleLines(numbers) {
    if (numbers.length === 0) {
        return "<p class=\"empty\">No events yet</p>";
    }
    return "<ol class=\"console-lines\">" + numbers.map((number) => "<li class=\"console-line\" data-key=\"" + number
            + "\">Line " + number + "</li>").join("") + "</ol>";
}

const BOARD_WITH_CONSOLE = "<header class=\"topbar\"><button type=\"button\" id=\"console-button\" "
        + "aria-expanded=\"false\">Console</button></header><div class=\"workspace\"><main class=\"columns\"></main>"
        + "<aside id=\"console\" data-keep=\"\"><button type=\"button\" id=\"console-close\">x</button>"
        + "<div id=\"console-content\"></div></aside></div>";

function waitForAnswers() {
    return new Promise((resolve) => setImmediate(resolve));
}

async function click(page, id) {
    page.document.dispatch("click", page.document.getElementById(id));
    await waitForAnswers();
}

async function openPageWithOpenConsole(numbers) {
    const page = openPage(BOARD_WITH_CONSOLE);
    page.consoleHtml = renderConsoleLines(numbers);
    await click(page, "console-button");
    return page;
}

async function sendConsoleLines(page, numbers) {
    page.consoleHtml = renderConsoleLines(numbers);
    await sendBoardEvent(page, BOARD_WITH_CONSOLE);
}

function isConsoleOpen(page) {
    return page.document.body.classList.contains("console-open");
}

function findConsoleList(page) {
    return page.board.querySelector("ol.console-lines");
}
```

- [ ] **Step 3: Write the failing tests**

Add before the function `serialize`:

```js
test("the console is closed at first, and the page does not read its lines", async () => {
    const page = openPage(BOARD_WITH_CONSOLE);

    await sendBoardEvent(page, BOARD_WITH_CONSOLE);

    assert.ok(!isConsoleOpen(page));
    assert.deepStrictEqual(page.requests, ["/board"]);
});

test("the button opens the console with its lines, and closes it", async () => {
    const page = await openPageWithOpenConsole([1, 2]);
    const button = page.document.getElementById("console-button");

    assert.ok(isConsoleOpen(page));
    assert.strictEqual(button.getAttribute("aria-expanded"), "true");
    assert.match(findConsoleList(page).textContent, /Line 1Line 2/);

    await click(page, "console-button");

    assert.ok(!isConsoleOpen(page));
    assert.strictEqual(button.getAttribute("aria-expanded"), "false");
});

test("the button in the panel closes the console and gives the focus back", async () => {
    const page = await openPageWithOpenConsole([1]);

    await click(page, "console-close");

    assert.ok(!isConsoleOpen(page));
    assertSameNode(page.document.activeElement, page.document.getElementById("console-button"), "The focus");
});

test("a reload of the tab keeps the console open, and a new tab does not", async () => {
    const page = await openPageWithOpenConsole([1]);

    assert.ok(isConsoleOpen(openPage(BOARD_WITH_CONSOLE, page.storedValues)));
    assert.ok(!isConsoleOpen(openPage(BOARD_WITH_CONSOLE)));

    await click(page, "console-button");

    assert.ok(!isConsoleOpen(openPage(BOARD_WITH_CONSOLE, page.storedValues)));
});

test("an update of the board keeps the console open and its lines", async () => {
    const page = await openPageWithOpenConsole([1, 2]);
    const list = findConsoleList(page);

    await sendConsoleLines(page, [1, 2, 3]);

    assert.ok(isConsoleOpen(page));
    assert.strictEqual(page.document.getElementById("console-button").getAttribute("aria-expanded"), "true");
    assertSameNode(findConsoleList(page), list, "The list");
    assert.strictEqual(list.children.length, 3);
});

test("the console follows the new lines when its end is in view", async () => {
    const page = await openPageWithOpenConsole([1, 2, 3, 4, 5]);
    const list = findConsoleList(page);
    list.scrollTop = 5 * CARD_HEIGHT - LIST_HEIGHT;

    await sendConsoleLines(page, [1, 2, 3, 4, 5, 6]);

    assert.strictEqual(list.scrollTop, 6 * CARD_HEIGHT);
});

test("the console does not move when the user reads the older lines", async () => {
    const page = await openPageWithOpenConsole([1, 2, 3, 4, 5, 6]);
    const list = findConsoleList(page);
    list.scrollTop = 150;

    await sendConsoleLines(page, [2, 3, 4, 5, 6, 7]);

    assert.strictEqual(list.scrollTop, 150 - CARD_HEIGHT);
});
```

- [ ] **Step 4: Run the tests**

Run: `node --test src/test/javascript/page.test.js`
Expected: the new tests FAIL, and the earlier tests PASS.

- [ ] **Step 5: Write the script**

In `page.js`, add the constants below `RECONNECT_DELAY_MILLISECONDS`:

```js
    var CONSOLE_OPEN_KEY = "console-open";
    var CONSOLE_OPEN_CLASS = "console-open";
    var END_TOLERANCE_PIXELS = 20;
```

Replace `updateBoard`:

```js
    // Only the nodes that differ from the server HTML change, so the other nodes keep their scroll and focus.
    function updateBoard(html) {
        var board = document.getElementById("board");
        var cardsInView = findItemsInView(board, ".cards");
        updateChildren(board, parseHtml(html));
        cardsInView.forEach(keepItemInView);
        showConsoleStateOnButton();
    }
```

At the start of `updateNode`, after the block for a node that is not an element:

```js
        // The panel of the console has its own content, which the board of the server does not have.
        if (current.hasAttribute("data-keep")) {
            return;
        }
```

Replace `findCardsInView` and `keepCardInView`, because the console uses them too:

```js
    // For each list that the user scrolled, the items in view in order, with their distance to the top.
    function findItemsInView(parent, listSelector) {
        return Array.from(parent.querySelectorAll(listSelector)).filter(function (list) {
            return list.scrollTop > 0;
        }).map(function (list) {
            var listBox = list.getBoundingClientRect();
            var items = Array.from(list.children).filter(function (child) {
                var childBox = child.getBoundingClientRect();
                return childBox.bottom > listBox.top && childBox.top < listBox.bottom;
            }).map(function (child) {
                return { item: child, distance: child.getBoundingClientRect().top - listBox.top };
            });
            return { list: list, items: items };
        });
    }

    // The first item in view that is still in the list keeps its distance to the top, also when others go.
    function keepItemInView(listInView) {
        var itemInView = listInView.items.find(function (candidate) {
            return candidate.item.parentNode === listInView.list;
        });
        if (!listInView.list.isConnected || itemInView === undefined) {
            return;
        }
        var distance = itemInView.item.getBoundingClientRect().top - listInView.list.getBoundingClientRect().top;
        listInView.list.scrollTop += distance - itemInView.distance;
    }
```

Replace `refreshBoard` with these functions:

```js
    // A 401 reloads the page, so that the browser shows the login.
    function readHtml(address, showHtml) {
        fetch(address, { credentials: "same-origin", cache: "no-store" })
            .then(function (response) {
                if (response.status === 401) {
                    window.location.reload();
                    return null;
                }
                return response.ok ? response.text() : null;
            })
            .then(function (html) {
                if (html !== null) {
                    showHtml(html);
                }
            })
            .catch(function () {
                return null;
            });
    }

    function refreshPage() {
        readHtml("/board", updateBoard);
        if (isConsoleOpen()) {
            readHtml("/console", updateConsole);
        }
    }

    function isConsoleOpen() {
        return document.body.classList.contains(CONSOLE_OPEN_CLASS);
    }

    // The session storage belongs to one tab, so a new tab starts with the console closed.
    function openConsole() {
        document.body.classList.add(CONSOLE_OPEN_CLASS);
        window.sessionStorage.setItem(CONSOLE_OPEN_KEY, "true");
        showConsoleStateOnButton();
        readHtml("/console", function (html) {
            updateConsole(html);
            scrollConsoleToEnd();
        });
    }

    function closeConsole() {
        document.body.classList.remove(CONSOLE_OPEN_CLASS);
        window.sessionStorage.removeItem(CONSOLE_OPEN_KEY);
        showConsoleStateOnButton();
        document.getElementById("console-button").focus();
    }

    // The server does not know the open state, so each update of the board resets the attribute.
    function showConsoleStateOnButton() {
        var button = document.getElementById("console-button");
        var expanded = String(isConsoleOpen());
        if (button !== null && button.getAttribute("aria-expanded") !== expanded) {
            button.setAttribute("aria-expanded", expanded);
        }
    }

    function updateConsole(html) {
        var content = document.getElementById("console-content");
        var followsEnd = isConsoleEndInView();
        var linesInView = findItemsInView(content, ".console-lines");
        updateChildren(content, parseHtml(html));
        if (followsEnd) {
            scrollConsoleToEnd();
        } else {
            linesInView.forEach(keepItemInView);
        }
    }

    function findConsoleList() {
        return document.getElementById("console-content").querySelector(".console-lines");
    }

    function isConsoleEndInView() {
        var list = findConsoleList();
        return list === null || list.scrollHeight - list.scrollTop - list.clientHeight < END_TOLERANCE_PIXELS;
    }

    function scrollConsoleToEnd() {
        var list = findConsoleList();
        if (list !== null) {
            list.scrollTop = list.scrollHeight;
        }
    }

    // The board changes its content, so the listener is on the document.
    function handleConsoleClick(event) {
        var id = event.target.getAttribute("id");
        if (id === "console-close" || (id === "console-button" && isConsoleOpen())) {
            closeConsole();
        } else if (id === "console-button") {
            openConsole();
        }
    }

    function restoreConsole() {
        if (window.sessionStorage.getItem(CONSOLE_OPEN_KEY) === "true") {
            openConsole();
        }
    }
```

Change each other call of `refreshBoard` to `refreshPage`, and rename `refreshBoardFromHistory` to
`refreshPageFromHistory`. At the end of the file:

```js
    document.addEventListener("submit", confirmAction);
    document.addEventListener("submit", showBusyButton);
    document.addEventListener("click", handleConsoleClick);
    window.addEventListener("pageshow", refreshPageFromHistory);
    document.body.classList.add("with-script");
    openEvents();
    restoreConsole();
```

- [ ] **Step 6: Run the tests**

Run: `node --test src/test/javascript/page.test.js`
Expected: all the tests PASS.

- [ ] **Step 7: Commit**

```bash
git add src && git commit -m "Open, close, and update the console in the page script"
```

---

### Task 7: The layout and the colors

**Files:** Modify `src/main/resources/web/page.css`.

- [ ] **Step 1: Write the styles**

Add above the rule `.columns`:

```css
.workspace {
    display: flex;
    flex: 1;
    min-height: 0;
}
```

Add `min-width: 0;` to the rule `.columns`, so that the columns scroll next to the console. Add this block above the
comment "On a phone, the columns go one under the other":

```css
/* The console. The class with-script shows the button, because the button needs page.js. */

.console-button {
    display: none;
    margin-left: auto;
    padding: 0.45rem 0.8rem;
    color: var(--text);
    border: 1px solid var(--border-strong);
    border-radius: 8px;
    background: var(--surface-raised);
}

.with-script .console-button {
    display: block;
}

.with-script .factory-state {
    margin-left: 0;
}

.console-open .console-button {
    border-color: var(--blue);
}

.console {
    display: none;
    flex: 0 0 25rem;
    flex-direction: column;
    min-height: 0;
    border-left: 1px solid var(--border);
    background: var(--surface);
}

.console-open .console {
    display: flex;
}

.console-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 0.7rem 0.8rem;
    border-bottom: 1px solid var(--border);
}

.console-head h2 {
    margin: 0;
    font-size: 0.85rem;
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.05em;
}

.console-close {
    padding: 0 0.5rem;
    font-size: 1.2rem;
    line-height: 1.2;
    color: var(--text-muted);
    border: 0;
    background: none;
}

.console-content {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-height: 0;
}

.console-lines {
    flex: 1;
    min-height: 0;
    margin: 0;
    padding: 0.7rem;
    overflow-y: auto;
    /* page.js keeps the lines in view after an update, so the browser must not move the scroll position also. */
    overflow-anchor: none;
    list-style: none;
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    font-size: 0.8rem;
}

.console-line {
    margin-bottom: 0.5rem;
    padding-left: 0.6rem;
    border-left: 3px solid var(--column-color, var(--grey));
}

.console-problem {
    --column-color: var(--red);
}

.console-attention {
    --column-color: var(--yellow);
}

.console-success {
    --column-color: var(--green);
}

.console-time {
    color: var(--text-muted);
}

.console-issue {
    font-weight: 600;
}

.console-text {
    display: block;
    overflow-wrap: anywhere;
}
```

In the block `@media (max-width: 800px)`, add:

```css
    .console {
        position: fixed;
        z-index: 1;
        inset: 0;
    }
```

- [ ] **Step 2: Look at the board in a browser**

Do not use the worker of the owner. Serve the board from a temporary test with the class `BoardSelfCheck` as the
model, or with a static page that uses the real `page.css` and the HTML of `BoardPage`. Check these points:

1. The console is closed at first, and the button is to the left of the state of the factory.
2. The open panel starts below the header, and the cards keep their height.
3. The columns scroll sideways next to the panel at a width of 1280px.
4. The panel covers the full screen at a width of 400px, and its button closes it.
5. A long reason of a block stays in the panel.

Delete the temporary files.

- [ ] **Step 3: Commit**

```bash
git add src && git commit -m "Show the console on the right of the board"
```

---

### Task 8: The documents and the full build

**Files:** Modify `docs/glossary.md`, `docs/web-page.md`, `docs/events.md`.

- [ ] **Step 1: Write the documents**

In `glossary.md`, after the row "coding agent":

```
| console | The panel on the right of the board that shows the newest log events. It is closed until you click **Console**. See [Web page](web-page.md#the-console). |
```

In `web-page.md`, above "## The buttons":

```
### The console

The button **Console** in the header opens the console on the right of the board. The console shows what the factory
does, one line for each [log event](events.md). For example, a line shows a move of an issue, the result of a build,
or the reason of a block. The newest line is at the end.

- The console is closed until you click the button. A reload of the page keeps it open. A new tab starts with the
  console closed.
- A move has the color of its new column. A block and an error are red. A question and a wait are yellow.
- When the end of the list is in view, the console follows the new lines. When you scroll up, it does not move.
- The console shows the 200 newest lines, also after a restart of the worker. The file `events.jsonl` has all the
  lines.
- The console does not show the cost of each session. With an API key, the header shows the cost of today.
- On a phone, the console covers the board.

The console only shows data, and it makes no GitHub request.
```

In `events.md`, after the paragraph that starts with "The file is for a program":

```
To see the newest log events as a person, open the console of the board. See [Web page](web-page.md#the-console).
```

- [ ] **Step 2: Run the full build**

Run: `./mvnw verify -DforkCount=6`
Expected: BUILD SUCCESS.

- [ ] **Step 3: Commit**

```bash
git add docs && git commit -m "Describe the console of the board"
```
