package com.meterian.factory.statistics;

import com.fasterxml.jackson.databind.JsonNode;
import com.meterian.factory.events.EventsFileReader;
import com.meterian.factory.state.ActionType;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.SortedMap;
import java.util.TreeMap;

/** Adds up the time and the cost of each action of each issue, from the log events of events.jsonl. */
public final class StatisticsReader {

    /** The cost events of an earlier version do not name their action. */
    static final String UNKNOWN_ACTION = "unknown";

    private final SortedMap<Integer, IssueStatistics> statisticsByIssue = new TreeMap<>();

    private StatisticsReader() {
    }

    /** @throws IOException when the file cannot be read */
    public static SortedMap<Integer, IssueStatistics> read(Path eventsFile) throws IOException {
        StatisticsReader statisticsReader = new StatisticsReader();
        new EventsFileReader(eventsFile).forEachEvent(statisticsReader::addEvent);
        return statisticsReader.statisticsByIssue;
    }

    private void addEvent(JsonNode event) {
        if (!event.path("issue").isInt()) {
            return;
        }
        Instant time = EventsFileReader.readTime(event);
        IssueStatistics issue = statisticsByIssue.computeIfAbsent(event.path("issue").asInt(),
                number -> new IssueStatistics(time));
        issue.recordEventTime(time);
        switch (event.path("type").asText()) {
            case "action-end" -> addRun(issue, event);
            case "cost" -> issue.addCost(event.path("action").asText(UNKNOWN_ACTION),
                    event.path("cost_usd").decimalValue());
            default -> { }
        }
    }

    private static void addRun(IssueStatistics issue, JsonNode event) {
        String action = event.path("action").asText(UNKNOWN_ACTION);
        if (!waitsForTheOwner(action)) {
            issue.addRun(action, Duration.ofSeconds(event.path("duration_s").asLong()));
        }
    }

    /** The duration of such an action is the time of its last run, not the time of the wait. */
    private static boolean waitsForTheOwner(String action) {
        return ActionType.findByYamlName(action).filter(ActionType::waitsForYou).isPresent();
    }
}
