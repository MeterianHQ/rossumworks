package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.agent.ContextUsage;
import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.board.BoardSnapshot;
import com.meterian.factory.board.FactoryState;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.definition.BuiltInDefinition;
import com.meterian.factory.definition.DefinitionLookup;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.LivePlace;
import com.meterian.factory.state.LiveSession;
import com.meterian.factory.state.RiskLevel;
import com.meterian.factory.state.Verdict;
import com.meterian.factory.testing.RecordStates;
import com.meterian.factory.usage.BudgetStatus;
import com.meterian.factory.workflow.IssueDefinitionFacts;
import com.meterian.factory.workflow.WorkStop;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class BoardPageTest {

    private static final Instant NOW = Instant.parse("2026-11-02T10:00:00Z");
    private static final Duration POLL_INTERVAL = Duration.ofSeconds(60);
    private static final String NEW_TAB = "\" target=\"_blank\" rel=\"noopener noreferrer\">";
    private static final String LINK = "https://claude.ai/code/session_abc123";

    private final BoardPage page = new BoardPage(ZoneId.of("Europe/Rome"));

    private static IssueCard card(IssueRecord record) {
        return card(record, "Title " + record.issueNumber());
    }

    private static IssueCard card(IssueRecord record, String title) {
        return new IssueCard(record.issueNumber(), title, Set.of("factory"), record, Optional.empty());
    }

    private static final String NEEDS_APPROVAL_NOTE = "The merge needs approval.";

    /** A record in the state of the built-in workflow, after the state implement. The start state stays queued. */
    private static IssueRecord record(int number, String stateName) {
        IssueRecord queued = RecordStates.queued(number).withAgentSessionStarted();
        if (stateName.equals(queued.state())) {
            return queued;
        }
        return RecordStates.move(RecordStates.move(queued, "implement"), stateName);
    }

    private static IssueRecord waitingRecord(int number, String stateName, String note) {
        return record(number, stateName).withNewestNote(note);
    }

    private static IssueRecord waitsForApproval(int number) {
        return waitingRecord(number, "waits-for-approval", NEEDS_APPROVAL_NOTE);
    }

    private static IssueRecord liveRecord(int number, String link) {
        return liveRecord(number, link, LivePlace.GITHUB_COMMENT);
    }

    private static IssueRecord liveRecord(int number, String link, LivePlace place) {
        LiveSession live = new LiveSession("abc", Optional.of(link), place);
        return waitingRecord(number, "live", "The agent has a question.").withLive(live);
    }

    private static PageModel model(List<IssueCard> cards) {
        return model(cards, Optional.of(NOW.minusSeconds(30)), List.of(), Optional.empty(), Map.of());
    }

    private static PageModel model(List<IssueCard> cards, Optional<Instant> lastCheckAt,
            List<UsageWindow> usageWindows, Optional<Instant> phasesResumeAt, Map<Integer, ContextUsage> contexts) {
        return model(cards, lastCheckAt, usageWindows, phasesResumeAt, contexts, Map.of());
    }

    private static PageModel modelWithRememberedLabels(List<IssueCard> cards,
            Map<Integer, Set<String>> rememberedLabels) {
        return model(cards, Optional.of(NOW.minusSeconds(30)), List.of(), Optional.empty(), Map.of(),
                rememberedLabels);
    }

    private static PageModel model(List<IssueCard> cards, Optional<Instant> lastCheckAt,
            List<UsageWindow> usageWindows, Optional<Instant> phasesResumeAt, Map<Integer, ContextUsage> contexts,
            Map<Integer, Set<String>> rememberedLabels) {
        return model(cards, lastCheckAt, usageWindows, phasesResumeAt, contexts, rememberedLabels, Set.of());
    }

    private static PageModel modelWithContinueRequested(List<IssueCard> cards, Set<Integer> continueRequested) {
        return model(cards, Optional.of(NOW.minusSeconds(30)), List.of(), Optional.empty(), Map.of(), Map.of(),
                continueRequested);
    }

    private static PageModel model(List<IssueCard> cards, Optional<Instant> lastCheckAt,
            List<UsageWindow> usageWindows, Optional<Instant> phasesResumeAt, Map<Integer, ContextUsage> contexts,
            Map<Integer, Set<String>> rememberedLabels, Set<Integer> continueRequested) {
        return model(cards, lastCheckAt, usageWindows, phasesResumeAt, contexts, rememberedLabels, continueRequested,
                Map.of(), true);
    }

    private static PageModel modelWithWarning(List<IssueCard> cards, String warning) {
        return model(cards, Optional.of(NOW.minusSeconds(30)), List.of(), Optional.empty(), Map.of(), Map.of(),
                Set.of(), Map.of(), true, Optional.of(warning));
    }

    private static PageModel modelWithEnterPlaces(List<IssueCard> cards, Map<Integer, LivePlace> enterPlaces) {
        return model(cards, Optional.of(NOW.minusSeconds(30)), List.of(), Optional.empty(), Map.of(),
                Map.of(12, Set.of("factory:enter")), Set.of(), enterPlaces, true);
    }

    private static PageModel modelForAnotherDevice(List<IssueCard> cards) {
        return model(cards, Optional.of(NOW.minusSeconds(30)), List.of(), Optional.empty(), Map.of(), Map.of(),
                Set.of(), Map.of(), false);
    }

    private static PageModel model(List<IssueCard> cards, Optional<Instant> lastCheckAt,
            List<UsageWindow> usageWindows, Optional<Instant> phasesResumeAt, Map<Integer, ContextUsage> contexts,
            Map<Integer, Set<String>> rememberedLabels, Set<Integer> continueRequested,
            Map<Integer, LivePlace> enterPlaces, boolean viewerOnThisMachine) {
        return model(cards, lastCheckAt, usageWindows, phasesResumeAt, contexts, rememberedLabels, continueRequested,
                enterPlaces, viewerOnThisMachine, Optional.empty());
    }

    private static PageModel model(List<IssueCard> cards, Optional<Instant> lastCheckAt,
            List<UsageWindow> usageWindows, Optional<Instant> phasesResumeAt, Map<Integer, ContextUsage> contexts,
            Map<Integer, Set<String>> rememberedLabels, Set<Integer> continueRequested,
            Map<Integer, LivePlace> enterPlaces, boolean viewerOnThisMachine, Optional<String> warning) {
        BoardSnapshot snapshot = new BoardSnapshot(NOW.minus(Duration.ofHours(2)), lastCheckAt, cards, 7);
        Map<Integer, Map<String, Integer>> limits = cards.stream()
                .collect(Collectors.toMap(IssueCard::issueNumber, card -> LIMITS, (first, second) -> first));
        Map<Integer, List<String>> reviewNames = cards.stream().collect(
                Collectors.toMap(IssueCard::issueNumber, card -> REVIEW_NAMES, (first, second) -> first));
        Set<Integer> inBlockTarget = cards.stream().filter(card -> card.record().state().equals("blocked"))
                .map(IssueCard::issueNumber).collect(Collectors.toSet());
        return new PageModel(snapshot, NOW, 2, 2, limits, reviewNames, inBlockTarget, findStops(cards), IsolationMode.SAME_USER, POLL_INTERVAL,
                usageWindows, phasesResumeAt, Optional.empty(), contexts, continueRequested, rememberedLabels, enterPlaces,
                "MeterianHQ/target", viewerOnThisMachine, true, warning, FactoryState.RUNNING, false,
                DEFAULT_COLUMNS, Optional.empty());
    }

    private static Map<Integer, WorkStop> findStops(List<IssueCard> cards) {
        Map<Integer, WorkStop> stops = new LinkedHashMap<>();
        for (IssueCard card : cards) {
            FACTS.findStop(card.record()).ifPresent(stop -> stops.put(card.issueNumber(), stop));
        }
        return stops;
    }

    private static PageModel withBudget(PageModel model, BudgetStatus budget) {
        return new PageModel(model.board(), model.renderedAt(), model.issuesInWork(), model.parallelLimit(),
                model.limits(), model.reviewNames(), model.inBlockTarget(), model.stops(), model.isolationMode(), model.pollInterval(),
                model.usageWindows(), model.phasesResumeAt(), Optional.of(budget), model.contexts(),
                model.continueRequested(), model.rememberedLabels(), model.enterPlaces(), model.repositoryFullName(),
                model.viewerOnThisMachine(), model.liveModeAvailable(), model.warning(), model.factoryState(),
                model.collectionPaused(), model.columns(), model.feature());
    }

    @Test
    void showsTheCostOfTodayInApiKeyMode() {
        PageModel model = withBudget(model(List.of(), Optional.of(NOW), List.of(), Optional.empty(), Map.of()),
                new BudgetStatus(new BigDecimal("4.123"), new BigDecimal("20")));

        String html = page.renderBoard(model);

        assertThat(html).contains("<div class=\"tile\"><span class=\"tile-label\">Cost today</span>"
                + "<span class=\"tile-value\">$4.12 of $20.00</span></div>");
    }

    private static PageModel withColumns(PageModel model, List<String> columns) {
        return new PageModel(model.board(), model.renderedAt(), model.issuesInWork(), model.parallelLimit(),
                model.limits(), model.reviewNames(), model.inBlockTarget(), model.stops(), model.isolationMode(), model.pollInterval(), model.usageWindows(),
                model.phasesResumeAt(), model.budget(), model.contexts(), model.continueRequested(), model.rememberedLabels(),
                model.enterPlaces(), model.repositoryFullName(), model.viewerOnThisMachine(), model.liveModeAvailable(),
                model.warning(), model.factoryState(),
                model.collectionPaused(), columns, model.feature());
    }

    private static PageModel withReviewNames(PageModel model, List<String> reviewNames) {
        Map<Integer, List<String>> namesByIssue = model.board().cards().stream()
                .collect(Collectors.toMap(IssueCard::issueNumber, card -> reviewNames));
        return new PageModel(model.board(), model.renderedAt(), model.issuesInWork(), model.parallelLimit(),
                model.limits(), namesByIssue, model.inBlockTarget(), model.stops(), model.isolationMode(), model.pollInterval(),
                model.usageWindows(), model.phasesResumeAt(), model.budget(), model.contexts(), model.continueRequested(),
                model.rememberedLabels(), model.enterPlaces(), model.repositoryFullName(),
                model.viewerOnThisMachine(), model.liveModeAvailable(), model.warning(), model.factoryState(),
                model.collectionPaused(), model.columns(), model.feature());
    }

    private static PageModel withFactoryState(PageModel model, FactoryState factoryState) {
        return new PageModel(model.board(), model.renderedAt(), model.issuesInWork(), model.parallelLimit(),
                model.limits(), model.reviewNames(), model.inBlockTarget(), model.stops(), model.isolationMode(), model.pollInterval(), model.usageWindows(),
                model.phasesResumeAt(), model.budget(), model.contexts(), model.continueRequested(), model.rememberedLabels(),
                model.enterPlaces(), model.repositoryFullName(), model.viewerOnThisMachine(), model.liveModeAvailable(),
                model.warning(), factoryState, model.collectionPaused(), model.columns(), model.feature());
    }

    private static PageModel withPausedCollection(PageModel model) {
        return new PageModel(model.board(), model.renderedAt(), model.issuesInWork(), model.parallelLimit(),
                model.limits(), model.reviewNames(), model.inBlockTarget(), model.stops(), model.isolationMode(), model.pollInterval(),
                model.usageWindows(), model.phasesResumeAt(), model.budget(), model.contexts(),
                model.continueRequested(), model.rememberedLabels(), model.enterPlaces(), model.repositoryFullName(),
                model.viewerOnThisMachine(), model.liveModeAvailable(), model.warning(),
                model.factoryState(), true, model.columns(), model.feature());
    }

    private static final List<String> REVIEW_NAMES = List.of("correctness", "security", "architecture", "quality");
    private static final List<String> DEFAULT_COLUMNS = List.of("queued", "in-progress", "in-review", "done");
    private static final IssueDefinitionFacts FACTS =
            new IssueDefinitionFacts(DefinitionLookup.builtInOnly(BuiltInDefinition.load()));
    private static final Map<String, Integer> LIMITS = createLimits();

    private static Map<String, Integer> createLimits() {
        Map<String, Integer> limits = new LinkedHashMap<>();
        limits.put("implement", 3);
        limits.put("review", 10);
        return limits;
    }

    private static IssueCard cardWithLabel(IssueRecord record, String label) {
        return new IssueCard(record.issueNumber(), "Title", Set.of("factory", label), record, Optional.empty());
    }

    private static String requestLine(String sentence) {
        return "<p class=\"request\">" + sentence + "</p>";
    }

    private static String columnName(String name) {
        return "<span class=\"column-name\">" + name + "</span>";
    }

    private static String tile(String label, String value) {
        return "<div class=\"tile\"><span class=\"tile-label\">" + label + "</span><span class=\"tile-value\">"
                + value + "</span></div>";
    }

    @Test
    void showsTheWarningOfTheDefinition() {
        String warning = "The .factory of 1234567 does not load: factory.yaml: <bad> key. "
                + "The factory keeps the version 89abcde.";

        String html = page.renderBoard(modelWithWarning(List.of(), warning));

        assertThat(html).contains("<p class=\"warning\">" + Html.escape(warning) + "</p>");
        assertThat(html).doesNotContain("<bad>");
    }

    @Test
    void showsNoDefinitionWarningWithoutAWarning() {
        assertThat(page.renderBoard(model(List.of()))).doesNotContain("class=\"warning\"");
    }

    private static PageModel withFeature(PageModel model, FeatureTarget feature) {
        return new PageModel(model.board(), model.renderedAt(), model.issuesInWork(), model.parallelLimit(),
                model.limits(), model.reviewNames(), model.inBlockTarget(), model.stops(), model.isolationMode(), model.pollInterval(),
                model.usageWindows(), model.phasesResumeAt(), model.budget(), model.contexts(),
                model.continueRequested(), model.rememberedLabels(), model.enterPlaces(), model.repositoryFullName(),
                model.viewerOnThisMachine(), model.liveModeAvailable(), model.warning(), model.factoryState(),
                model.collectionPaused(), model.columns(), Optional.of(feature));
    }

    @Test
    void showsTheFeature() {
        PageModel model = withFeature(model(List.of()), new FeatureTarget(170, "feature/isolation"));

        String html = page.renderBoard(model);

        assertThat(html).contains("<span class=\"feature\">Feature #170, branch feature/isolation</span>");
    }

    @Test
    void theTitleOfTheTabHasTheNumberOfTheFeature() {
        PageModel model = withFeature(model(List.of()), new FeatureTarget(170, "feature/isolation"));

        assertThat(page.renderPage(model)).contains("<title>Factory, feature #170</title>");
        assertThat(page.renderPage(model(List.of()))).contains("<title>Factory</title>");
    }

    @Test
    void escapesTheBranchOfTheFeature() {
        PageModel model = withFeature(model(List.of()), new FeatureTarget(170, "feature/<bad>"));

        String html = page.renderBoard(model);

        assertThat(html).contains("branch " + Html.escape("feature/<bad>") + "</span>").doesNotContain("<bad>");
    }

    @Test
    void showsNoFeatureInANormalFactory() {
        assertThat(page.renderBoard(model(List.of()))).doesNotContain("class=\"feature\"");
    }

    @Test
    void escapesTheTitleTheNoteAndTheReason() {
        IssueRecord record = waitsForApproval(12)
                .withNewestNote("\"><img src=x onerror=alert(1)>");

        String html = page.renderBoard(model(List.of(card(record, "<script>alert(1)</script>"))));

        assertThat(html).doesNotContain("<script").doesNotContain("<img");
        assertThat(html).contains("&lt;script&gt;alert(1)&lt;/script&gt;");
        assertThat(html).contains("<p class=\"reason\">&quot;&gt;&lt;img src=x onerror=alert(1)&gt;</p>");
    }

    @Test
    void aLinkThatIsNotRemoteControlIsText() {
        String html = page.renderBoard(model(List.of(card(liveRecord(12, "javascript:alert(1)")))));

        assertThat(html).doesNotContain("href=\"javascript:");
        assertThat(html).contains("javascript:alert(1)");
    }

    @Test
    void aLinkWithMoreTextAfterThePatternIsText() {
        String html = page.renderBoard(model(List.of(card(liveRecord(12, LINK + "\"><b>x")))));

        assertThat(html).doesNotContain("href=\"" + LINK);
        assertThat(html).doesNotContain("<b>");
    }

    @Test
    void aWaitingCardShowsTheReasonAndTheLink() {
        String html = page.renderBoard(model(List.of(card(liveRecord(12, LINK)))));

        assertThat(html).contains("class=\"card stopped stop-live\"");
        assertThat(html).contains("<p class=\"reason\">The agent has a question.</p>");
        assertThat(html).contains("<div class=\"live-box\"><p class=\"live-title\">Live conversation open</p>");
        assertThat(html).contains("<a href=\"" + LINK + "\" target=\"_blank\" rel=\"noopener noreferrer\"");
    }

    @Test
    void theEnterButtonsAreOneGroupWithTooltips() {
        IssueRecord record = waitsForApproval(12);

        String html = page.renderBoard(model(List.of(card(record))));

        assertThat(html).contains("<div class=\"enter-group\">");
        assertThat(html).contains("<form method=\"post\" action=\"/issues/12/enter-browser\" data-key=\"enter-browser\""
                + " target=\"_blank\">");
        assertThat(html).contains("data-tip=\"" + PageAction.ENTER_TERMINAL.tooltip() + "\"",
                "data-tip=\"" + PageAction.ENTER_BROWSER.tooltip() + "\"");
        assertThat(html).contains("aria-label=\"Browser. " + PageAction.ENTER_BROWSER.tooltip() + "\"");
        assertThat(html).containsSubsequence("/approve", "/block", "class=\"enter-group\"", "/enter-terminal",
                "/enter-browser");
        assertThat(html).doesNotContain("/enter-phone").doesNotContain("Phone");
        assertThat(html).doesNotContain("\u2197").doesNotContain("class=\"icon\"");
    }

    @Test
    void withoutTheLiveModeTheCardHasNoEnterButton() {
        PageModel model = withoutTheLiveMode(model(List.of(card(waitsForApproval(12)))));

        String html = page.renderBoard(model);

        assertThat(html).contains("/issues/12/approve", "/issues/12/block");
        assertThat(html).doesNotContain("/enter-terminal").doesNotContain("/enter-browser")
                .doesNotContain("enter-group").doesNotContain(">Terminal<").doesNotContain(">Browser<");
    }

    @Test
    void theOtherButtonsKeepTheirPlaceWhenTheEnterButtonsCome() {
        IssueCard card = card(waitsForApproval(12));
        String htmlWithoutEnter = page.renderBoard(withoutTheLiveMode(model(List.of(card))));
        String htmlWithEnter = page.renderBoard(model(List.of(card)));

        String otherButtons = findActionsContent(htmlWithoutEnter);

        assertThat(otherButtons).contains("/issues/12/block");
        assertThat(htmlWithEnter).contains("<div class=\"actions\">" + otherButtons + "<div class=\"enter-group\">");
    }

    private static String findActionsContent(String html) {
        String actionsStart = "<div class=\"actions\">";
        int contentStart = html.indexOf(actionsStart) + actionsStart.length();
        return html.substring(contentStart, html.indexOf("</div>", contentStart));
    }

    @Test
    void withoutTheLiveModeTheCardHasNoOpenTerminalButton() {
        PageModel model = withoutTheLiveMode(model(List.of(card(liveRecord(12, LINK)))));

        String html = page.renderBoard(model);

        assertThat(html).doesNotContain("/open-terminal").doesNotContain(">Terminal<");
    }

    private static PageModel withoutTheLiveMode(PageModel model) {
        return new PageModel(model.board(), model.renderedAt(), model.issuesInWork(), model.parallelLimit(),
                model.limits(), model.reviewNames(), model.inBlockTarget(), model.stops(), model.isolationMode(), model.pollInterval(),
                model.usageWindows(), model.phasesResumeAt(), model.budget(), model.contexts(),
                model.continueRequested(), model.rememberedLabels(), model.enterPlaces(), model.repositoryFullName(),
                model.viewerOnThisMachine(), false, model.warning(), model.factoryState(),
                model.collectionPaused(), model.columns(), model.feature());
    }

    @Test
    void anotherDeviceHasNoTerminalButton() {
        IssueRecord waiting = waitsForApproval(12);

        String html = page.renderBoard(modelForAnotherDevice(List.of(card(waiting), card(liveRecord(13, LINK)))));

        assertThat(html).contains("/issues/12/enter-browser", LINK);
        assertThat(html).doesNotContain("/enter-terminal").doesNotContain("/open-terminal");
    }

    @Test
    void theLiveBoxMarksTheChosenPlace() {
        String html = page.renderBoard(model(List.of(card(liveRecord(12, LINK, LivePlace.BROWSER)))));

        assertThat(html).contains("<p class=\"open-label\">You opened it in a tab of this browser."
                + " Open it again or somewhere else:</p>");
        assertThat(html).contains("<a href=\"" + LINK + NEW_TAB.substring(0, NEW_TAB.length() - 1)
                + " class=\"current\"");
        assertThat(html).containsSubsequence("<div class=\"open-group\">", "/issues/12/open-terminal", LINK);
        assertThat(html).doesNotContain("send-to-phone");
        assertThat(html).containsOnlyOnce("class=\"current\"").doesNotContain("class=\"icon\"");
    }

    @Test
    void theLiveBoxMarksTheTerminalAsTheChosenPlace() {
        String html = page.renderBoard(model(List.of(card(liveRecord(12, LINK, LivePlace.TERMINAL)))));

        assertThat(html).contains("You opened it in a terminal on this machine.");
        assertThat(html).containsSubsequence("/issues/12/open-terminal", "<button class=\"current\"", LINK);
        assertThat(html).containsOnlyOnce("class=\"current\"");
    }

    @Test
    void theLiveBoxHasNoBrowserLinkForAWrongLink() {
        String html = page.renderBoard(model(List.of(card(liveRecord(12, "javascript:alert(1)")))));

        assertThat(html).contains("The link is in a comment of the issue on GitHub.");
        assertThat(html).doesNotContain("href=\"javascript").doesNotContain("Browser</a>");
        assertThat(html).contains("javascript:alert(1)");
    }

    @Test
    void anEnterShowsOnlyTheLineOfTheChosenPlace() {
        IssueRecord record = waitsForApproval(12);
        List<IssueCard> cards = List.of(cardWithLabel(record, "factory:enter"));

        String chosen = page.renderBoard(modelWithEnterPlaces(cards, Map.of(12, LivePlace.TERMINAL)));
        String withoutPlace = page.renderBoard(modelWithEnterPlaces(cards, Map.of()));

        assertThat(chosen).containsOnlyOnce("class=\"request\"")
                .contains(requestLine(PageAction.ENTER_TERMINAL.requestSentence().orElseThrow()));
        assertThat(withoutPlace).doesNotContain("class=\"request\"");
    }

    @Test
    void aStoppedCardHasTheBadgeOfItsReason() {
        List<IssueCard> cards = List.of(card(waitsForApproval(3)), card(liveRecord(4, LINK)),
                card(record(5, "blocked")));

        String html = page.renderBoard(model(cards));

        assertThat(html).containsSubsequence(
                "<article class=\"card stopped stop-waiting\" data-key=\"3\">", badge("Waits for you"),
                "<article class=\"card stopped stop-live\" data-key=\"4\">", badge("Live"),
                "<article class=\"card stopped stop-blocked\" data-key=\"5\">", badge("Blocked"));
    }

    private static String badge(String text) {
        return "<span class=\"badge\">" + text + "</span>";
    }

    @Test
    void aCardThatIsNotStoppedHasNoBadge() {
        String html = page.renderBoard(model(List.of(card(record(6, "done")), card(record(7, "implement")))));

        assertThat(html).contains("<article class=\"card\" data-key=\"6\">", "<article class=\"card\" data-key=\"7\">")
                .doesNotContain("class=\"badge\"");
    }

    @Test
    void aStoppedCardShowsTheStateWhereItsWorkStoppedAndTheReason() {
        IssueRecord blocked = RecordStates.move(record(5, "review"), "blocked").withNewestNote("The limit is reached.");

        String html = page.renderBoard(model(List.of(card(blocked))));

        assertThat(html).contains("<span class=\"phase\">review</span>", "<p class=\"reason\">The limit is reached.</p>")
                .doesNotContain("class=\"note\"");
    }

    @Test
    void aStoppedCardStaysInTheColumnOfItsWorkAndGoesToTheTop() {
        IssueRecord waitsAfterTheReviews = RecordStates.move(record(8, "merge"), "waits-for-approval");
        List<IssueCard> cards = List.of(card(record(3, "done")), card(record(9, "blocked")),
                card(record(5, "prepare")), card(record(6, "review")), card(record(7, "implement")),
                card(waitsAfterTheReviews));

        String html = page.renderBoard(model(cards));

        assertThat(html).containsSubsequence(columnName("Queued"), "#5 ", columnName("In progress"), "#9 ", "#7 ",
                columnName("In review"), "#8 ", "#6 ", columnName("Done"), "#3 ");
        assertThat(html).doesNotContain(columnName("Waits for you")).doesNotContain(columnName("Blocked"));
    }

    @Test
    void theHeaderShowsTheTotalsOfTheStoppedCards() {
        List<IssueCard> cards = List.of(card(waitsForApproval(3)), card(waitsForApproval(4)),
                card(liveRecord(5, LINK)), card(record(6, "blocked")));

        assertThat(page.renderBoard(model(cards)))
                .contains(tile("Stopped cards", "2 wait for you, 1 live, 1 blocked"));
        assertThat(page.renderBoard(model(List.of(card(waitsForApproval(3))))))
                .contains(tile("Stopped cards", "1 waits for you"));
        assertThat(page.renderBoard(model(List.of()))).contains(tile("Stopped cards", "none"));
    }

    @Test
    void aBlockWithoutADefinitionShowsTheBadgeAndCountsInTheTotal() {
        IssueCard blocked = card(RecordStates.blockWithoutDefinition(record(9, "implement")));

        String html = page.renderBoard(model(List.of(blocked)));

        assertThat(html).containsSubsequence(columnName("In progress"), "<span class=\"badge\">Blocked</span>", "#9 ",
                columnName("In review"));
        assertThat(html).contains(tile("Stopped cards", "1 blocked"));
    }

    @Test
    void showsTheColumnsInTheOrderOfTheDefinition() {
        PageModel model = withColumns(model(List.of(card(record(5, "prepare")))),
                List.of("queued", "doing", "needs-me", "done"));

        String html = page.renderBoard(model);

        assertThat(html).containsSubsequence(columnName("Queued"), columnName("Doing"), columnName("Needs me"),
                columnName("Done"));
        assertThat(html).contains("class=\"column status-needs-me\"").doesNotContain("In progress");
    }

    @Test
    void showsACardOfAnUnknownColumnInAnExtraColumn() {
        IssueCard later = card(record(9, "prepare").withMove("oldstate", Optional.of(ActionType.BUILD), "old-column"));
        PageModel model = withColumns(model(List.of(later, card(record(4, "prepare")))),
                List.of("queued", "done"));

        String html = page.renderBoard(model);

        assertThat(html).containsSubsequence(columnName("Queued"), columnName("Done"), columnName("Old column"));
    }

    @Test
    void eachColumnShowsItsStatusAndTheNumberOfCards() {
        List<IssueCard> cards = List.of(card(record(5, "prepare")), card(record(6, "prepare")));

        String html = page.renderBoard(model(cards));

        assertThat(html).contains("<section class=\"column status-queued\" data-key=\"queued\"><h2>"
                + columnName("Queued") + "<span class=\"count\">2</span></h2>");
        assertThat(html).contains("<section class=\"column status-in-review\" data-key=\"in-review\"><h2>"
                + columnName("In review")
                + "<span class=\"count\">0</span></h2><div class=\"cards\"><p class=\"empty\">No issues</p></div>");
    }

    @Test
    void eachColumnAndEachCardHasAKeyForTheUpdatesOfThePage() {
        PageModel model = withColumns(model(List.of(card(record(5, "prepare")))), List.of("queued", "a&b"));

        String html = page.renderBoard(model);

        assertThat(html).contains("<section class=\"column status-queued\" data-key=\"queued\">",
                "data-key=\"a&amp;b\"", "<article class=\"card\" data-key=\"5\">");
    }

    @Test
    void eachFormHasTheKeyOfItsAction() {
        String html = page.renderBoard(model(List.of(card(waitsForApproval(12)))));

        assertThat(html).contains("action=\"/issues/12/approve\" data-key=\"approve\"",
                "action=\"/issues/12/block\" data-key=\"block\"", "action=\"/factory/stop\" data-key=\"factory-stop\"");
    }

    @Test
    void sortsTheCardsByNumberAndTheDoneCardsNewestFirst() {
        IssueCard olderDone = new IssueCard(20, "Older", Set.of(), record(20, "done"),
                Optional.of(NOW.minus(Duration.ofDays(2))));
        IssueCard newerDone = new IssueCard(10, "Newer", Set.of(), record(10, "done"),
                Optional.of(NOW.minus(Duration.ofDays(1))));
        List<IssueCard> cards = List.of(card(record(9, "prepare")), card(record(2, "prepare")),
                olderDone, newerDone);

        String html = page.renderBoard(model(cards));

        assertThat(html).containsSubsequence("#2 ", "#9 ", "#10 ", "Done on 2026-11-01", "#20 ", "Done on 2026-10-31");
    }

    @Test
    void showsTheContextAsAPercent() {
        PageModel model = model(List.of(card(record(12, "implement"))), Optional.of(NOW), List.of(),
                Optional.empty(), Map.of(12, new ContextUsage(620_000, 1_000_000)));

        String html = page.renderBoard(model);

        assertThat(html).contains("<meter min=\"0\" max=\"100\" value=\"62\">");
        assertThat(html).contains("<span class=\"context-value\">62%</span>");
        assertThat(html).doesNotContain("style=");
    }

    @Test
    void rendersTheReviewNamesOfTheDefinition() {
        IssueRecord record = record(12, "review").withReview("style", Verdict.APPROVE);
        PageModel model = model(List.of(card(record, "Fix the parser")));

        String html = page.renderBoard(withReviewNames(model, List.of("style", "code-quality")));

        assertThat(html).contains("<li class=\"review positive\" title=\"Style: positive\"><a href=\"/reviews/12#review-style" + NEW_TAB + "Style</a></li>",
                "<li class=\"review none\" title=\"Code-quality: —\"><a href=\"/reviews/12#review-code-quality" + NEW_TAB + "Code-quality</a></li>");
        assertThat(html).doesNotContain(">Correctness</li>");
    }

    @Test
    void showsTheCardDetails() {
        IssueRecord record = record(12, "review")
                .withReview("correctness", Verdict.APPROVE)
                .withReview("security", Verdict.REJECT)
                .withEntryCounted("implement")
                .withRisk(RiskLevel.LOW, true, List.of("It <changes> the login."))
                .withPullRequest(40)
                .withNote("First note.")
                .withNote("Newest note.");

        String html = page.renderBoard(model(List.of(card(record, "Fix the parser"))));

        assertThat(html).contains(
                "<a href=\"https://github.com/MeterianHQ/target/issues/12" + NEW_TAB + "#12 Fix the parser</a>");
        assertThat(html).contains("<span class=\"phase\">review</span>");
        assertThat(html).contains("<li class=\"review positive\" title=\"Correctness: positive\"><a href=\"/reviews/12#review-correctness" + NEW_TAB + "Correctness</a></li>",
                "<li class=\"review negative\" title=\"Security: negative\"><a href=\"/reviews/12#review-security" + NEW_TAB + "Security</a></li>",
                "<li class=\"review none\" title=\"Architecture: —\"><a href=\"/reviews/12#review-architecture" + NEW_TAB + "Architecture</a></li>",
                "<li class=\"review none\" title=\"Quality: —\"><a href=\"/reviews/12#review-quality" + NEW_TAB + "Quality</a></li>");
        assertThat(html).contains("<p class=\"entries\" title=\"Entries into each state with a limit\">implement 1/3, review 0/10</p>")
                .doesNotContain("<dt>Entries</dt>", "<dt>Risk</dt>");
        assertThat(html).contains(
                "<a href=\"https://github.com/MeterianHQ/target/pull/40" + NEW_TAB + "Pull request #40</a>");
        assertThat(html).contains("Newest note.").doesNotContain("First note.");
        assertThat(html).contains("<p class=\"risk-line risk-low\">Risk: low, small</p>");
    }

    @Test
    void showsTheRiskLineWithoutTheReasonsOfTheRiskCheck() {
        IssueRecord record = record(12, "merge").withRisk(RiskLevel.LOW, false,
                List.of("Size: 3 files, 122 insertions and 13 deletions.", "Tests: new tests cover the delete."));

        String html = page.renderBoard(model(List.of(card(record, "Fix the parser"))));

        assertThat(html).contains("<p class=\"risk-line risk-low\">Risk: low, not small</p>")
                .doesNotContain("risk-reasons", "Size: 3 files", "Tests: new tests cover the delete.");
    }

    @Test
    void showsNoRiskLineBeforeTheRiskCheck() {
        String html = page.renderBoard(model(List.of(card(record(12, "review"), "Fix the parser"))));

        assertThat(html).contains("<p class=\"entries\"").doesNotContain("risk-line");
    }

    @Test
    void showsOnlyThePossibleButtons() {
        IssueRecord record = waitsForApproval(12);

        String html = page.renderBoard(model(List.of(card(record))));

        String state = "<input type=\"hidden\" name=\"state\" value=\"" + CardFingerprint.of(card(record)) + "\">";
        assertThat(html).contains(
                "<form method=\"post\" action=\"/issues/12/approve\" data-key=\"approve\">" + state
                        + "<button>Approve</button></form>");
        assertThat(html).contains("<form method=\"post\" action=\"/issues/12/enter-browser\" data-key=\"enter-browser\""
                + " target=\"_blank\">" + state + "<button");
        assertThat(html).contains("action=\"/issues/12/block\"").contains("<button>Block</button>");
        assertThat(html).doesNotContain("/issues/12/continue").doesNotContain("<button>Continue</button>");
    }

    @Test
    void aLabelThatThePageDidNotRequestShowsTheButton() {
        IssueRecord record = waitsForApproval(12);
        IssueCard card = new IssueCard(12, "Title", Set.of("factory", "factory:approve"), record, Optional.empty());

        String html = page.renderBoard(model(List.of(card)));

        assertThat(html).contains("action=\"/issues/12/approve\"").doesNotContain("class=\"request\"");
    }

    @Test
    void anApproveRequestReplacesTheReasonOfTheWait() {
        IssueRecord record = waitsForApproval(12);

        String html = page.renderBoard(modelWithRememberedLabels(List.of(cardWithLabel(record, "factory:approve")),
                Map.of(12, Set.of("factory:approve"))));

        assertThat(html).contains(requestLine("Approval sent. The worker takes it in a few seconds."))
                .doesNotContain("class=\"reason\"");
    }

    @Test
    void aCardWithASentRequestIsSuspendedWithAllButtonsDisabled() {
        IssueRecord record = waitsForApproval(12);

        String html = page.renderBoard(modelWithRememberedLabels(List.of(cardWithLabel(record, "factory:approve")),
                Map.of(12, Set.of("factory:approve"))));

        String cardHtml = html.substring(html.indexOf("<article"), html.indexOf("</article>"));
        assertThat(cardHtml).startsWith("<article class=\"card stopped stop-waiting pending\" data-key=\"12\">")
                .contains("<button disabled>Block</button>", "action=\"/issues/12/enter-terminal\"")
                .doesNotContainPattern("<button(?![^>]*disabled)[^>]*>");
    }

    @Test
    void aCardWithoutASentRequestHasActiveButtons() {
        String html = page.renderBoard(model(List.of(card(waitsForApproval(12)))));

        assertThat(html).contains("<article class=\"card stopped stop-waiting\" data-key=\"12\">", "<button>Approve</button>")
                .doesNotContain("pending", "disabled");
    }

    @Test
    void anApproveRequestEndsWhenTheIssueNoLongerWaitsForTheApproval() {
        IssueRecord record = record(12, "merge");

        String html = page.renderBoard(modelWithRememberedLabels(List.of(cardWithLabel(record, "factory:approve")),
                Map.of(12, Set.of("factory:approve"))));

        assertThat(html).doesNotContain("class=\"request\"");
    }

    @Test
    void anEnterRequestShowsThatTheConversationOpensSoon() {
        IssueRecord record = waitsForApproval(12);

        String html = page.renderBoard(modelWithEnterPlaces(List.of(cardWithLabel(record, "factory:enter")),
                Map.of(12, LivePlace.BROWSER)));

        assertThat(html).contains(requestLine("Enter sent. The worker stops the current action, and the new tab opens"
                + " the conversation in a few seconds."));
    }

    @Test
    void anEnterFromGitHubShowsThatTheLinkGoesToAComment() {
        IssueRecord record = waitsForApproval(12);

        String html = page.renderBoard(modelWithEnterPlaces(List.of(cardWithLabel(record, "factory:enter")),
                Map.of(12, LivePlace.GITHUB_COMMENT)));

        assertThat(html).containsOnlyOnce("class=\"request\"").contains(requestLine("Enter received. The worker stops"
                + " the current action, and the link goes to a comment of the issue in a few seconds."));
    }

    @Test
    void anEnterRequestEndsWhenTheLinkIsOnTheCard() {
        String html = page.renderBoard(modelWithRememberedLabels(
                List.of(cardWithLabel(liveRecord(12, LINK), "factory:enter")), Map.of(12, Set.of("factory:enter"))));

        assertThat(html).doesNotContain("class=\"request\"");
    }

    @Test
    void aBlockRequestShowsThatTheWorkerStopsTheIssueSoon() {
        IssueRecord record = record(12, "implement");

        String html = page.renderBoard(modelWithRememberedLabels(List.of(cardWithLabel(record, "factory:block")),
                Map.of(12, Set.of("factory:block"))));

        assertThat(html).contains(requestLine("Block sent. The worker stops the issue in a few seconds."));
    }

    @Test
    void aRunningFactoryShowsItsStateAndAStopButtonAtTheEndOfTheHeader() {
        String html = page.renderBoard(model(List.of()));

        assertThat(html).contains("<div class=\"factory-state state-running\">"
                        + "<span class=\"factory-state-value\">Running</span>"
                        + "<form method=\"post\" action=\"/factory/stop\" data-key=\"factory-stop\">"
                        + "<button>Stop</button></form></div>"
                        + "</div></header>");
        assertThat(html).doesNotContain("/factory/start").doesNotContain("The factory is");
    }

    @Test
    void aStoppingFactoryHasAStartButtonAndANotice() {
        String html = page.renderBoard(withFactoryState(model(List.of()), FactoryState.STOPPING));

        assertThat(html).contains("<span class=\"factory-state-value\">Stopping</span>")
                .contains("<div class=\"factory-state state-stopping\">")
                .contains("<form method=\"post\" action=\"/factory/start\" data-key=\"factory-start\">"
                        + "<button>Start</button></form>")
                .contains("<p class=\"notice\">The factory is stopping. Each issue in work ends its current action, "
                        + "moves to the next state, and stops. No issue starts. "
                        + "New issues stay free for other factories.</p>");
        assertThat(html).doesNotContain("/factory/stop");
    }

    @Test
    void aStoppedFactoryHasAStartButtonAndANotice() {
        String html = page.renderBoard(withFactoryState(model(List.of()), FactoryState.STOPPED));

        assertThat(html).contains("<span class=\"factory-state-value\">Stopped</span>")
                .contains("<div class=\"factory-state state-stopped\">")
                .contains("<form method=\"post\" action=\"/factory/start\" data-key=\"factory-start\">"
                        + "<button>Start</button></form>")
                .contains("<p class=\"notice\">The factory is stopped. No issue starts or continues. "
                        + "New issues stay free for other factories.</p>");
    }

    private static final String PAUSED_NOTICE = "The collection of new issues is paused.";

    @Test
    void theCollectionShowsItsStateAndAPauseButtonBeforeTheFactoryState() {
        String html = page.renderBoard(model(List.of()));

        assertThat(html).contains("<div class=\"collection collection-on\">"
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

    @Test
    void aBlockedCardHasAStartAgainButtonThatAsksForAConfirm() {
        String html = page.renderBoard(model(List.of(card(record(12, "blocked")))));

        assertThat(html).contains(
                "<form method=\"post\" action=\"/issues/12/start-again\" data-key=\"start-again\""
                        + " class=\"confirm-start-again\" data-issue=\"12\">")
                .contains("<button>Start again</button>");
    }

    @Test
    void aCardThatIsNotBlockedHasNoStartAgainButton() {
        String html = page.renderBoard(model(List.of(card(record(12, "implement")))));

        assertThat(html).doesNotContain("/start-again");
    }

    @Test
    void aStartAgainRequestShowsItsLineAndHidesItsButton() {
        IssueRecord record = record(12, "blocked");

        String html = page.renderBoard(modelWithRememberedLabels(List.of(cardWithLabel(record, "factory:start-again")),
                Map.of(12, Set.of("factory:start-again"))));

        assertThat(html).contains(requestLine("Start again sent. The worker starts the issue again in a few seconds."));
        assertThat(html).doesNotContain("/start-again");
    }

    @Test
    void aStartAgainRequestEndsWhenTheIssueLeavesBlocked() {
        IssueRecord record = record(12, "prepare");

        String html = page.renderBoard(modelWithRememberedLabels(List.of(cardWithLabel(record, "factory:start-again")),
                Map.of(12, Set.of("factory:start-again"))));

        assertThat(html).doesNotContain("class=\"request\"");
    }

    @Test
    void aBlockRequestEndsWhenTheIssueIsBlocked() {
        IssueRecord record = record(12, "blocked");

        String html = page.renderBoard(modelWithRememberedLabels(List.of(cardWithLabel(record, "factory:block")),
                Map.of(12, Set.of("factory:block"))));

        assertThat(html).doesNotContain("class=\"request\"");
    }

    @Test
    void aBlockRequestEndsWhenTheIssueIsDone() {
        IssueRecord record = record(12, "done");

        String html = page.renderBoard(modelWithRememberedLabels(List.of(cardWithLabel(record, "factory:block")),
                Map.of(12, Set.of("factory:block"))));

        assertThat(html).doesNotContain("class=\"request\"");
    }

    @Test
    void anEnterRequestEndsWhenTheIssueIsDone() {
        IssueRecord record = record(12, "done");

        String html = page.renderBoard(modelWithRememberedLabels(List.of(cardWithLabel(record, "factory:enter")),
                Map.of(12, Set.of("factory:enter"))));

        assertThat(html).doesNotContain("class=\"request\"");
    }

    @Test
    void aRememberedLabelThatIsNotOnTheCardShowsNoRequest() {
        IssueRecord record = waitsForApproval(12);

        String html = page.renderBoard(modelWithRememberedLabels(List.of(card(record)),
                Map.of(12, Set.of("factory:approve"))));

        assertThat(html).doesNotContain("class=\"request\"")
                .contains("<p class=\"reason\">" + NEEDS_APPROVAL_NOTE + "</p>");
    }

    @Test
    void aContinueRequestReplacesTheReasonOfTheWait() {
        String html = page.renderBoard(modelWithContinueRequested(List.of(card(liveRecord(12, LINK))), Set.of(12)));

        assertThat(html).contains(requestLine("Continue sent. The factory takes the issue back in a few seconds."))
                .doesNotContain("class=\"reason\"");
    }

    @Test
    void aContinueRequestWhileTheFactoryStopsTellsThatTheIssueContinuesAfterStart() {
        PageModel model = modelWithContinueRequested(List.of(card(liveRecord(12, LINK))), Set.of(12));

        for (FactoryState state : List.of(FactoryState.STOPPING, FactoryState.STOPPED)) {
            String html = page.renderBoard(withFactoryState(model, state));

            assertThat(html).contains(requestLine(
                    "Continue sent. The factory stops or is stopped, so the issue continues after you click Start."))
                    .doesNotContain("in a few seconds");
        }
    }

    @Test
    void aLabelThatThePageRequestedHidesTheButton() {
        IssueRecord record = waitsForApproval(12);
        IssueCard card = new IssueCard(12, "Title", Set.of("factory", "factory:approve"), record, Optional.empty());

        String html = page.renderBoard(modelWithRememberedLabels(List.of(card), Map.of(12, Set.of("factory:approve"))));

        assertThat(html).doesNotContain("action=\"/issues/12/approve\"").contains("action=\"/issues/12/block\"");
    }

    @Test
    void theBlockFormAsksForAConfirmWithoutAnInlineHandler() {
        String html = page.renderBoard(model(List.of(card(record(12, "implement")))));

        assertThat(html).contains(
                "<form method=\"post\" action=\"/issues/12/block\" data-key=\"block\" class=\"confirm-block\""
                        + " data-issue=\"12\">");
        assertThat(html).doesNotContain("onsubmit").doesNotContain("onclick");
    }

    @Test
    void showsTheHealthOfTheWorker() {
        String html = page.renderBoard(model(List.of()));

        assertThat(html).contains("<h1>RossumWorks</h1><span class=\"repository\">MeterianHQ/target</span>");
        assertThat(html).contains(tile("Worker runs since", "2026-11-02 09:00"));
        assertThat(html).contains(tile("Last GitHub check", "2026-11-02 10:59"));
        assertThat(html).contains(tile("Issues in work", "2 of 2"));
        assertThat(html).contains(tile("Isolation", "same-user"));
        assertThat(html).doesNotContain("class=\"warning\"");
    }

    @Test
    void warnsWhenTheLastCheckIsOld() {
        PageModel model = model(List.of(), Optional.of(NOW.minus(POLL_INTERVAL.multipliedBy(3)).minusSeconds(1)),
                List.of(), Optional.empty(), Map.of());

        String html = page.renderBoard(model);

        assertThat(html).contains("<p class=\"warning\">The last GitHub check is old.</p>");
    }

    @Test
    void showsEachUsageWindowWithItsTime() {
        List<UsageWindow> windows = List.of(
                new UsageWindow("seven_day", 0.37, NOW.plus(Duration.ofDays(3)), "allowed", NOW.minusSeconds(600)),
                new UsageWindow("five_hour", 0.954, NOW.plus(Duration.ofHours(1)), "allowed", NOW));
        PageModel model = model(List.of(), Optional.of(NOW), windows, Optional.of(NOW.plus(Duration.ofHours(1))),
                Map.of());

        String html = page.renderBoard(model);

        assertThat(html).containsSubsequence("<div class=\"tile usage\" title=\"Read at 2026-11-02 10:50\">"
                        + "<span class=\"tile-label\">Weekly usage</span>",
                "<meter min=\"0\" max=\"100\" low=\"70\" high=\"90\" optimum=\"0\" value=\"37\"></meter> 37%");
        assertThat(html).containsSubsequence("<div class=\"tile usage\" title=\"Read at 2026-11-02 11:00\">"
                        + "<span class=\"tile-label\">5-hour usage</span>", "value=\"95\"");
        assertThat(html).doesNotContain("tile-note");
        assertThat(html).contains("New phases start again at 2026-11-02 12:00.");
        assertThat(html).doesNotContain("$");
    }

    @Test
    void thePageWrapsTheBoardAndLinksOnlyItsOwnFiles() {
        PageModel model = model(List.of(card(record(12, "implement"))));

        String html = page.renderPage(model);

        assertThat(html).startsWith("<!DOCTYPE html>");
        assertThat(html).contains("<div id=\"board\">" + page.renderBoard(model) + "</div>");
        assertThat(html).contains("<link rel=\"stylesheet\" href=\"/page.css\">");
        assertThat(html).contains("<script src=\"/page.js\" defer></script>");
        assertThat(html).doesNotContain("style=").doesNotContain("<style");
    }

    @Test
    void theBoardHasTheConsoleButtonAndAnEmptyPanel() {
        String html = page.renderBoard(model(List.of()));

        assertThat(html).contains("<div class=\"controls\"><button type=\"button\" id=\"console-button\" "
                        + "class=\"console-button\" "
                        + "aria-expanded=\"false\" aria-controls=\"console\">Console</button>"
                        + "<div class=\"collection collection-on")
                .contains("<div class=\"workspace\"><main class=\"columns\">")
                .contains("<div id=\"console-content\" class=\"console-content\"></div></aside></div>")
                .contains("data-keep");
    }
}
