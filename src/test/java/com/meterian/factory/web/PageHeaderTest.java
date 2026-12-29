package com.meterian.factory.web;

import static com.meterian.factory.web.PageModelBuilder.NOW;
import static com.meterian.factory.web.PageModelBuilder.POLL_INTERVAL;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.board.FactoryState;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.usage.BudgetStatus;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class PageHeaderTest {

    private final PageHeader header = new PageHeader(ZoneOffset.UTC);

    @Test
    void theHeaderStartsWithTheRepositoryWithoutTheNameOfTheFactory() {
        String html = header.render(new PageModelBuilder().build());

        assertThat(html).startsWith("<header class=\"topbar\"><div class=\"brand\">"
                + "<span class=\"repository\">MeterianHQ/target</span></div>");
        assertThat(html).doesNotContain("RossumWorks").doesNotContain("<h1");
    }

    @Test
    void theStateIsALinkToTheSettings() {
        String html = header.render(new PageModelBuilder().build());

        assertThat(html).contains("<a class=\"state state-running\" href=\"/settings\" aria-label=\"Running. Open the settings\" "
                + "title=\"Open the settings\"><span class=\"state-value\">Running</span></a>");
    }

    @Test
    void aRunningFactoryWithoutAnIssueInWorkShowsPolling() {
        String html = header.render(new PageModelBuilder().issuesInWork(0).build());

        assertThat(html).contains("<a class=\"state state-polling\"")
                .contains("<span class=\"state-value\">Polling</span>");
    }

    @Test
    void aPausedCollectionAddsANoteToTheState() {
        String html = header.render(new PageModelBuilder().collectionPaused().build());

        assertThat(html).contains("<span class=\"state-value\">Running</span>"
                + "<span class=\"state-note\">new issues paused</span></a>");
    }

    @Test
    void theHeaderShowsEachUsageWindowInItsShortForm() {
        String html = header.render(new PageModelBuilder().usageWindows(
                new UsageWindow("five_hour", 0.954, NOW.plus(Duration.ofHours(1)), "allowed", NOW),
                new UsageWindow("seven_day", 0.37, NOW.plus(Duration.ofDays(3)), "allowed", NOW.minusSeconds(600)))
                .build());

        assertThat(html).contains("<a class=\"usage-summary\" href=\"/settings\" "
                + "aria-label=\"Usage: 5h 95%, Week 37%. Open the settings\" title=\"Open the settings\">")
                .containsSubsequence(
                        "<span class=\"usage-item\" title=\"Read at 2026-11-02 10:00\"><span class=\"usage-name\">"
                                + "5h</span><meter aria-hidden=\"true\" min=\"0\" max=\"100\" low=\"70\" high=\"90\" optimum=\"0\" "
                                + "value=\"95\"></meter> 95%</span>",
                        "<span class=\"usage-name\">Week</span>", "value=\"37\"></meter> 37%");
    }

    @Test
    void withAnApiKeyTheHeaderShowsTheCostOfToday() {
        String html = header.render(new PageModelBuilder()
                .budget(new BudgetStatus(new BigDecimal("4.123"), new BigDecimal("20"))).build());

        assertThat(html).contains("<span class=\"usage-item\"><span class=\"usage-name\">Today</span>"
                + "$4.12 of $20.00</span>");
        assertThat(html).contains("aria-label=\"Usage: Today $4.12 of $20.00. Open the settings\"");
    }

    @Test
    void withoutUsageAndBudgetTheHeaderHasNoUsageLink() {
        String html = header.render(new PageModelBuilder().build());

        assertThat(html).doesNotContain("usage-summary");
    }

    @Test
    void aPausedCollectionAddsTheNoteToTheNameOfTheStateLink() {
        String html = header.render(new PageModelBuilder().collectionPaused().build());

        assertThat(html).contains("aria-label=\"Running, new issues paused. Open the settings\"");
    }

    @Test
    void aStoppingFactoryShowsItsNotice() {
        String html = header.render(new PageModelBuilder().factoryState(FactoryState.STOPPING).build());

        assertThat(html).contains("<p class=\"notice\">The factory is stopping. Each issue in work ends its "
                + "current action, moves to the next state, and stops. No issue starts. "
                + "New issues stay free for other factories.</p>");
    }

    @Test
    void aPausedCollectionOfARunningFactoryTellsThatTheCardsContinue() {
        String html = header.render(new PageModelBuilder().collectionPaused().build());

        assertThat(html).contains("<p class=\"notice\">The collection of new issues is paused. "
                + "The cards on the board continue.</p>");
    }

    @Test
    void aRecentCheckGivesNoWarning() {
        String html = header.render(new PageModelBuilder().lastCheckAt(NOW.minus(POLL_INTERVAL.multipliedBy(3)))
                .build());

        assertThat(html).doesNotContain("is old");
    }

    @Test
    void escapesTheRepositoryTheBranchAndTheWarning() {
        String html = header.render(new PageModelBuilder().repositoryFullName("a<b>")
                .feature(new FeatureTarget(7, "feature/<script>")).warning("<img src=x>").build());

        assertThat(html).contains("a&lt;b&gt;").contains("feature/&lt;script&gt;").contains("&lt;img src=x&gt;")
                .doesNotContain("<b>").doesNotContain("<script>").doesNotContain("<img");
    }

    @Test
    void theHeaderHasNoControlAndNoTile() {
        String html = header.render(new PageModelBuilder().build());

        assertThat(html).doesNotContain("<form").doesNotContain("class=\"tile").doesNotContain("console-button");
    }

    @Test
    void theWarningsAndTheNoticesStayUnderTheHeader() {
        String html = header.render(new PageModelBuilder().warning("The definition does not load.")
                .lastCheckAt(NOW.minus(POLL_INTERVAL.multipliedBy(3)).minusSeconds(1))
                .factoryState(FactoryState.STOPPED).collectionPaused()
                .phasesResumeAt(NOW.plus(Duration.ofHours(1))).build());

        assertThat(html).containsSubsequence("</header>",
                "<p class=\"warning\">The definition does not load.</p>",
                "<p class=\"warning\">The last GitHub check is old.</p>",
                "<p class=\"notice\">The factory is stopped. No issue starts or continues. "
                        + "New issues stay free for other factories.</p>",
                "<p class=\"notice\">The collection of new issues is paused.</p>",
                "<p class=\"notice\">New phases start again at 2026-11-02 11:00.</p>");
    }
}
