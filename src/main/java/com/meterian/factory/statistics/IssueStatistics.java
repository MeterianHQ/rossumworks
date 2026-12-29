package com.meterian.factory.statistics;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** The statistics of one issue: its actions in the order of their first run, and its elapsed time. */
public final class IssueStatistics {

    private final Map<String, ActionStatistics> statisticsByAction = new LinkedHashMap<>();
    private final Instant firstEventTime;
    private Instant lastEventTime;

    IssueStatistics(Instant firstEventTime) {
        this.firstEventTime = firstEventTime;
        this.lastEventTime = firstEventTime;
    }

    void recordEventTime(Instant time) {
        lastEventTime = time;
    }

    void addRun(String action, Duration duration) {
        statisticsByAction.put(action, findAction(action).withRun(duration));
    }

    void addCost(String action, BigDecimal cost) {
        statisticsByAction.put(action, findAction(action).withCost(cost));
    }

    private ActionStatistics findAction(String action) {
        return statisticsByAction.getOrDefault(action, ActionStatistics.EMPTY);
    }

    public Map<String, ActionStatistics> statisticsByAction() {
        return Collections.unmodifiableMap(statisticsByAction);
    }

    public ActionStatistics total() {
        return statisticsByAction.values().stream().reduce(ActionStatistics.EMPTY, ActionStatistics::plus);
    }

    /** The time from the first to the last log event of the issue. It includes the waits. */
    public Duration elapsedTime() {
        return Duration.between(firstEventTime, lastEventTime);
    }
}
