package com.meterian.factory.web;

import com.meterian.factory.agent.ContextUsage;
import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.board.BoardSnapshot;
import com.meterian.factory.board.FactoryState;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.usage.BudgetStatus;
import com.meterian.factory.workflow.WorkStop;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Builds a page model for the tests of the header and of the pages. The page renders at NOW, in UTC. */
public final class PageModelBuilder {

    static final Instant NOW = Instant.parse("2026-11-02T10:00:00Z");
    static final Duration POLL_INTERVAL = Duration.ofSeconds(60);

    private Optional<Instant> lastCheckAt = Optional.of(NOW.minusSeconds(30));
    private int issuesInWork = 1;
    private Map<Integer, WorkStop> stops = Map.of();
    private List<UsageWindow> usageWindows = List.of();
    private Optional<Instant> phasesResumeAt = Optional.empty();
    private Optional<BudgetStatus> budget = Optional.empty();
    private Optional<String> warning = Optional.empty();
    private FactoryState factoryState = FactoryState.RUNNING;
    private boolean collectionPaused;
    private Optional<FeatureTarget> feature = Optional.empty();
    private String repositoryFullName = "MeterianHQ/target";
    private List<IssueCard> cards = List.of();
    private List<String> columns = List.of("queued", "in-progress", "in-review", "done");

    private Map<Integer, Map<String, Integer>> limits = Map.of();
    private Map<Integer, List<String>> reviewNames = Map.of();
    private Set<Integer> inBlockTarget = Set.of();
    private Map<Integer, ContextUsage> contexts = Map.of();
    private Map<Integer, Set<String>> rememberedLabels = Map.of();

    public PageModelBuilder limits(Map<Integer, Map<String, Integer>> limitsByIssue) {
        limits = limitsByIssue;
        return this;
    }

    public PageModelBuilder reviewNames(Map<Integer, List<String>> namesByIssue) {
        reviewNames = namesByIssue;
        return this;
    }

    public PageModelBuilder inBlockTarget(Integer... issueNumbers) {
        inBlockTarget = Set.of(issueNumbers);
        return this;
    }

    public PageModelBuilder contexts(Map<Integer, ContextUsage> contextsByIssue) {
        contexts = contextsByIssue;
        return this;
    }

    public PageModelBuilder rememberedLabels(Map<Integer, Set<String>> labelsByIssue) {
        rememberedLabels = labelsByIssue;
        return this;
    }

    PageModelBuilder lastCheckAt(Instant time) {
        lastCheckAt = Optional.of(time);
        return this;
    }

    PageModelBuilder noCheckYet() {
        lastCheckAt = Optional.empty();
        return this;
    }

    PageModelBuilder issuesInWork(int count) {
        issuesInWork = count;
        return this;
    }

    public PageModelBuilder stops(Map<Integer, WorkStop> workStops) {
        stops = workStops;
        return this;
    }

    PageModelBuilder usageWindows(UsageWindow... windows) {
        usageWindows = List.of(windows);
        return this;
    }

    PageModelBuilder phasesResumeAt(Instant time) {
        phasesResumeAt = Optional.of(time);
        return this;
    }

    PageModelBuilder budget(BudgetStatus status) {
        budget = Optional.of(status);
        return this;
    }

    PageModelBuilder warning(String text) {
        warning = Optional.of(text);
        return this;
    }

    public PageModelBuilder factoryState(FactoryState state) {
        factoryState = state;
        return this;
    }

    PageModelBuilder collectionPaused() {
        collectionPaused = true;
        return this;
    }

    PageModelBuilder feature(FeatureTarget target) {
        feature = Optional.of(target);
        return this;
    }

    PageModelBuilder repositoryFullName(String name) {
        repositoryFullName = name;
        return this;
    }

    public PageModelBuilder cards(IssueCard... issueCards) {
        cards = List.of(issueCards);
        return this;
    }

    public PageModelBuilder columns(String... names) {
        columns = List.of(names);
        return this;
    }

    public PageModel build() {
        BoardSnapshot board = new BoardSnapshot(NOW.minus(Duration.ofHours(2)), lastCheckAt, cards, 7);
        return new PageModel(board, NOW, issuesInWork, 2, limits, reviewNames, inBlockTarget, stops,
                IsolationMode.SAME_USER, POLL_INTERVAL, usageWindows, phasesResumeAt, budget, contexts, Set.of(),
                rememberedLabels, Map.of(), repositoryFullName, true, true, warning, factoryState, collectionPaused,
                columns, feature);
    }
}
