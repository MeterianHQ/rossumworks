package com.meterian.factory.web;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.Optional;
import java.util.stream.Collectors;

/** The text of an ended action for the console: the action, the result, the duration, and the details. */
final class ActionEndText {

    private static final String APPROVE_VERDICT = "approve";

    private ActionEndText() {
    }

    /** The text is not safe for HTML: the caller escapes it. */
    static String describe(JsonNode fields) {
        String details = describeDetails(fields).map(text -> " (" + text + ")").orElse("");
        return fields.path("action").asText() + ": " + fields.path("result").asText() + ", "
                + describeDuration(Duration.ofSeconds(fields.path("duration_s").asLong())) + details;
    }

    private static Optional<String> describeDetails(JsonNode fields) {
        return switch (fields.path("action").asText()) {
            case "build" -> describeExitCode(fields.path("exit_code").asInt(0));
            case "reviews" -> describeRejections(fields.path("reviews"));
            case "risk" -> findText(fields, "risk");
            case "merge-gate" -> findText(fields, "reason");
            default -> Optional.empty();
        };
    }

    private static Optional<String> describeExitCode(int exitCode) {
        return exitCode == 0 ? Optional.empty() : Optional.of("exit code " + exitCode);
    }

    private static Optional<String> describeRejections(JsonNode reviews) {
        String rejections = reviews.properties().stream()
                .filter(review -> !APPROVE_VERDICT.equals(review.getValue().path("verdict").asText()))
                .map(review -> review.getKey() + ": " + describeFindings(review.getValue().path("findings").asInt()))
                .collect(Collectors.joining(", "));
        return rejections.isEmpty() ? Optional.empty() : Optional.of(rejections);
    }

    private static String describeFindings(int count) {
        return count == 1 ? "1 finding" : count + " findings";
    }

    private static Optional<String> findText(JsonNode fields, String name) {
        return Optional.of(fields.path(name).asText()).filter(text -> !text.isEmpty());
    }

    private static String describeDuration(Duration duration) {
        if (duration.toMinutes() == 0) {
            return duration.toSeconds() + " s";
        }
        if (duration.toHours() == 0) {
            return duration.toMinutes() + " min";
        }
        return duration.toHours() + " h " + duration.toMinutesPart() + " min";
    }
}
