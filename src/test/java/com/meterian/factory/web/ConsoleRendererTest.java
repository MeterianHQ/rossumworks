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
    void readsTheStageOfAMoveOfAnEarlierVersion() {
        assertThat(render("move", "\"from\":\"build\",\"to\":\"review\",\"column\":\"in-review\""))
                .contains("status-in-review");
    }

    @Test
    void tellsThatThereIsNoEvent() {
        assertThat(renderer.render()).isEqualTo("<p class=\"empty\">No events yet</p>");
    }

    @Test
    void showsAMoveInTheColorOfItsColumn() {
        String html = render("move", "\"from\":\"build\",\"event\":\"passed\",\"to\":\"review\","
                + "\"stage\":\"in-review\",\"entries\":{}");

        assertThat(html).isEqualTo("<ol class=\"console-lines\">"
                + "<li class=\"console-line status-in-review\" data-key=\"1\">"
                + "<span class=\"console-time\">18:20:05</span> <span class=\"console-issue\">#39</span>"
                + "<span class=\"console-text\">build → review, passed</span></li></ol>");
    }

    @Test
    void showsAMoveWithoutAnEvent() {
        assertThat(render("move", "\"from\":\"build\",\"to\":\"blocked\",\"stage\":\"blocked\""))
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
        assertThat(render("move", "\"from\":\"a\",\"to\":\"b\",\"stage\":\"x\\\"><b>\"")).doesNotContain("<b>");
    }

    @Test
    void showsTheDateOfAnotherDay() {
        lines.append("{\"time\":\"2026-11-20T17:20:05Z\",\"type\":\"blocked\",\"issue\":1,\"reason\":\"No build\"}");

        assertThat(renderer.render()).contains(">2026-11-20 18:20:05<");
    }
}
