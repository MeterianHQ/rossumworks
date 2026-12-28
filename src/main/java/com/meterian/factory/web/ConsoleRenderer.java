package com.meterian.factory.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.meterian.factory.events.ConsoleLine;
import com.meterian.factory.events.ConsoleLines;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

/** Writes the HTML of the console of the board: one list item for each log event, the oldest first. */
public final class ConsoleRenderer {

    private static final Set<String> PROBLEM_RESULTS = Set.of("error", "blocked");
    private static final String SAFE_LINK_START = "https://";
    private static final String NO_CLASS = "";
    private static final String PROBLEM_CLASS = " console-problem";
    private static final String ATTENTION_CLASS = " console-attention";
    private static final String SUCCESS_CLASS = " console-success";

    private final ConsoleLines lines;
    private final ZoneId zone;
    private final Clock clock;
    private final DateTimeFormatter timeFormat;
    private final DateTimeFormatter dateAndTimeFormat;

    public ConsoleRenderer(ConsoleLines lines, ZoneId zone, Clock clock) {
        this.lines = lines;
        this.zone = zone;
        this.clock = clock;
        this.timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(zone);
        this.dateAndTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone);
    }

    public String render() {
        List<ConsoleLine> linesToShow = lines.snapshot();
        if (linesToShow.isEmpty()) {
            return "<p class=\"empty\">No events yet</p>";
        }
        StringBuilder html = new StringBuilder("<ol class=\"console-lines\">");
        linesToShow.forEach(line -> appendLine(html, line));
        return html.append("</ol>").toString();
    }

    /** The key lets page.js find the same line in the next list, so that the lines keep their place. */
    private void appendLine(StringBuilder html, ConsoleLine line) {
        html.append("<li class=\"console-line").append(findColorClass(line)).append("\" data-key=\"")
                .append(line.number()).append("\"><span class=\"console-time\">").append(formatTime(line.time()))
                .append("</span>");
        if (line.fields().has("issue")) {
            html.append(" <span class=\"console-issue\">#").append(line.fields().path("issue").asInt())
                    .append("</span>");
        }
        html.append("<span class=\"console-text\">").append(renderText(line)).append("</span></li>");
    }

    private static String findColorClass(ConsoleLine line) {
        JsonNode fields = line.fields();
        return switch (line.type()) {
            case WORKER -> NO_CLASS;
            case MOVE -> " status-" + Html.escape(readStage(fields));
            case ACTION_END -> PROBLEM_RESULTS.contains(fields.path("result").asText()) ? PROBLEM_CLASS : NO_CLASS;
            case PULL_REQUEST -> isMerged(fields) ? SUCCESS_CLASS : NO_CLASS;
            case BLOCKED -> PROBLEM_CLASS;
            case QUESTION, WAIT -> ATTENTION_CLASS;
        };
    }

    /** An earlier version of the worker wrote the stage as the field column. */
    private static String readStage(JsonNode fields) {
        return fields.has("stage") ? fields.path("stage").asText() : fields.path("column").asText();
    }

    private String renderText(ConsoleLine line) {
        JsonNode fields = line.fields();
        return switch (line.type()) {
            case WORKER -> Html.escape(describeWorker(fields));
            case MOVE -> Html.escape(describeMove(fields));
            case ACTION_END -> Html.escape(ActionEndText.describe(fields));
            case PULL_REQUEST -> renderPullRequest(fields);
            case BLOCKED -> Html.escape("Blocked: " + fields.path("reason").asText());
            case QUESTION -> Html.escape("Question: " + fields.path("first_line").asText());
            case WAIT -> Html.escape(describeWait(fields));
        };
    }

    private static String describeWorker(JsonNode fields) {
        return "start".equals(fields.path("event").asText())
                ? "Worker started, version " + fields.path("version").asText()
                : "Worker stopped";
    }

    private static String describeMove(JsonNode fields) {
        String event = fields.has("event") ? ", " + fields.path("event").asText() : "";
        return fields.path("from").asText() + " → " + fields.path("to").asText() + event;
    }

    private static String renderPullRequest(JsonNode fields) {
        String text = isMerged(fields) ? "Pull request merged" : "Pull request opened";
        String address = fields.path("url").asText();
        if (!address.startsWith(SAFE_LINK_START)) {
            return text;
        }
        return "<a href=\"" + Html.escape(address) + "\" target=\"_blank\" rel=\"noopener noreferrer\">" + text
                + "</a>";
    }

    private static boolean isMerged(JsonNode fields) {
        return "merged".equals(fields.path("event").asText());
    }

    private String describeWait(JsonNode fields) {
        return "The worker waits: " + fields.path("reason").asText() + ", until "
                + formatTimeText(fields.path("until").asText());
    }

    /** A line of the file can have a bad time, and one bad line must not hide the console. */
    private String formatTimeText(String timeText) {
        try {
            return formatTime(Instant.parse(timeText));
        } catch (DateTimeException exception) {
            return timeText;
        }
    }

    private String formatTime(Instant time) {
        boolean isToday = LocalDate.ofInstant(time, zone).equals(LocalDate.ofInstant(clock.instant(), zone));
        return (isToday ? timeFormat : dateAndTimeFormat).format(time);
    }
}
