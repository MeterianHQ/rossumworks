package com.meterian.factory.web;

import static com.meterian.factory.web.PageModelBuilder.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.account.AvatarImage;
import com.meterian.factory.account.FactoryAccount;
import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.board.FactoryState;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.usage.BudgetStatus;
import com.meterian.factory.workflow.WorkStop;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SettingsPageTest {

    private Optional<AvatarImage> avatar = Optional.of(new AvatarImage("image/png", new byte[] {1}));
    private final SettingsPage page = new SettingsPage(ZoneOffset.UTC, "0.11.0",
            new FactoryAccount("factory-bot", () -> avatar));

    @Test
    void thePageHasTheFrameAndTheContent() {
        PageModel model = new PageModelBuilder().build();

        String html = page.renderPage(model);

        assertThat(html).contains("<div id=\"board\" data-source=\"/settings/content\">"
                + page.renderContent(model) + "</div>");
        assertThat(html).contains("href=\"/settings\" title=\"Settings\" aria-label=\"Settings\" "
                + "aria-current=\"page\">");
    }

    @Test
    void theContentStartsWithTheHeaderAndHasFivePanels() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).startsWith("<header class=\"topbar\">");
        assertThat(html).containsSubsequence("<main class=\"settings\"><h1>Settings</h1><div class=\"panels\">",
                "<h2>Factory</h2>", "<h2>Board view</h2>", "<h2>Worker</h2>", "<h2>Capacity</h2>",
                "<h2>About</h2>");
    }

    @Test
    void aRunningFactoryHasAStopButtonThatAsksForAConfirm() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).contains("<span class=\"state-value state-running\">Running</span>"
                + "<form method=\"post\" action=\"/factory/stop\" data-key=\"factory-stop\" "
                + "class=\"confirm-stop-factory\"><button>Stop</button></form>");
        assertThat(html).doesNotContain("/factory/start");
    }

    @Test
    void aStoppingOrStoppedFactoryHasAStartButton() {
        for (FactoryState state : new FactoryState[] {FactoryState.STOPPING, FactoryState.STOPPED}) {
            String html = page.renderContent(new PageModelBuilder().factoryState(state).build());

            assertThat(html).contains("<form method=\"post\" action=\"/factory/start\" data-key=\"factory-start\">"
                    + "<button>Start</button></form>");
            assertThat(html).doesNotContain("/factory/stop");
        }
    }

    @Test
    void theCollectionIsASwitchThatIsOnWhenTheCollectionRuns() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).contains("<span id=\"collection-label\">Collect new issues</span>")
                .contains("<form method=\"post\" action=\"/collection/pause\" data-key=\"collection-pause\">"
                        + "<button class=\"switch\" role=\"switch\" aria-checked=\"true\" "
                        + "aria-labelledby=\"collection-label\" aria-describedby=\"collection-note\"></button></form>")
                .contains("<span id=\"collection-note\" class=\"panel-note\">"
                        + "The factory takes the new issues with the label factory.</span>");
    }

    @Test
    void aPausedCollectionIsASwitchThatIsOff() {
        String html = page.renderContent(new PageModelBuilder().collectionPaused().build());

        assertThat(html).contains("<form method=\"post\" action=\"/collection/resume\" data-key=\"collection-resume\">"
                        + "<button class=\"switch\" role=\"switch\" aria-checked=\"false\" "
                        + "aria-labelledby=\"collection-label\" aria-describedby=\"collection-note\"></button></form>")
                .contains("<span id=\"collection-note\" class=\"panel-note\">"
                        + "The factory finishes the issues on the board, and takes no new issue.</span>");
    }

    @Test
    void theWorkerPanelHasTheTimesAndTheIsolation() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).contains("<dt>Runs since</dt><dd>2026-11-02 08:00</dd>")
                .contains("<dt>Last GitHub check</dt><dd>2026-11-02 09:59</dd>")
                .contains("<dt>Isolation</dt><dd>same-user</dd>");
    }

    @Test
    void theCapacityPanelHasTheIssuesInWorkAndTheStoppedCards() {
        String html = page.renderContent(new PageModelBuilder().stops(Map.of(
                12, new WorkStop(Condition.WAITING, "waits-for-approval", "in-review"),
                13, new WorkStop(Condition.BLOCKED, "blocked", "in-progress"))).build());

        assertThat(html).contains("<dt>Issues in work</dt><dd><meter aria-hidden=\"true\" min=\"0\" max=\"2\" value=\"1\"></meter> "
                        + "1 of 2</dd>")
                .contains("<dt>Stopped cards</dt><dd>1 waits for you, 1 blocked</dd>");
    }

    @Test
    void theCapacityPanelTellsThatNoCardIsStopped() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).contains("<dt>Stopped cards</dt><dd>none</dd>");
    }

    @Test
    void theCapacityPanelCountsTheStopsOfEachConditionInTheOrderOfTheConditions() {
        String html = page.renderContent(new PageModelBuilder().stops(Map.of(
                12, new WorkStop(Condition.LIVE, "live", "in-progress"),
                13, new WorkStop(Condition.WAITING, "waits-for-approval", "in-review"),
                14, new WorkStop(Condition.WAITING, "waits-for-approval", "in-review"))).build());

        assertThat(html).contains("<dt>Stopped cards</dt><dd>2 wait for you, 1 live</dd>");
    }

    @Test
    void theWorkerPanelHasTheGitHubAccountWithItsLinkAndItsAvatar() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).contains("<h2>Worker</h2><dl><dt>GitHub account</dt>"
                + "<dd><a class=\"account\" href=\"https://github.com/factory-bot\" target=\"_blank\" "
                + "rel=\"noopener noreferrer\">"
                + "<img src=\"/settings/avatar?version=20\" alt=\"\" width=\"24\" height=\"24\">"
                + "factory-bot</a></dd>");
    }

    @Test
    void aNewAvatarHasANewAddress() {
        String oldHtml = page.renderContent(new PageModelBuilder().build());
        avatar = Optional.of(new AvatarImage("image/png", new byte[] {2}));

        assertThat(page.renderContent(new PageModelBuilder().build())).isNotEqualTo(oldHtml)
                .contains("<img src=\"/settings/avatar?version=");
    }

    @Test
    void theWorkerPanelHasNoImageWhenTheAvatarIsNotAvailable() {
        avatar = Optional.empty();

        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).contains("rel=\"noopener noreferrer\">factory-bot</a></dd>").doesNotContain("<img");
    }

    @Test
    void theWorkerPanelOfAFeatureFactoryHasTheFeatureIssueAndItsBranch() {
        String html = page.renderContent(new PageModelBuilder()
                .feature(new FeatureTarget(170, "feature/container-isolation")).build());

        assertThat(html).contains("<dt>Feature</dt><dd><a href=\"https://github.com/MeterianHQ/target/issues/170\" "
                + "target=\"_blank\" rel=\"noopener noreferrer\">#170</a>, branch feature/container-isolation</dd>");
    }

    @Test
    void theWorkerPanelOfANormalFactoryHasNoFeature() {
        assertThat(page.renderContent(new PageModelBuilder().build())).doesNotContain("<dt>Feature</dt>");
    }

    @Test
    void theWorkerPanelTellsThatThereIsNoGitHubCheckYet() {
        String html = page.renderContent(new PageModelBuilder().noCheckYet().build());

        assertThat(html).contains("<dt>Last GitHub check</dt><dd>none yet</dd>");
    }

    @Test
    void theCapacityPanelHasEachUsageWindowAndTheCostOfToday() {
        String html = page.renderContent(new PageModelBuilder()
                .usageWindows(new UsageWindow("seven_day", 0.11, NOW.plus(Duration.ofDays(3)), "allowed", NOW))
                .budget(new BudgetStatus(new BigDecimal("4.123"), new BigDecimal("20"))).build());

        assertThat(html).contains("<dt>Weekly usage</dt><dd title=\"Read at 2026-11-02 10:00\">"
                        + "<meter aria-hidden=\"true\" min=\"0\" max=\"100\" low=\"70\" high=\"90\" optimum=\"0\" value=\"11\"></meter> "
                        + "11%</dd>")
                .contains("<dt>Cost today</dt><dd>$4.12 of $20.00</dd>");
    }

    @Test
    void theAboutPanelHasTheVersionTheSourceAndTheOriginOfTheName() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).contains("<dt>Version</dt><dd>RossumWorks 0.11.0</dd>")
                .contains("<dt>Source</dt><dd><a href=\"https://github.com/MeterianHQ/rossumworks\" "
                        + "target=\"_blank\" rel=\"noopener noreferrer\">github.com/MeterianHQ/rossumworks</a></dd>")
                .contains("The name comes from R.U.R. (Rossum&#39;s Universal Robots), the play by Karel Čapek "
                        + "from 1920.");
    }

    @Test
    void theBoardViewPanelHasASelectWithEachViewAndTheButtonApply() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).contains("<section class=\"panel\"><h2>Board view</h2>"
                + "<form method=\"post\" action=\"/board-view\" data-key=\"board-view\" class=\"panel-row\">"
                + "<label for=\"board-view\">View of the board</label>"
                + "<select id=\"board-view\" name=\"view\">"
                + "<option value=\"stages\" selected>Stages</option>"
                + "<option value=\"classic\">Classic</option>"
                + "<option value=\"factory-floor\">Factory floor</option>"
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
}
