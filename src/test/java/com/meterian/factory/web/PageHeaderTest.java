package com.meterian.factory.web;

import static com.meterian.factory.web.PageModelBuilder.NOW;
import static com.meterian.factory.web.PageModelBuilder.POLL_INTERVAL;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.board.FactoryState;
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

        assertThat(html).contains("<a class=\"state state-running\" href=\"/settings\" title=\"Open the settings\">"
                + "<span class=\"state-value\">Running</span></a>");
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

        assertThat(html).contains("<a class=\"usage-summary\" href=\"/settings\" title=\"Open the settings\">")
                .containsSubsequence(
                        "<span class=\"usage-item\" title=\"Read at 2026-11-02 10:00\"><span class=\"usage-name\">"
                                + "5h</span><meter min=\"0\" max=\"100\" low=\"70\" high=\"90\" optimum=\"0\" "
                                + "value=\"95\"></meter> 95%</span>",
                        "<span class=\"usage-name\">Week</span>", "value=\"37\"></meter> 37%");
    }

    @Test
    void withAnApiKeyTheHeaderShowsTheCostOfToday() {
        String html = header.render(new PageModelBuilder()
                .budget(new BudgetStatus(new BigDecimal("4.123"), new BigDecimal("20"))).build());

        assertThat(html).contains("<span class=\"usage-item\"><span class=\"usage-name\">Today</span>"
                + "$4.12 of $20.00</span>");
    }

    @Test
    void theHeaderHasNoControlAndNoTile() {
        String html = header.render(new PageModelBuilder().build());

        assertThat(html).doesNotContain("<form").doesNotContain("tile").doesNotContain("console-button");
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
