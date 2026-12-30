package com.meterian.factory.web.floor;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.agent.ContextUsage;
import com.meterian.factory.board.FactoryState;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.LivePlace;
import com.meterian.factory.state.LiveSession;
import com.meterian.factory.state.RiskLevel;
import com.meterian.factory.state.Verdict;
import com.meterian.factory.testing.RecordStates;
import com.meterian.factory.web.BoardViewSelection;
import com.meterian.factory.web.CardActions;
import com.meterian.factory.web.PageAction;
import com.meterian.factory.web.PageModel;
import com.meterian.factory.web.PageModelBuilder;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FactoryFloorContentTest {

    private static final String LINK = "https://claude.ai/code/session_abc123";
    private static final String NEW_TAB = "\" target=\"_blank\" rel=\"noopener noreferrer\">";

    private final FactoryFloorContent content = new FactoryFloorContent(ZoneOffset.UTC);

    private String render(PageModelBuilder builder) {
        return content.render(builder.build(), BoardViewSelection.DEFAULT);
    }

    private String render(IssueCard card) {
        return render(new PageModelBuilder().cards(card));
    }

    private static int count(String html, String text) {
        return html.split(java.util.regex.Pattern.quote(text), -1).length - 1;
    }

    @Test
    void theMainElementStartsWithTheEmptyStageArea() {
        assertThat(render(new PageModelBuilder())).startsWith("<main class=\"floor\" data-view=\"factory-floor\""
                + " data-running=\"true\"><div class=\"floor-stage\" data-key=\"floor-stage\" data-keep></div>"
                + "<section class=\"floor-room room-dock\" data-key=\"queued\">").endsWith("</main>");
    }

    @Test
    void theBeltStopsOnlyWhenTheFactoryIsStopped() {
        assertThat(render(new PageModelBuilder().factoryState(FactoryState.STOPPING)))
                .contains("data-running=\"true\"");
        assertThat(render(new PageModelBuilder().factoryState(FactoryState.STOPPED)))
                .contains("data-running=\"false\"");
    }

    @Test
    void theSignHasTheNameTheStageAndTheNumberOfIssues() {
        String html = render(FloorCards.inState(3, "review"));

        assertThat(html).contains("<h2 class=\"floor-sign\">Inspection <span class=\"floor-count\">In review, 1</span>");
        assertThat(html).contains("<h2 class=\"floor-sign\">Workshop <span class=\"floor-count\">In progress, 0</span>");
        assertThat(count(html, "<svg class=\"floor-drawing\"")).isEqualTo(4);
    }

    @Test
    void theSignOfAnotherStageHasTheNameOnlyOneTime() {
        String html = render(new PageModelBuilder().columns("queued", "design", "done"));

        assertThat(html).contains("<h2 class=\"floor-sign\">Design <span class=\"floor-count\">0</span>");
    }

    @Test
    void onlyShippingHasAMaximumOfRobots() {
        String html = render(new PageModelBuilder());

        assertThat(html).contains("<section class=\"floor-room room-shipping\" data-key=\"done\" data-maximum=\"3\">");
        assertThat(count(html, "data-maximum")).isEqualTo(1);
    }

    @Test
    void aRobotHasItsMoodItsBubbleAndItsLabel() {
        String html = render(new PageModelBuilder().cards(FloorCards.inState(9, "blocked"))
                .stops(Map.of(9, FloorCards.BLOCKED_IN_PROGRESS)));

        assertThat(html).contains("<article class=\"floor-robot mood-blocked\" data-key=\"9\""
                + " data-label=\"#9 Title 9. In progress. Blocked!\"><span class=\"floor-bubble\">Blocked!</span>"
                + "<svg class=\"robot\"");
    }

    @Test
    void theRobotHasOneLampForEachReview() {
        IssueRecord record = FloorCards.recordInState(3, "review").withReview("correctness", Verdict.APPROVE)
                .withReview("security", Verdict.REJECT);

        String html = render(new PageModelBuilder().cards(FloorCards.of(record))
                .reviewNames(Map.of(3, RecordStates.REVIEW_NAMES)));

        assertThat(count(html, "class=\"lamp lamp-passed\"")).isEqualTo(1);
        assertThat(count(html, "class=\"lamp lamp-failed\"")).isEqualTo(1);
        assertThat(count(html, "class=\"lamp lamp-none\"")).isEqualTo(2);
    }

    @Test
    void theDetailsHaveAllTheFacts() {
        IssueRecord record = FloorCards.recordInState(14, "waits-for-approval").withEntryCounted("implement")
                .withReview("security", Verdict.REJECT).withRisk(RiskLevel.MEDIUM, false, List.of())
                .withPullRequest(21).withNewestNote("The merge needs approval.");
        PageModelBuilder builder = new PageModelBuilder().cards(FloorCards.of(record))
                .stops(Map.of(14, FloorCards.WAITS_IN_REVIEW))
                .reviewNames(Map.of(14, List.of("correctness", "security"))).limits(Map.of(14, Map.of("implement", 3)))
                .contexts(Map.of(14, new ContextUsage(50, 1000)));

        String html = render(builder);

        assertThat(html).contains("<a href=\"https://github.com/MeterianHQ/target/issues/14" + NEW_TAB + "#14 Title 14</a>");
        assertThat(html).contains("Stopped in the state merge", "The merge needs approval.");
        assertThat(html).contains("<a href=\"/reviews/14#", ">Correctness</a>: no result", ">Security</a>: failed");
        assertThat(html).contains("implement 1/3", "medium, not small", "5% used");
        assertThat(html).contains("<a href=\"https://github.com/MeterianHQ/target/pull/21" + NEW_TAB + "#21</a>");
    }

    @Test
    void theDetailsHaveTheDoneDate() {
        IssueCard card = new IssueCard(15, "Title", Set.of("factory"),
                RecordStates.move(RecordStates.queued(15), "done"), Optional.of(Instant.parse("2026-12-27T10:00:00Z")));

        assertThat(render(card)).contains("2026-12-27");
    }

    @Test
    void theDetailsHaveTheButtonsOfTheCard() {
        IssueRecord live = FloorCards.recordInState(4, "live")
                .withLive(new LiveSession("abc", Optional.of(LINK), LivePlace.BROWSER));
        for (IssueCard card : List.of(FloorCards.inState(1, "waits-for-approval"), FloorCards.inState(2, "blocked"),
                FloorCards.inState(3, "implement"), FloorCards.of(live))) {
            PageModel model = new PageModelBuilder().cards(card).build();
            CardActions actions = new CardActions(card, model, BoardViewSelection.DEFAULT);

            String html = content.render(model, BoardViewSelection.DEFAULT);

            assertThat(actions.possibleActions()).isNotEmpty();
            assertThat(html).contains(actions.possibleActions().stream().map(actions::renderForm).toList());
        }
    }

    @Test
    void anOpenLiveConversationHasItsLinks() {
        IssueRecord live = FloorCards.recordInState(4, "live")
                .withLive(new LiveSession("abc", Optional.of(LINK), LivePlace.BROWSER));

        String html = render(FloorCards.of(live));

        assertThat(html).contains("<a href=\"" + LINK + "\" target=\"_blank\"", "/issues/4/open-terminal");
    }

    @Test
    void aWrongLiveLinkIsOnlyText() {
        IssueRecord live = FloorCards.recordInState(4, "live")
                .withLive(new LiveSession("abc", Optional.of("javascript:alert(1)"), LivePlace.BROWSER));

        assertThat(render(FloorCards.of(live))).contains("javascript:alert(1)")
                .doesNotContain("href=\"javascript");
    }

    @Test
    void aSentRequestShowsItsSentence() {
        IssueCard card = FloorCards.withLabel(FloorCards.recordInState(1, "waits-for-approval"), "factory:approve");
        String html = render(new PageModelBuilder().cards(card).rememberedLabels(Map.of(1, Set.of("factory:approve"))));

        assertThat(html).contains("mood-sent", PageAction.APPROVE.requestSentence().orElseThrow());
    }

    @Test
    void theTextFromGitHubIsEscaped() {
        IssueRecord record = FloorCards.recordInState(1, "implement").withNewestNote("<img src=x>");
        IssueCard card = new IssueCard(1, "<b>\"x\"" + "y".repeat(200), Set.of("factory"), record, Optional.empty());

        String html = render(card);

        assertThat(html).doesNotContain("<b>").doesNotContain("<img")
                .contains("data-label=\"#1 &lt;b&gt;&quot;x&quot;yyy", "&lt;img src=x&gt;");
    }

    @Test
    void theHtmlObeysTheSecurityPolicy() {
        assertThat(render(FloorCards.inState(3, "review"))).doesNotContain("style=").doesNotContain("<style")
                .doesNotContain("<script");
    }

    @Test
    void theViewHasItsOwnFiles() {
        assertThat(content.styles()).containsExactly("/floor.css");
        assertThat(content.scripts()).containsExactly("/floor-belt.js", "/floor.js");
    }
}
