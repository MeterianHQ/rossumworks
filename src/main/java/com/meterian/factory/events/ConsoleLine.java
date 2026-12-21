package com.meterian.factory.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * One log event that the console shows.
 *
 * @param number the position of the line, so that the page finds the same line again after an update
 * @param fields all the fields of the log event
 */
public record ConsoleLine(long number, Instant time, ConsoleLineType type, JsonNode fields) {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Empty for a type that the console does not show, and for a line that is not a log event. */
    static Optional<ConsoleLine> parse(long number, String jsonLine) {
        try {
            JsonNode fields = JSON.readTree(jsonLine);
            Optional<ConsoleLineType> type = ConsoleLineType.find(fields.path("type").asText());
            if (type.isEmpty()) {
                return Optional.empty();
            }
            Instant time = Instant.parse(fields.path("time").asText());
            return Optional.of(new ConsoleLine(number, time, type.get(), fields));
        } catch (JsonProcessingException | DateTimeParseException exception) {
            return Optional.empty();
        }
    }
}
