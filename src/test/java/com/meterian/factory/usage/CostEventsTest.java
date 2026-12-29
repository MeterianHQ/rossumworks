package com.meterian.factory.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.events.EventsFile;
import com.meterian.factory.events.WorkerEvents;
import com.meterian.factory.testing.MutableClock;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CostEventsTest {

    private static final Instant YESTERDAY_EVENING = Instant.parse("2026-11-22T23:30:00Z");
    private static final LocalDate TODAY = LocalDate.parse("2026-11-23");
    private static final UUID SESSION = new UUID(0, 1);

    @TempDir
    Path directory;

    private final MutableClock clock = new MutableClock(YESTERDAY_EVENING);
    private Path file;
    private CostEvents costEvents;

    @BeforeEach
    void createCostEvents() {
        file = directory.resolve(EventsFile.FILE_NAME);
        costEvents = new CostEvents(file);
    }

    private void writeCost(String cost, String sessionTotal, boolean paid) {
        new WorkerEvents(new EventsFile(file), clock).writeCost(7, "coding", new BigDecimal(cost), SESSION,
                Optional.of(new BigDecimal(sessionTotal)), paid);
    }

    private void writePaidCost(String cost) {
        writeCost(cost, cost, true);
    }

    @Test
    void addsUpOnlyTheCostEventsOfTheDay() throws Exception {
        writePaidCost("5.00");
        clock.advance(Duration.ofHours(1));
        writePaidCost("0.25");
        writePaidCost("1.50");

        assertThat(costEvents.readPaidCostOf(TODAY, ZoneOffset.UTC)).isEqualByComparingTo("1.75");
    }

    @Test
    void theEstimatesOfTheSubscriptionDoNotCount() throws Exception {
        clock.advance(Duration.ofHours(1));
        writeCost("5.00", "5.00", false);
        writePaidCost("0.25");

        assertThat(costEvents.readPaidCostOf(TODAY, ZoneOffset.UTC)).isEqualByComparingTo("0.25");
    }

    @Test
    void aCostEventOfAnEarlierVersionCounts() throws Exception {
        Files.writeString(file, "{\"time\":\"2026-11-23T09:00:00Z\",\"type\":\"cost\",\"issue\":7,\"cost_usd\":0.25}\n");

        assertThat(costEvents.readPaidCostOf(TODAY, ZoneOffset.UTC)).isEqualByComparingTo("0.25");
        assertThat(costEvents.readSessionTotals()).isEmpty();
    }

    @Test
    void ignoresOnlyTheLinesThatItCannotRead() throws Exception {
        clock.advance(Duration.ofHours(1));
        writePaidCost("5.00");
        Files.writeString(file, "not json\n", StandardOpenOption.APPEND);
        Files.write(file, new byte[] {'{', (byte) 0xC3, '\n'}, StandardOpenOption.APPEND);
        writePaidCost("0.25");

        assertThat(costEvents.readPaidCostOf(TODAY, ZoneOffset.UTC)).isEqualByComparingTo("5.25");
    }

    @Test
    void readsTheNewestTotalOfEachSession() {
        writeCost("1.00", "1.00", true);
        writeCost("0.50", "1.50", true);

        assertThat(costEvents.readSessionTotals()).containsOnlyKeys(SESSION);
        assertThat(costEvents.readSessionTotals().get(SESSION)).isEqualByComparingTo("1.50");
    }

    @Test
    void aFileThatCannotBeReadGivesAnErrorForTheCostOfTheDay() throws Exception {
        Files.createDirectory(file);

        assertThatThrownBy(() -> costEvents.readPaidCostOf(TODAY, ZoneOffset.UTC)).isInstanceOf(IOException.class);
        assertThat(costEvents.readSessionTotals()).isEmpty();
    }

    @Test
    void theCostIsZeroWithoutAFile() throws Exception {
        assertThat(costEvents.readPaidCostOf(TODAY, ZoneOffset.UTC)).isZero();
    }
}
