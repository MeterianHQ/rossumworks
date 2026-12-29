package com.meterian.factory.usage;

import com.fasterxml.jackson.databind.JsonNode;
import com.meterian.factory.events.EventsFileReader;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads the cost events of events.jsonl: the paid cost of one day, and the newest total of each session. */
public final class CostEvents {

    private static final System.Logger LOGGER = System.getLogger(CostEvents.class.getName());
    private static final String COST_TYPE = "cost";

    private final EventsFileReader reader;

    public CostEvents(Path eventsFile) {
        this.reader = new EventsFileReader(eventsFile);
    }

    /**
     * The estimates of the subscription do not count. A cost event of an earlier version has no field paid: only
     * an API key wrote it, so it counts.
     *
     * @throws IOException when the file cannot be read: then the cost of the day is not known
     */
    public BigDecimal readPaidCostOf(LocalDate day, ZoneId zone) throws IOException {
        return readCostEvents().stream()
                .filter(event -> event.path("paid").asBoolean(true))
                .filter(event -> LocalDate.ofInstant(EventsFileReader.readTime(event), zone).equals(day))
                .map(event -> event.path("cost_usd").decimalValue())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Without a readable file, no total is known: the next cost of a resumed session is then too high. */
    public Map<UUID, BigDecimal> readSessionTotals() {
        Map<UUID, BigDecimal> totalsBySession = new HashMap<>();
        try {
            readCostEvents().stream()
                    .filter(event -> event.path("session_total_usd").isNumber())
                    .forEach(event -> keepSessionTotal(event, totalsBySession));
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The earlier costs of the sessions cannot be read: "
                    + exception.getMessage());
        }
        return totalsBySession;
    }

    private static void keepSessionTotal(JsonNode event, Map<UUID, BigDecimal> totalsBySession) {
        try {
            totalsBySession.put(UUID.fromString(event.path("session").asText()),
                    event.path("session_total_usd").decimalValue());
        } catch (IllegalArgumentException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "A cost event has no valid session: " + exception.getMessage());
        }
    }

    private List<JsonNode> readCostEvents() throws IOException {
        List<JsonNode> costEvents = new ArrayList<>();
        reader.forEachEvent(event -> {
            if (COST_TYPE.equals(event.path("type").asText()) && event.path("cost_usd").isNumber()) {
                costEvents.add(event);
            }
        });
        return costEvents;
    }
}
