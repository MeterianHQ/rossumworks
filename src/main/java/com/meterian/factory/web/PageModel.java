package com.meterian.factory.web;

import com.meterian.factory.agent.ContextUsage;
import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.board.BoardSnapshot;
import com.meterian.factory.board.FactoryState;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.state.LivePlace;
import com.meterian.factory.usage.BudgetStatus;
import com.meterian.factory.workflow.WorkStop;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * All the values that the page shows. The page reads them from memory and from local files only.
 *
 * @param limits            the limits of the states of each card, by issue number, from the definition of its record
 * @param reviewNames       the names of the reviews of each card, by issue number, from the definition of its record
 * @param inBlockTarget     the issues whose state is the block target of the definition of their record
 * @param stops             the stop of the work of each stopped card, by issue number
 * @param phasesResumeAt    the end of the wait of the guard, for the usage windows or for the daily budget
 * @param liveModeAvailable false in API key mode: the page then shows no live mode button
 * @param warning           the reason why the feature is not open, or why the definition does not load
 * @param factoryState      the state of the whole factory: running, stopping, or stopped
 * @param collectionPaused  true when the owner paused the collection of new issues
 * @param budget            the cost of today and the daily budget, only in API key mode
 * @param columns           the columns of the page: queued, then one column for each stage of the newest good definition
 * @param feature           the feature issue and the feature branch; empty in a normal factory
 */
public record PageModel(
        BoardSnapshot board,
        Instant renderedAt,
        int issuesInWork,
        int parallelLimit,
        Map<Integer, Map<String, Integer>> limits,
        Map<Integer, List<String>> reviewNames,
        Set<Integer> inBlockTarget,
        Map<Integer, WorkStop> stops,
        IsolationMode isolationMode,
        Duration pollInterval,
        List<UsageWindow> usageWindows,
        Optional<Instant> phasesResumeAt,
        Optional<BudgetStatus> budget,
        Map<Integer, ContextUsage> contexts,
        Set<Integer> continueRequested,
        Map<Integer, Set<String>> rememberedLabels,
        Map<Integer, LivePlace> enterPlaces,
        String repositoryFullName,
        boolean viewerOnThisMachine,
        boolean liveModeAvailable,
        Optional<String> warning,
        FactoryState factoryState,
        boolean collectionPaused,
        List<String> columns,
        Optional<FeatureTarget> feature) {

    public PageModel {
        limits = Map.copyOf(limits);
        reviewNames = Map.copyOf(reviewNames);
        inBlockTarget = Set.copyOf(inBlockTarget);
        stops = Map.copyOf(stops);
        usageWindows = List.copyOf(usageWindows);
        contexts = Map.copyOf(contexts);
        continueRequested = Set.copyOf(continueRequested);
        rememberedLabels = rememberedLabels.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
        enterPlaces = Map.copyOf(enterPlaces);
        columns = List.copyOf(columns);
    }

    /** The limit of each state with a limit, in the order of the workflow of the issue. */
    public Map<String, Integer> limitsOf(int issueNumber) {
        return limits.getOrDefault(issueNumber, Map.of());
    }

    /** The names of the reviews, in the order of the workflow of the issue. */
    public List<String> reviewNamesOf(int issueNumber) {
        return reviewNames.getOrDefault(issueNumber, List.of());
    }

    public boolean isInBlockTarget(int issueNumber) {
        return inBlockTarget.contains(issueNumber);
    }

    /** The stop of the work of the card. Empty when the card is not stopped. */
    public Optional<WorkStop> findStop(int issueNumber) {
        return Optional.ofNullable(stops.get(issueNumber));
    }

    /** One stage is one column. A stopped card stays in the column where its work stopped. */
    public String columnOf(IssueCard card) {
        return findStop(card.issueNumber()).map(WorkStop::stage).orElse(card.record().stage());
    }

    /** The labels that the page asked for on this issue. */
    public Set<String> findRememberedLabels(int issueNumber) {
        return rememberedLabels.getOrDefault(issueNumber, Set.of());
    }

    /** The place of the Enter button that the page sent on this issue, if the page remembers it. */
    public Optional<LivePlace> findEnterPlace(int issueNumber) {
        return Optional.ofNullable(enterPlaces.get(issueNumber));
    }
}
