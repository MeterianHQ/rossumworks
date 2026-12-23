package com.meterian.factory.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.function.Consumer;

/** Reads the log events of the file events.jsonl. One bad line does not hide the other lines. */
public final class EventsFileReader {

    private static final System.Logger LOGGER = System.getLogger(EventsFileReader.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Path file;

    public EventsFileReader(Path file) {
        this.file = file;
    }

    /**
     * Gives each log event to the consumer, the oldest first. A missing file has no log event. An InputStreamReader
     * replaces the bytes that are not UTF-8.
     *
     * @throws IOException when the file cannot be read
     */
    public void forEachEvent(Consumer<JsonNode> consumer) throws IOException {
        if (!Files.exists(file)) {
            return;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                readLine(line, consumer);
            }
        }
    }

    public static Instant readTime(JsonNode event) {
        return Instant.parse(event.path("time").asText());
    }

    private void readLine(String line, Consumer<JsonNode> consumer) {
        try {
            JsonNode event = JSON.readTree(line);
            readTime(event);
            consumer.accept(event);
        } catch (JsonProcessingException | DateTimeParseException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "A line of " + file + " cannot be read: "
                    + exception.getMessage());
        }
    }
}
