package com.meterian.factory.statistics;

import com.meterian.factory.usage.DollarAmount;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SortedMap;

/** Formats the statistics as the lines of a text table. */
public final class StatisticsTable {

    private static final String ROW_FORMAT = "%-7s %-12s %5s %12s %10s %14s";
    private static final String NO_VALUE = "-";

    private StatisticsTable() {
    }

    public static List<String> format(SortedMap<Integer, IssueStatistics> statisticsByIssue) {
        List<String> lines = new ArrayList<>();
        lines.add(formatRow("Issue", "Action", "Runs", "Time", "Cost", "Elapsed"));
        ActionStatistics totalOfAllIssues = ActionStatistics.EMPTY;
        for (var entry : statisticsByIssue.entrySet()) {
            lines.addAll(formatIssue("#" + entry.getKey(), entry.getValue()));
            totalOfAllIssues = totalOfAllIssues.plus(entry.getValue().total());
        }
        lines.add(formatStatistics("All", "total", totalOfAllIssues, NO_VALUE));
        return lines;
    }

    private static List<String> formatIssue(String issueName, IssueStatistics issue) {
        List<String> lines = new ArrayList<>();
        issue.statisticsByAction().forEach((action, statistics) ->
                lines.add(formatStatistics(issueName, action, statistics, NO_VALUE)));
        lines.add(formatStatistics(issueName, "total", issue.total(), formatDuration(issue.elapsedTime())));
        return lines;
    }

    private static String formatStatistics(String issueName, String action, ActionStatistics statistics,
                                           String elapsedTime) {
        return formatRow(issueName, action, String.valueOf(statistics.runs()), formatDuration(statistics.time()),
                statistics.costUsd().map(DollarAmount::format).orElse(NO_VALUE), elapsedTime);
    }

    private static String formatRow(String... cells) {
        return String.format(Locale.ROOT, ROW_FORMAT, (Object[]) cells);
    }

    static String formatDuration(Duration duration) {
        if (duration.toHours() > 0) {
            return String.format(Locale.ROOT, "%dh %02dm %02ds", duration.toHours(), duration.toMinutesPart(),
                    duration.toSecondsPart());
        }
        if (duration.toMinutes() > 0) {
            return String.format(Locale.ROOT, "%dm %02ds", duration.toMinutes(), duration.toSecondsPart());
        }
        return duration.toSeconds() + "s";
    }
}
