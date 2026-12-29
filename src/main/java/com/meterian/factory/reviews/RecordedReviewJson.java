package com.meterian.factory.reviews;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.meterian.factory.prompt.Finding;
import com.meterian.factory.state.Verdict;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Changes a review result to one JSON line, and back. It uses no reflection, so the native program needs no entry. */
final class RecordedReviewJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private RecordedReviewJson() {
    }

    static String write(RecordedReview review) {
        ObjectNode line = MAPPER.createObjectNode();
        line.put("time", review.time().toString());
        line.put("round", review.roundStart().toString());
        line.put("review", review.reviewName());
        line.put("verdict", review.verdict().name().toLowerCase(Locale.ROOT));
        line.put("tree", review.treeHash());
        appendFindings(line.putArray("findings"), review.findings());
        appendFindings(line.putArray("notes"), review.notes());
        return line.toString();
    }

    /** Empty when the line is not complete or not valid. */
    static Optional<RecordedReview> read(String line) {
        try {
            JsonNode node = MAPPER.readTree(line);
            return Optional.of(new RecordedReview(
                    Instant.parse(node.path("time").asText()),
                    Instant.parse(node.path("round").asText()),
                    node.path("review").asText(),
                    Verdict.valueOf(node.path("verdict").asText().toUpperCase(Locale.ROOT)),
                    node.path("tree").asText(),
                    readFindings(node.path("findings")),
                    readFindings(node.path("notes"))));
        } catch (JsonProcessingException | DateTimeException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private static void appendFindings(ArrayNode array, List<Finding> findings) {
        findings.forEach(finding -> array.addObject()
                .put("title", finding.title())
                .put("detail", finding.detail()));
    }

    private static List<Finding> readFindings(JsonNode array) {
        List<Finding> findings = new ArrayList<>();
        array.forEach(node -> findings.add(new Finding(node.path("title").asText(), node.path("detail").asText())));
        return findings;
    }
}
