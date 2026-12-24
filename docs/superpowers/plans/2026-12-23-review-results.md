# The review results on the board: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A click on a review name of a card opens a page with the verdict, the findings, and the review notes.

**Architecture:** `ReviewRound` adds each review result to a file of the issue in the work folder, before it publishes
the verdict. The new address `/reviews/<issue number>` reads this file and writes the HTML. The worker makes no
decision from the file.

**Tech Stack:** Java 21, Maven, JUnit 5, AssertJ, Jackson, the HTTP server of the JDK. No JavaScript.

**Spec:** `docs/superpowers/specs/2026-12-23-review-results-design.md`

## Rules for all the tasks

- Work in `.worktree/review-results`, on the branch `feature/review-results`.
- Write all the text in Simplified Technical English. Use full names in the code, not `ctx` or `repo`.
- Run the full tests with `-DforkCount=6`. When a test fails only with 6 processes, run its class alone first.
- End each commit message with the attribution line of the session.
- A `diff` block shows the change of a file that exists.

The code of this plan passed the full build and the command `self-check` in a temporary copy of `main`.

## Files

`M` is `src/main/java/com/meterian/factory`. `T` is `src/test/java/com/meterian/factory`.

| File | Responsibility |
|---|---|
| `M/reviews/RecordedReview.java` (new) | The result of one review that ended. |
| `M/reviews/RecordedReviewJson.java` (new) | One JSON line of the file. |
| `M/reviews/ReviewResultsStore.java` (new) | Adds and reads the lines of an issue. |
| `M/workflow/ReviewRound.java`, `M/workflow/VersionServices.java` | Record each result. |
| `M/web/ReviewResultsPage.java` (new) | The HTML of the page. |
| `M/web/ReviewResultsHandler.java` (new) | `GET /reviews/<issue number>`. |
| `M/web/WebServer.java`, `M/Main.java`, `M/BoardSelfCheck.java` | The connections. |
| `M/web/CardRenderer.java`, `web/page.css` | The links of the card, and the styles. |

---

### Task 1: The file of the review results

**Files:** Create the three classes of `M/reviews`. Test: `T/reviews/ReviewResultsStoreTest.java`.

- [ ] **Step 1: Write the failing test**

```java
package com.meterian.factory.reviews;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.prompt.Finding;
import com.meterian.factory.state.Verdict;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReviewResultsStoreTest {

    private static final Instant FIRST_ROUND = Instant.parse("2026-12-23T12:00:52Z");
    private static final Instant SECOND_ROUND = Instant.parse("2026-12-23T12:23:56Z");

    @TempDir
    Path workDirectory;

    private ReviewResultsStore store;

    @BeforeEach
    void createStore() {
        store = new ReviewResultsStore(workDirectory);
    }

    private static RecordedReview rejectedReview(Instant roundStart) {
        return new RecordedReview(roundStart.plusSeconds(60), roundStart, "security", Verdict.REJECT, "eb74eac0",
                List.of(new Finding("Missing input check", "Line one.\nLine two: \"è\".")),
                List.of(new Finding("A note", "A detail.")));
    }

    private Path fileOf(int issueNumber) {
        return workDirectory.resolve("review-results").resolve("issue-" + issueNumber + ".jsonl");
    }

    @Test
    void readsTheResultsOfAllTheRoundsInTheirOrder() throws IOException {
        store.append(12, rejectedReview(FIRST_ROUND));
        store.append(12, rejectedReview(SECOND_ROUND));

        assertThat(new ReviewResultsStore(workDirectory).read(12))
                .containsExactly(rejectedReview(FIRST_ROUND), rejectedReview(SECOND_ROUND));
        assertThat(Files.readAllLines(fileOf(12))).hasSize(2);
    }

    @Test
    void keepsTheResultsOfEachIssueApart() throws IOException {
        store.append(12, rejectedReview(FIRST_ROUND));

        assertThat(store.read(1)).isEmpty();
    }

    @Test
    void skipsTheLinesThatAreNotValid() throws IOException {
        store.append(12, rejectedReview(FIRST_ROUND));
        Files.writeString(fileOf(12), "\nnull\n[]\n{\"time\":\"yesterday\"}\n{\"time\":\"2026-12-2\n",
                StandardOpenOption.APPEND);
        store.append(12, rejectedReview(SECOND_ROUND));

        assertThat(store.read(12)).containsExactly(rejectedReview(FIRST_ROUND), rejectedReview(SECOND_ROUND));
    }

    @Test
    void readsAFileWithACutCharacter() throws IOException {
        store.append(12, rejectedReview(FIRST_ROUND));
        Files.write(fileOf(12), new byte[] {'{', '"', (byte) 0xC3}, StandardOpenOption.APPEND);

        assertThat(store.read(12)).containsExactly(rejectedReview(FIRST_ROUND));
    }

    @Test
    void aFailedWriteDoesNotStopTheCaller() throws IOException {
        Files.writeString(workDirectory.resolve("review-results"), "a file, not a folder");

        assertThatCode(() -> store.append(12, rejectedReview(FIRST_ROUND))).doesNotThrowAnyException();
    }

    @Test
    void aFailedReadGivesAnException() throws IOException {
        Files.createDirectories(fileOf(12));

        assertThatThrownBy(() -> store.read(12)).isInstanceOf(IOException.class);
    }
}
```

- [ ] **Step 2: Run the test**

Run: `./mvnw -q test -Dtest=ReviewResultsStoreTest`
Expected: a compilation error, because `ReviewResultsStore` does not exist.

- [ ] **Step 3: Write the three classes**

`RecordedReview.java`:

```java
package com.meterian.factory.reviews;

import com.meterian.factory.prompt.Finding;
import com.meterian.factory.state.Verdict;
import java.time.Instant;
import java.util.List;

/**
 * The result of one review that ended.
 *
 * @param time       the end of the review
 * @param roundStart the start of the review round; the reviews of one round have the same value
 * @param verdict    the verdict of the worker, for example a reject for a result for another tree
 * @param treeHash   the tree that the round checks
 * @param findings   the findings of the agent, and the reason that the worker adds to a reject
 * @param notes      the review notes of the agent
 */
public record RecordedReview(Instant time, Instant roundStart, String reviewName, Verdict verdict, String treeHash,
                             List<Finding> findings, List<Finding> notes) {

    public RecordedReview {
        findings = List.copyOf(findings);
        notes = List.copyOf(notes);
    }
}
```

`RecordedReviewJson.java`:

```java
package com.meterian.factory.reviews;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.meterian.factory.prompt.Finding;
import com.meterian.factory.state.Verdict;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Changes a review result to one JSON line, and back. It uses no reflection, so the native program needs no entry. */
final class RecordedReviewJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private RecordedReviewJson() {
    }

    static String write(RecordedReview review) {
        ObjectNode line = MAPPER.createObjectNode();
        line.put("time", review.time().toString());
        line.put("round", review.roundStart().toString());
        line.put("review", review.reviewName());
        line.put("verdict", review.verdict().name().toLowerCase(Locale.ROOT));
        line.put("tree", review.treeHash());
        appendFindings(line.putArray("findings"), review.findings());
        appendFindings(line.putArray("notes"), review.notes());
        return line.toString();
    }

    /** Empty when the line is not complete or not valid. */
    static Optional<RecordedReview> read(String line) {
        try {
            JsonNode node = MAPPER.readTree(line);
            return Optional.of(new RecordedReview(
                    Instant.parse(node.path("time").asText()),
                    Instant.parse(node.path("round").asText()),
                    node.path("review").asText(),
                    Verdict.valueOf(node.path("verdict").asText().toUpperCase(Locale.ROOT)),
                    node.path("tree").asText(),
                    readFindings(node.path("findings")),
                    readFindings(node.path("notes"))));
        } catch (JsonProcessingException | DateTimeException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private static void appendFindings(ArrayNode array, List<Finding> findings) {
        findings.forEach(finding -> array.addObject()
                .put("title", finding.title())
                .put("detail", finding.detail()));
    }

    private static List<Finding> readFindings(JsonNode array) {
        List<Finding> findings = new ArrayList<>();
        array.forEach(node -> findings.add(new Finding(node.path("title").asText(), node.path("detail").asText())));
        return findings;
    }
}
```

`ReviewResultsStore.java`:

```java
package com.meterian.factory.reviews;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Optional;

/**
 * Keeps the review results of each issue in the work folder, one file for each issue and one line for each review.
 * Only the owner reads them: the worker makes no decision from these files, and it does not delete them.
 */
public final class ReviewResultsStore {

    static final String FOLDER_NAME = "review-results";
    private static final System.Logger LOGGER = System.getLogger(ReviewResultsStore.class.getName());

    private final Path folder;

    public ReviewResultsStore(Path workDirectory) {
        this.folder = workDirectory.resolve(FOLDER_NAME);
    }

    /** A failure to write gives a warning, and the review round continues. */
    public void append(int issueNumber, RecordedReview review) {
        Path file = resolveFileOf(issueNumber);
        try {
            Files.createDirectories(folder);
            Files.writeString(file, RecordedReviewJson.write(review) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The review result is not in " + file + ": " + exception);
        }
    }

    /** The results in the order of their ends. A line that is not valid does not count. */
    public List<RecordedReview> read(int issueNumber) throws IOException {
        Path file = resolveFileOf(issueNumber);
        if (Files.notExists(file)) {
            return List.of();
        }
        // This constructor accepts a character that a crash cut, and Files.readString does not.
        String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        return content.lines().map(RecordedReviewJson::read).flatMap(Optional::stream).toList();
    }

    private Path resolveFileOf(int issueNumber) {
        return folder.resolve("issue-" + issueNumber + ".jsonl");
    }
}
```

- [ ] **Step 4: Run the test**

Run: `./mvnw -q test -Dtest=ReviewResultsStoreTest`
Expected: PASS. The test of the failed write gives one warning in the log.

- [ ] **Step 5: Commit**

```bash
git add src && git commit -m "Keep the review results of each issue in a file"
```

---

### Task 2: The review round records each result

**Files:** Change `M/workflow/ReviewRound.java` and `M/workflow/VersionServices.java`. Test:
`T/workflow/IssueWorkflowTest.java`.

The findings for the agent keep their prefix "The review <name>: ". The recorded findings have no prefix, because the
page shows the name of the review.

- [ ] **Step 1: Write the failing tests**

```diff
diff --git a/src/test/java/com/meterian/factory/workflow/IssueWorkflowTest.java b/src/test/java/com/meterian/factory/workflow/IssueWorkflowTest.java
index 9dff16f..068b946 100644
--- a/src/test/java/com/meterian/factory/workflow/IssueWorkflowTest.java
+++ b/src/test/java/com/meterian/factory/workflow/IssueWorkflowTest.java
@@ -39,8 +39,11 @@ import com.meterian.factory.definition.FactoryDefinition;
 import com.meterian.factory.ownership.LostIssues;
 import com.meterian.factory.ownership.OwnershipGuard;
 import com.meterian.factory.ownership.OwnershipLostException;
+import com.meterian.factory.prompt.Finding;
 import com.meterian.factory.prompt.PromptLibrary;
 import com.meterian.factory.prompt.PromptTexts;
+import com.meterian.factory.reviews.RecordedReview;
+import com.meterian.factory.reviews.ReviewResultsStore;
 import com.meterian.factory.state.CheckRunWait;
 import com.meterian.factory.state.HandOver;
 import com.meterian.factory.state.ActionType;
@@ -3522,4 +3525,69 @@ class IssueWorkflowTest {
         assertThat(record.notes()).contains("This machine has no worktree of the issue, and GitHub has no branch "
                 + "factory/issue-7. Add the label factory:start-again.");
     }
+
+    private List<RecordedReview> readReviewResults() throws IOException {
+        return new ReviewResultsStore(temporaryDirectory.resolve("work")).read(ISSUE);
+    }
+
+    @Test
+    void keepsTheReviewResultsOfAllTheRoundsAfterTheFinish() throws Exception {
+        agent.thenChangeFile().thenApproveReviewWithNote("A note", "A detail.").thenRejectReview("Bad style")
+                .then(request -> {
+                    writeFile("work.txt", "fixed\n").perform(request);
+                    clock.advance(Duration.ofMinutes(5));
+                })
+                .thenApproveAllReviews(2).thenAssessRisk("low", true);
+        DefinitionLookup definitions = DefinitionLookup.builtInOnly(loadBuiltInWithSecurityAndStyleReviews());
+
+        IssueRecord record = advanceUntilWaiting(createWorkflow("true", definitions), queuedRecord());
+
+        assertThat(record.state()).isEqualTo("done");
+        List<RecordedReview> results = readReviewResults();
+        Instant roundStart = Instant.parse("2026-11-28T10:00:00Z");
+        assertThat(results).extracting(RecordedReview::reviewName)
+                .containsExactly("security", "style", "security", "style");
+        assertThat(results).extracting(RecordedReview::verdict)
+                .containsExactly(Verdict.APPROVE, Verdict.REJECT, Verdict.APPROVE, Verdict.APPROVE);
+        assertThat(results.get(0).notes()).containsExactly(new Finding("A note", "A detail."));
+        assertThat(results.get(1).findings()).containsExactly(new Finding("Bad style", "Fix it."));
+        assertThat(results).extracting(RecordedReview::roundStart)
+                .containsExactly(roundStart, roundStart, roundStart.plus(Duration.ofMinutes(5)), roundStart.plus(Duration.ofMinutes(5)));
+    }
+
+    @Test
+    void keepsTheReasonOfTheWorkerForAResultForAnotherTree() throws Exception {
+        agent.thenChangeFile().thenApproveReviewOfTreeWithNote("0000", "A note", "A detail.")
+                .thenApproveReview();
+        DefinitionLookup definitions = DefinitionLookup.builtInOnly(loadBuiltInWithSecurityAndStyleReviews());
+        IssueWorkflow workflow = createWorkflow("true", definitions);
+
+        workflow.advance(advanceUntilState(workflow, queuedRecord(), "review"));
+
+        RecordedReview result = readReviewResults().getFirst();
+        assertThat(result.verdict()).isEqualTo(Verdict.REJECT);
+        assertThat(result.findings()).extracting(Finding::title).containsExactly("the result is for another tree");
+        assertThat(result.notes()).containsExactly(new Finding("A note", "A detail."));
+    }
+
+    @Test
+    void aStoppedRoundKeepsTheResultsOfTheFinishedReviews() throws Exception {
+        agent.thenChangeFile().thenApproveReview().thenApproveReview().thatIsStopped();
+        DefinitionLookup definitions = DefinitionLookup.builtInOnly(loadBuiltInWithSecurityAndStyleReviews());
+        IssueWorkflow workflow = createWorkflow("true", definitions);
+
+        workflow.advance(advanceUntilState(workflow, queuedRecord(), "review"));
+
+        assertThat(readReviewResults()).extracting(RecordedReview::reviewName).containsExactly("security");
+    }
+
+    @Test
+    void aFailedWriteOfAReviewResultDoesNotStopTheRound() throws Exception {
+        agent.thenChangeFile().thenApproveAllReviews();
+        IssueWorkflow workflow = createWorkflow("true");
+        IssueRecord beforeReview = advanceUntilState(workflow, queuedRecord(), "review");
+        Files.writeString(temporaryDirectory.resolve("work").resolve("review-results"), "a file, not a folder");
+
+        assertThat(workflow.advance(beforeReview).state()).isEqualTo("risk");
+    }
 }
```

- [ ] **Step 2: Run the tests**

Run: `./mvnw -q test -Dtest=IssueWorkflowTest`
Expected: three new tests fail, because the file has no results. `aFailedWriteOfAReviewResultDoesNotStopTheRound`
already passes, because nothing writes the file yet. It protects the next step.

- [ ] **Step 3: Record the results**

```diff
diff --git a/src/main/java/com/meterian/factory/workflow/ReviewRound.java b/src/main/java/com/meterian/factory/workflow/ReviewRound.java
index cc6679f..7e7fc54 100644
--- a/src/main/java/com/meterian/factory/workflow/ReviewRound.java
+++ b/src/main/java/com/meterian/factory/workflow/ReviewRound.java
@@ -11,9 +11,13 @@ import com.meterian.factory.prompt.PromptLibrary;
 import com.meterian.factory.prompt.ReviewResult;
 import com.meterian.factory.prompt.ReviewResultReader;
 import com.meterian.factory.prompt.ReviewScope;
+import com.meterian.factory.reviews.RecordedReview;
+import com.meterian.factory.reviews.ReviewResultsStore;
 import com.meterian.factory.state.IssueRecord;
 import com.meterian.factory.state.Verdict;
 import java.nio.file.Path;
+import java.time.Clock;
+import java.time.Instant;
 import java.util.ArrayList;
 import java.util.LinkedHashMap;
 import java.util.List;
@@ -23,7 +27,8 @@ import java.util.Map;
  * Runs the reviews of the definition on one tree, each in a new session. A result for another tree is a reject. The
  * record goes to GitHub at the start of the round and after each review except the last, so the card shows each
  * verdict at once. The workflow publishes the result of the action, and this result has the last verdict. A failed
- * write after a review does not stop the round, but a rate limit of GitHub does.
+ * write after a review does not stop the round, but a rate limit of GitHub does. Each result also goes to the
+ * review results of the issue, before its verdict goes to GitHub.
  */
 final class ReviewRound {
 
@@ -61,17 +66,22 @@ final class ReviewRound {
     private final StatusPublisher statusPublisher;
     private final PromptLibrary prompts;
     private final List<String> allowedTools;
+    private final ReviewResultsStore reviewResults;
+    private final Clock clock;
 
     ReviewRound(PhaseRunner phaseRunner, StatusPublisher statusPublisher, PromptLibrary prompts,
-                List<String> allowedTools) {
+                List<String> allowedTools, ReviewResultsStore reviewResults, Clock clock) {
         this.phaseRunner = phaseRunner;
         this.statusPublisher = statusPublisher;
         this.prompts = prompts;
         this.allowedTools = List.copyOf(allowedTools);
+        this.reviewResults = reviewResults;
+        this.clock = clock;
     }
 
     Outcome review(Issue issue, IssueRecord record, Path worktree, ReviewScope scope)
             throws AgentException, CredentialMismatchException {
+        Instant roundStart = clock.instant();
         IssueRecord reviewed = statusPublisher.publish(issue, record, record.withoutReviews());
         String treeHash = scope.tree();
         List<Finding> findings = new ArrayList<>();
@@ -91,14 +101,15 @@ final class ReviewRound {
             }
             ReviewResult result = ReviewResultReader.read(worktree, reviewName);
             Verdict verdict = judge(result, treeHash);
+            List<Finding> rejection = verdict == Verdict.REJECT ? describeRejection(result, treeHash) : List.of();
+            reviewResults.append(issue.number(), new RecordedReview(clock.instant(), roundStart, reviewName, verdict,
+                    treeHash, rejection, result.notes()));
             IssueRecord judged = reviewed.withReview(reviewName, verdict);
             reviewed = isLastReview(reviewNames, reviewName) ? judged : publishVerdict(issue, reviewed, judged);
             if (isForThisTree(result, treeHash)) {
                 result.notes().forEach(note -> notes.add(new ReviewNote(reviewName, note)));
             }
-            List<Finding> rejection = verdict == Verdict.REJECT ? describeRejection(reviewName, result, treeHash)
-                    : List.of();
-            findings.addAll(rejection);
+            rejection.forEach(finding -> findings.add(addReviewName(reviewName, finding)));
             findingCounts.put(reviewName, rejection.size());
         }
         return new Outcome(reviewed, findings, notes, reviewNames, findingCounts, false, false, false);
@@ -142,16 +153,19 @@ final class ReviewRound {
         return !result.treeHash().isEmpty() && result.treeHash().equals(treeHash);
     }
 
-    private static List<Finding> describeRejection(String reviewName, ReviewResult result, String treeHash) {
-        String prefix = "The review " + reviewName + ": ";
-        List<Finding> findings = new ArrayList<>();
-        result.findings().forEach(finding -> findings.add(new Finding(prefix + finding.title(), finding.detail())));
+    /** The agent gets the findings of all the reviews in one list, so each title tells its review. */
+    private static Finding addReviewName(String reviewName, Finding finding) {
+        return new Finding("The review " + reviewName + ": " + finding.title(), finding.detail());
+    }
+
+    private static List<Finding> describeRejection(ReviewResult result, String treeHash) {
+        List<Finding> findings = new ArrayList<>(result.findings());
         if (!result.treeHash().equals(treeHash)) {
-            findings.add(new Finding(prefix + "the result is for another tree",
+            findings.add(new Finding("the result is for another tree",
                     "The review must check the tree " + treeHash + "."));
         }
         if (findings.isEmpty()) {
-            findings.add(new Finding(prefix + "a reject with no finding", "The review gave no reason."));
+            findings.add(new Finding("a reject with no finding", "The review gave no reason."));
         }
         return findings;
     }
diff --git a/src/main/java/com/meterian/factory/workflow/VersionServices.java b/src/main/java/com/meterian/factory/workflow/VersionServices.java
index 3995495..4831f0d 100644
--- a/src/main/java/com/meterian/factory/workflow/VersionServices.java
+++ b/src/main/java/com/meterian/factory/workflow/VersionServices.java
@@ -7,6 +7,7 @@ import com.meterian.factory.merge.Merger;
 import com.meterian.factory.merge.ReviewedCommit;
 import com.meterian.factory.prompt.PromptLibrary;
 import com.meterian.factory.prompt.PromptTexts;
+import com.meterian.factory.reviews.ReviewResultsStore;
 import java.nio.file.Path;
 import java.util.List;
 
@@ -37,7 +38,8 @@ record VersionServices(PromptLibrary prompts, BuildSettings build, List<String>
                         services.ownershipGuard(), services.events()),
                 new ReviewedCommit(services.git(), clone, mergeTargetBranch),
                 new ReviewRound(services.phaseRunner(), services.statusPublisher(), prompts,
-                        definition.allowedTools()));
+                        definition.allowedTools(), new ReviewResultsStore(configuration.workDirectory()),
+                        services.clock()));
     }
 
     String mergeTargetReference() {
```

- [ ] **Step 4: Run the tests**

Run: `./mvnw -q test -Dtest=IssueWorkflowTest`
Expected: PASS. This class takes some minutes.

- [ ] **Step 5: Commit**

```bash
git add src && git commit -m "Record the result of each review when it ends"
```

---

### Task 3: The page, its address, and the links of the card

**Files:** Create `M/web/ReviewResultsPage.java` and `M/web/ReviewResultsHandler.java`. Change `M/web/WebServer.java`,
`M/web/CardRenderer.java`, `M/Main.java`, `M/BoardSelfCheck.java`, and `src/main/resources/web/page.css`. Test:
`T/web/ReviewResultsPageTest.java`, `T/web/WebServerTest.java`, `T/web/BoardPageTest.java`.

- [ ] **Step 1: Write the failing tests**

`ReviewResultsPageTest.java`:

```java
package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.prompt.Finding;
import com.meterian.factory.reviews.RecordedReview;
import com.meterian.factory.state.Verdict;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ReviewResultsPageTest {

    private static final Instant FIRST_ROUND = Instant.parse("2026-12-23T12:00:52Z");
    private static final Instant SECOND_ROUND = Instant.parse("2026-12-23T12:23:56Z");

    private final ReviewResultsPage page = new ReviewResultsPage("MeterianHQ/target", ZoneOffset.UTC);

    private static RecordedReview approval(Instant roundStart, String reviewName) {
        return new RecordedReview(roundStart, roundStart, reviewName, Verdict.APPROVE, "eb74eac0", List.of(),
                List.of());
    }

    @Test
    void showsTheVerdictTheFindingsAndTheReviewNotes() {
        RecordedReview review = new RecordedReview(FIRST_ROUND, FIRST_ROUND, "security", Verdict.REJECT, "eb74eac0",
                List.of(new Finding("Missing input check", "Line one.\nLine two.")),
                List.of(new Finding("No new dependency", "The change adds none.")));

        String html = page.render(12, List.of(review));

        assertThat(html).contains("<a href=\"https://github.com/MeterianHQ/target/issues/12\">#12</a>",
                "<span class=\"review negative\">security</span> Rejected",
                "<h4>Findings</h4><ul><li><strong>Missing input check</strong>"
                        + "<p class=\"review-detail\">Line one.\nLine two.</p></li></ul>",
                "<h4>Review notes</h4><ul><li><strong>No new dependency</strong>");
    }

    @Test
    void showsTheNewestRoundFirstAndKeepsTheOrderOfItsReviews() {
        String html = page.render(12, List.of(approval(FIRST_ROUND, "correctness"),
                approval(SECOND_ROUND, "correctness"), approval(SECOND_ROUND, "security")));

        assertThat(html).containsSubsequence("Round of 2026-12-23 12:23:56", ">correctness<", ">security<",
                "Round of 2026-12-23 12:00:52", ">correctness<");
    }

    @Test
    void onlyTheNewestResultOfAReviewHasTheAnchorOfTheCard() {
        String html = page.render(12, List.of(approval(FIRST_ROUND, "correctness"), approval(FIRST_ROUND, "security"),
                approval(SECOND_ROUND, "correctness")));

        assertThat(html).containsOnlyOnce("id=\"review-correctness\"").containsOnlyOnce("id=\"review-security\"");
        assertThat(html.indexOf("id=\"review-correctness\"")).isLessThan(html.indexOf("Round of 2026-12-23 12:00:52"));
        assertThat(ReviewResultsPage.addressOf(12, "correctness")).isEqualTo("/reviews/12#review-correctness");
    }

    @Test
    void showsOnlyTheNewestRounds() {
        List<RecordedReview> reviews = IntStream.rangeClosed(0, ReviewResultsPage.MAXIMUM_ROUNDS)
                .mapToObj(hour -> approval(FIRST_ROUND.plus(Duration.ofHours(hour)), "correctness"))
                .toList();

        String html = page.render(12, reviews);

        assertThat(html.split("Round of ", -1)).hasSize(ReviewResultsPage.MAXIMUM_ROUNDS + 1);
        assertThat(html).doesNotContain("Round of 2026-12-23 12:00:52");
    }

    @Test
    void escapesTheTextOfTheAgent() {
        RecordedReview review = new RecordedReview(FIRST_ROUND, FIRST_ROUND, "security", Verdict.REJECT, "eb74eac0",
                List.of(new Finding("<script>title</script>", "<img src=x>")),
                List.of(new Finding("<b>note</b>", "100% %s")));

        String html = page.render(12, List.of(review));

        assertThat(html).contains("&lt;script&gt;title", "&lt;img src=x&gt;", "&lt;b&gt;note", "100% %s")
                .doesNotContain("<script", "<img", "<b>");
    }

    @Test
    void tellsThatThereAreNoResults() {
        assertThat(page.render(12, List.of())).contains("No review results yet");
    }
}
```

```diff
diff --git a/src/test/java/com/meterian/factory/web/BoardPageTest.java b/src/test/java/com/meterian/factory/web/BoardPageTest.java
index 14587d1..736b42c 100644
--- a/src/test/java/com/meterian/factory/web/BoardPageTest.java
+++ b/src/test/java/com/meterian/factory/web/BoardPageTest.java
@@ -518,8 +518,8 @@ class BoardPageTest {
 
         String html = page.renderBoard(withReviewNames(model, List.of("style", "code-quality")));
 
-        assertThat(html).contains("<li class=\"review positive\" title=\"Style: positive\">Style</li>",
-                "<li class=\"review none\" title=\"Code-quality: —\">Code-quality</li>");
+        assertThat(html).contains("<li class=\"review positive\" title=\"Style: positive\"><a href=\"/reviews/12#review-style" + NEW_TAB + "Style</a></li>",
+                "<li class=\"review none\" title=\"Code-quality: —\"><a href=\"/reviews/12#review-code-quality" + NEW_TAB + "Code-quality</a></li>");
         assertThat(html).doesNotContain(">Correctness</li>");
     }
 
@@ -539,10 +539,10 @@ class BoardPageTest {
         assertThat(html).contains(
                 "<a href=\"https://github.com/MeterianHQ/target/issues/12" + NEW_TAB + "#12 Fix the parser</a>");
         assertThat(html).contains("<span class=\"phase\">review</span>");
-        assertThat(html).contains("<li class=\"review positive\" title=\"Correctness: positive\">Correctness</li>",
-                "<li class=\"review negative\" title=\"Security: negative\">Security</li>",
-                "<li class=\"review none\" title=\"Architecture: —\">Architecture</li>",
-                "<li class=\"review none\" title=\"Quality: —\">Quality</li>");
+        assertThat(html).contains("<li class=\"review positive\" title=\"Correctness: positive\"><a href=\"/reviews/12#review-correctness" + NEW_TAB + "Correctness</a></li>",
+                "<li class=\"review negative\" title=\"Security: negative\"><a href=\"/reviews/12#review-security" + NEW_TAB + "Security</a></li>",
+                "<li class=\"review none\" title=\"Architecture: —\"><a href=\"/reviews/12#review-architecture" + NEW_TAB + "Architecture</a></li>",
+                "<li class=\"review none\" title=\"Quality: —\"><a href=\"/reviews/12#review-quality" + NEW_TAB + "Quality</a></li>");
         assertThat(html).contains("<p class=\"entries\" title=\"Entries into each state with a limit\">implement 1/3, review 0/10</p>")
                 .doesNotContain("<dt>Entries</dt>", "<dt>Risk</dt>");
         assertThat(html).contains(
diff --git a/src/test/java/com/meterian/factory/web/WebServerTest.java b/src/test/java/com/meterian/factory/web/WebServerTest.java
index 28f4180..aeb434a 100644
--- a/src/test/java/com/meterian/factory/web/WebServerTest.java
+++ b/src/test/java/com/meterian/factory/web/WebServerTest.java
@@ -18,9 +18,13 @@ import com.meterian.factory.configuration.WebSettings;
 import com.meterian.factory.events.ConsoleLines;
 import com.meterian.factory.github.GitHubException;
 import com.meterian.factory.github.Issue;
+import com.meterian.factory.prompt.Finding;
+import com.meterian.factory.reviews.RecordedReview;
+import com.meterian.factory.reviews.ReviewResultsStore;
 import com.meterian.factory.state.IssueRecord;
 import com.meterian.factory.state.LivePlace;
 import com.meterian.factory.state.LiveSession;
+import com.meterian.factory.state.Verdict;
 import com.meterian.factory.testing.FakeLiveSessions;
 import com.meterian.factory.testing.MutableClock;
 import com.meterian.factory.testing.RecordStates;
@@ -101,7 +105,8 @@ class WebServerTest {
         WebSettings settings = new WebSettings("127.0.0.1", 0, Optional.of(PasswordHash.create(PASSWORD.toCharArray(),
                 FAST_ITERATIONS)));
         server = new WebServer(settings, login, createModelSource(), new BoardPage(ZoneOffset.UTC), board, actions,
-                new ConsoleRenderer(consoleLines, ZoneOffset.UTC, clock));
+                new ConsoleRenderer(consoleLines, ZoneOffset.UTC, clock),
+                createReviewResults(), new ReviewResultsPage("MeterianHQ/target", ZoneOffset.UTC));
         server.start();
     }
 
@@ -110,6 +115,10 @@ class WebServerTest {
         server.stop();
     }
 
+    private ReviewResultsStore createReviewResults() {
+        return new ReviewResultsStore(temporaryDirectory.resolve("work"));
+    }
+
     private LabelWriter createLabelWriter() {
         return (issueNumber, label) -> recordLabelCall(new LabelCall(issueNumber, label));
     }
@@ -299,7 +308,8 @@ class WebServerTest {
         server.stop();
         WebSettings settings = new WebSettings("127.0.0.1", 0, Optional.empty());
         server = new WebServer(settings, new NoPasswordLogin(), createModelSource(), new BoardPage(ZoneOffset.UTC),
-                board, createPageActions(), new ConsoleRenderer(consoleLines, ZoneOffset.UTC, clock));
+                board, createPageActions(), new ConsoleRenderer(consoleLines, ZoneOffset.UTC, clock),
+                createReviewResults(), new ReviewResultsPage("MeterianHQ/target", ZoneOffset.UTC));
         server.start();
     }
 
@@ -989,4 +999,45 @@ class WebServerTest {
         assertThat(post("/console", cookie, sameOrigin()).statusCode()).isEqualTo(405);
         assertThat(get("/console/other", cookie).statusCode()).isEqualTo(404);
     }
+
+    @Test
+    void theReviewsPageShowsTheResultsOfTheIssue() {
+        createReviewResults().append(12, new RecordedReview(NOW, NOW, "security", Verdict.REJECT, "eb74eac0",
+                List.of(new Finding("Missing input check", "Fix it.")), List.of()));
+
+        HttpResponse<String> reviews = get("/reviews/12", logIn());
+
+        assertThat(reviews.statusCode()).isEqualTo(200);
+        assertThat(reviews.body()).contains("Missing input check");
+        assertThat(reviews.headers().firstValue("Cache-Control")).contains("no-store");
+        assertThat(reviews.headers().firstValue("Content-Security-Policy")).contains(EXPECTED_POLICY);
+    }
+
+    @Test
+    void theReviewsPageNeedsTheLogin() {
+        HttpResponse<String> answer = get("/reviews/12", Optional.empty());
+
+        assertThat(answer.statusCode()).isEqualTo(303);
+        assertThat(answer.headers().firstValue("Location")).contains("/login");
+    }
+
+    @Test
+    void theReviewsPageAcceptsOnlyGetWithAnIssueNumber() {
+        Optional<String> cookie = logIn();
+
+        assertThat(post("/reviews/12", cookie, sameOrigin()).statusCode()).isEqualTo(405);
+        assertThat(List.of("/reviews/", "/reviews/0", "/reviews/-1", "/reviews/12/other", "/reviews/..%2Fissue-12",
+                "/reviews/99999999999")).allSatisfy(path ->
+                assertThat(get(path, cookie).statusCode()).isEqualTo(404));
+    }
+
+    @Test
+    void theReviewsPageTellsThatTheFileCannotBeRead() throws IOException {
+        Files.createDirectories(temporaryDirectory.resolve("work/review-results/issue-12.jsonl"));
+
+        HttpResponse<String> answer = get("/reviews/12", logIn());
+
+        assertThat(answer.statusCode()).isEqualTo(500);
+        assertThat(answer.body()).contains(ReviewResultsHandler.READ_FAILURE);
+    }
 }
```

- [ ] **Step 2: Run the tests**

Run: `./mvnw -q test -Dtest='ReviewResultsPageTest,WebServerTest,BoardPageTest'`
Expected: a compilation error, because `ReviewResultsPage` does not exist.

- [ ] **Step 3: Write the page and the handler**

`ReviewResultsPage.java`:

```java
package com.meterian.factory.web;

import com.meterian.factory.prompt.Finding;
import com.meterian.factory.reviews.RecordedReview;
import com.meterian.factory.state.Verdict;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The HTML of the page with the review results of one issue, the newest round first. It needs no script. */
public final class ReviewResultsPage {

    static final int MAXIMUM_ROUNDS = 10;

    private final String repositoryFullName;
    private final DateTimeFormatter timeFormat;

    public ReviewResultsPage(String repositoryFullName, ZoneId zone) {
        this.repositoryFullName = repositoryFullName;
        this.timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone);
    }

    /** The address of the newest result of one review. */
    static String addressOf(int issueNumber, String reviewName) {
        return "/reviews/" + issueNumber + "#" + anchorOf(reviewName);
    }

    /** @param reviews the results in the order of their ends */
    String render(int issueNumber, List<RecordedReview> reviews) {
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="color-scheme" content="dark">
                <title>Reviews of #%1$d</title>
                <link rel="stylesheet" href="/page.css">
                </head>
                <body>
                <main class="review-results">
                <p><a href="/">Back to the board</a></p>
                <h1>Reviews of <a href="https://github.com/%2$s/issues/%1$d">#%1$d</a></h1>
                %3$s
                </main>
                </body>
                </html>
                """.formatted(issueNumber, Html.escape(repositoryFullName), renderRounds(reviews));
    }

    private String renderRounds(List<RecordedReview> reviews) {
        if (reviews.isEmpty()) {
            return "<p class=\"empty\">No review results yet</p>";
        }
        StringBuilder html = new StringBuilder();
        Set<String> namesWithAnchor = new HashSet<>();
        findNewestRounds(reviews).forEach((roundStart, round) -> {
            html.append("<section><h2>Round of ").append(timeFormat.format(roundStart)).append("</h2>");
            round.forEach(review -> appendReview(html, review, namesWithAnchor.add(review.reviewName())));
            html.append("</section>");
        });
        return html.toString();
    }

    /** The newest round is first, and the reviews of a round keep their order. */
    private static Map<Instant, List<RecordedReview>> findNewestRounds(List<RecordedReview> reviews) {
        Map<Instant, List<RecordedReview>> newestRounds = new LinkedHashMap<>();
        reviews.stream().map(RecordedReview::roundStart).distinct().toList().reversed().stream()
                .limit(MAXIMUM_ROUNDS)
                .forEach(roundStart -> newestRounds.put(roundStart, new ArrayList<>()));
        reviews.stream().filter(review -> newestRounds.containsKey(review.roundStart()))
                .forEach(review -> newestRounds.get(review.roundStart()).add(review));
        return newestRounds;
    }

    /** Only the newest result of a review has the anchor, so the link of the card goes to it. */
    private static void appendReview(StringBuilder html, RecordedReview review, boolean hasAnchor) {
        boolean approves = review.verdict() == Verdict.APPROVE;
        html.append("<article class=\"review-result\"");
        if (hasAnchor) {
            html.append(" id=\"").append(Html.escape(anchorOf(review.reviewName()))).append('"');
        }
        html.append("><h3><span class=\"review ").append(approves ? "positive" : "negative").append("\">")
                .append(Html.escape(review.reviewName())).append("</span> ")
                .append(approves ? "Approved" : "Rejected").append("</h3>");
        appendFindings(html, "Findings", review.findings());
        appendFindings(html, "Review notes", review.notes());
        html.append("</article>");
    }

    private static void appendFindings(StringBuilder html, String heading, List<Finding> findings) {
        if (findings.isEmpty()) {
            return;
        }
        html.append("<h4>").append(heading).append("</h4><ul>");
        findings.forEach(finding -> html.append("<li><strong>").append(Html.escape(finding.title()))
                .append("</strong><p class=\"review-detail\">").append(Html.escape(finding.detail()))
                .append("</p></li>"));
        html.append("</ul>");
    }

    private static String anchorOf(String reviewName) {
        return "review-" + reviewName;
    }
}
```

`ReviewResultsHandler.java`:

```java
package com.meterian.factory.web;

import com.meterian.factory.reviews.ReviewResultsStore;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Serves the review results of an issue at /reviews/&lt;issue number&gt;. */
final class ReviewResultsHandler implements HttpHandler {

    static final String READ_FAILURE = "The worker cannot read the review results.";

    private static final System.Logger LOGGER = System.getLogger(ReviewResultsHandler.class.getName());
    /** Only digits, so an address cannot select a file outside the folder. Nine digits always fit an int. */
    private static final Pattern ADDRESS = Pattern.compile("/reviews/([1-9][0-9]{0,8})");

    private final PageLogin login;
    private final ReviewResultsStore store;
    private final ReviewResultsPage page;

    ReviewResultsHandler(PageLogin login, ReviewResultsStore store, ReviewResultsPage page) {
        this.login = login;
        this.store = store;
        this.page = page;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Matcher address = ADDRESS.matcher(exchange.getRequestURI().getPath());
            if (!address.matches()) {
                HttpAnswers.sendStatus(exchange, 404);
            } else if (!"GET".equals(exchange.getRequestMethod())) {
                HttpAnswers.sendMethodNotAllowed(exchange, "GET");
            } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
                HttpAnswers.sendRedirect(exchange, "/login");
            } else {
                serveResults(exchange, Integer.parseInt(address.group(1)));
            }
        }
    }

    private void serveResults(HttpExchange exchange, int issueNumber) throws IOException {
        String html;
        try {
            html = page.render(issueNumber, store.read(issueNumber));
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The review results of the issue #" + issueNumber
                    + " cannot be read: " + exception);
            HttpAnswers.sendMessagePage(exchange, 500, READ_FAILURE);
            return;
        }
        HttpAnswers.sendHtml(exchange, 200, html);
    }
}
```

- [ ] **Step 4: Connect them, and add the links of the card**

```diff
diff --git a/src/main/java/com/meterian/factory/BoardSelfCheck.java b/src/main/java/com/meterian/factory/BoardSelfCheck.java
index c7e60b7..0de4f33 100644
--- a/src/main/java/com/meterian/factory/BoardSelfCheck.java
+++ b/src/main/java/com/meterian/factory/BoardSelfCheck.java
@@ -29,7 +29,8 @@ final class BoardSelfCheck {
 
     private static final String LOOPBACK_ADDRESS = "127.0.0.1";
     private static final String CARD_TITLE = "The card of the self-check";
-    private static final List<String> OTHER_PATHS = List.of("/console", "/page.css", "/page.js", "/live.js");
+    private static final List<String> OTHER_PATHS = List.of("/console", "/reviews/1", "/page.css", "/page.js",
+            "/live.js");
     private static final int HTTP_OK = 200;
 
     private BoardSelfCheck() {
diff --git a/src/main/java/com/meterian/factory/Main.java b/src/main/java/com/meterian/factory/Main.java
index 2eee77f..c236604 100644
--- a/src/main/java/com/meterian/factory/Main.java
+++ b/src/main/java/com/meterian/factory/Main.java
@@ -44,6 +44,7 @@ import com.meterian.factory.ownership.OwnershipGuard;
 import com.meterian.factory.provider.Provider;
 import com.meterian.factory.provider.Providers;
 import com.meterian.factory.provider.SubscriptionProvider;
+import com.meterian.factory.reviews.ReviewResultsStore;
 import com.meterian.factory.setup.CreateCommand;
 import com.meterian.factory.setup.CreateOptions;
 import com.meterian.factory.setup.DefaultConfiguration;
@@ -63,6 +64,7 @@ import com.meterian.factory.web.NoPasswordLogin;
 import com.meterian.factory.web.PageActions;
 import com.meterian.factory.web.PageLogin;
 import com.meterian.factory.web.PageModelSource;
+import com.meterian.factory.web.ReviewResultsPage;
 import com.meterian.factory.web.WebServer;
 import com.meterian.factory.web.login.PasswordHash;
 import com.meterian.factory.web.login.PasswordLogin;
@@ -501,7 +503,9 @@ public final class Main {
                 new BoardPage(ZoneId.systemDefault()), shared.board(),
                 new PageActions(labels, shared.pageRequests(), liveSessions, liveModeAvailable, shared.board(),
                         shared.factorySwitch(), shared.collectionSwitch(), earlyPollRequest, definitions),
-                new ConsoleRenderer(shared.consoleLines(), ZoneId.systemDefault(), Clock.systemUTC())));
+                new ConsoleRenderer(shared.consoleLines(), ZoneId.systemDefault(), Clock.systemUTC()),
+                new ReviewResultsStore(configuration.workDirectory()),
+                new ReviewResultsPage(configuration.repository().fullName(), ZoneId.systemDefault())));
     }
 
     /** Without a password hash, the page has no login. */
diff --git a/src/main/java/com/meterian/factory/web/CardRenderer.java b/src/main/java/com/meterian/factory/web/CardRenderer.java
index 5271c20..dea3dbb 100644
--- a/src/main/java/com/meterian/factory/web/CardRenderer.java
+++ b/src/main/java/com/meterian/factory/web/CardRenderer.java
@@ -82,7 +82,7 @@ final class CardRenderer {
         html.append("</h3>");
     }
 
-    /** A link to another site opens in a new tab, and that site gets no access to the page and no referrer. */
+    /** The link opens in a new tab. The other page gets no access to the board and no referrer. */
     private void appendExternalLink(StringBuilder html, String address, String text) {
         appendExternalLinkStart(html, address, "");
         html.append(Html.escape(text)).append("</a>");
@@ -184,14 +184,17 @@ final class CardRenderer {
         return group.toString();
     }
 
-    /** Each review is a chip. Its class gives the color, and its title gives the result in words. */
+    /** Each review is a chip with a link to its results. Its class gives the color, and its title the result. */
     private void appendReviews(StringBuilder html, IssueRecord record, List<String> reviewNames) {
         html.append("<ul class=\"reviews\">");
         for (String reviewName : reviewNames) {
             Optional<String> result = Optional.ofNullable(record.reviews().get(reviewName)).map(this::describeVerdict);
             String name = Html.escape(capitalize(reviewName));
             html.append("<li class=\"review ").append(result.orElse("none")).append("\" title=\"").append(name)
-                    .append(": ").append(result.orElse(NO_VALUE)).append("\">").append(name).append("</li>");
+                    .append(": ").append(result.orElse(NO_VALUE)).append("\">");
+            appendExternalLink(html, ReviewResultsPage.addressOf(record.issueNumber(), reviewName),
+                    capitalize(reviewName));
+            html.append("</li>");
         }
         html.append("</ul>");
     }
diff --git a/src/main/java/com/meterian/factory/web/WebServer.java b/src/main/java/com/meterian/factory/web/WebServer.java
index 32de80e..1b1cd50 100644
--- a/src/main/java/com/meterian/factory/web/WebServer.java
+++ b/src/main/java/com/meterian/factory/web/WebServer.java
@@ -2,6 +2,7 @@ package com.meterian.factory.web;
 
 import com.meterian.factory.board.BoardState;
 import com.meterian.factory.configuration.WebSettings;
+import com.meterian.factory.reviews.ReviewResultsStore;
 import com.sun.net.httpserver.HttpContext;
 import com.sun.net.httpserver.HttpHandler;
 import com.sun.net.httpserver.HttpServer;
@@ -26,11 +27,13 @@ public final class WebServer {
     private final HttpHandler switchHandler;
     private final HttpHandler liveHandler;
     private final HttpHandler consoleHandler;
+    private final HttpHandler reviewResultsHandler;
     private HttpServer server;
     private ExecutorService executor;
 
     public WebServer(WebSettings settings, PageLogin login, PageModelSource models, BoardPage page,
-            BoardState board, PageActions actions, ConsoleRenderer console) {
+            BoardState board, PageActions actions, ConsoleRenderer console,
+            ReviewResultsStore reviewResults, ReviewResultsPage reviewResultsPage) {
         this.settings = settings;
         this.pageHandler = new PageHandler(login, models, page);
         this.loginHandler = new LoginHandler(login);
@@ -39,6 +42,7 @@ public final class WebServer {
         this.switchHandler = new SwitchHandler(login, actions);
         this.liveHandler = new LiveHandler(login, board);
         this.consoleHandler = new ConsoleHandler(login, console);
+        this.reviewResultsHandler = new ReviewResultsHandler(login, reviewResults, reviewResultsPage);
     }
 
     public synchronized void start() throws IOException {
@@ -52,6 +56,7 @@ public final class WebServer {
         addContext("/login", loginHandler);
         addContext("/events", eventsHandler);
         addContext("/console", consoleHandler);
+        addContext("/reviews/", reviewResultsHandler);
         addContext("/issues/", actionHandler);
         addContext("/factory/", switchHandler);
         addContext("/collection/", switchHandler);
```

- [ ] **Step 5: Write the styles**

```diff
diff --git a/src/main/resources/web/page.css b/src/main/resources/web/page.css
index f903ee8..6aa3f08 100644
--- a/src/main/resources/web/page.css
+++ b/src/main/resources/web/page.css
@@ -628,6 +628,50 @@ button {
     content: "\2717";
 }
 
+.review a {
+    color: inherit;
+}
+
+.review-results {
+    max-width: 60rem;
+    margin: 0 auto;
+    padding: 1rem;
+    overflow-wrap: anywhere;
+}
+
+.review-results h2 {
+    margin-top: 2rem;
+    font-size: 1.1rem;
+}
+
+.review-result {
+    margin: 0.75rem 0;
+    padding: 0.75rem 1rem;
+    border: 1px solid var(--border);
+    border-radius: var(--radius);
+    background: var(--surface);
+}
+
+.review-result:target {
+    border-color: var(--blue);
+}
+
+.review-result h3,
+.review-result h4 {
+    margin: 0.25rem 0;
+}
+
+.review-result ul {
+    margin: 0.25rem 0 0.75rem;
+    padding-left: 1.25rem;
+}
+
+.review-detail {
+    margin: 0.1rem 0 0.5rem;
+    white-space: pre-wrap;
+    color: var(--text-muted);
+}
+
 .entries {
     margin: 0.4rem 0;
     font-weight: 600;
```

- [ ] **Step 6: Run the tests**

Run: `./mvnw -q test -Dtest='ReviewResultsPageTest,WebServerTest,BoardPageTest,WebPackageTest'`
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add src && git commit -m "Show the review results of an issue on a page of the board"
```

---

### Task 4: The documents and the full build

**Files:** Change `docs/web-page.md` and `docs/factory-definition.md`. The two new terms are already in
`docs/glossary.md`.

- [ ] **Step 1: Write the documents**

In `web-page.md`, section "The cards", after the item "The result of each review", add to the same item:

```
  Each review name is a link to its [review results](#the-review-results).
```

In `web-page.md`, before the section "The console":

```
### The review results

A click on a review name of a card opens the page `/reviews/<issue number>` in a new tab. The page shows the verdict,
the findings, and the review notes of each review, with the newest review round first. It shows the 10 newest rounds.

- You can read a result as soon as its review ends. Load the page again to see a new result.
- A round that stopped early shows only the reviews that ended.
- The file `<work folder>/review-results/issue-<N>.jsonl` has the results of all the rounds. The worker does not
  delete it, also after the issue is done.
- The page has no results of the reviews that ended before this function existed.

> **Warning.** A finding can describe a security problem of your code. Without a password, each device that can reach
> the address of the board can read it.
```

In `factory-definition.md`, at the end of the list of section 6.4:

```
- The worker keeps each review result in `<work folder>/review-results/`, and the board shows it. See
  [Web page](web-page.md#the-review-results).
```

- [ ] **Step 2: Run the full build and the self-check**

Run: `./mvnw verify -DforkCount=6`
Expected: BUILD SUCCESS.

Run: `java -jar target/rossumworks-*-SNAPSHOT.jar self-check`
Expected: `ok: board`, and then `The self-check passed.`

- [ ] **Step 3: Look at the page in a browser**

Start the worker with the new jar, and wait for the end of one review. Then check:

- A click on the review name opens the page at the newest result of that review.
- The page is easy to read on a wide screen and on a screen of 500px.
- The page of an issue without results shows "No review results yet".

- [ ] **Step 4: Commit**

```bash
git add docs && git commit -m "Describe the review results of the board"
```
