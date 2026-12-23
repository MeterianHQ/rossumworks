package com.meterian.factory.statistics;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StatisticsTableTest {

    @TempDir
    Path directory;

    private String formatTable(String events) throws IOException {
        Path file = Files.writeString(directory.resolve("events.jsonl"), events);
        return String.join("\n", StatisticsTable.format(StatisticsReader.read(file)));
    }

    @Test
    void addsUpTheRunsTheTimeAndTheCostOfEachAction() throws IOException {
        String table = formatTable("""
                {"time":"2026-11-22T10:00:00Z","type":"worker","event":"start"}
                {"time":"2026-11-22T10:00:00Z","type":"move","issue":8,"to":"implement"}
                {"time":"2026-11-22T10:05:00Z","type":"cost","issue":8,"action":"coding","cost_usd":1.20}
                {"time":"2026-11-22T10:05:00Z","type":"action-end","issue":8,"action":"coding","duration_s":300}
                {"time":"2026-11-22T10:06:00Z","type":"action-end","issue":8,"action":"build","duration_s":37}
                {"time":"2026-11-22T11:00:00Z","type":"cost","issue":8,"action":"coding","cost_usd":0.30}
                {"time":"2026-11-22T11:00:00Z","type":"action-end","issue":8,"action":"coding","duration_s":115}
                {"time":"2026-11-22T11:10:00Z","type":"cost","issue":7,"cost_usd":0.25}
                """);

        assertThat(table).isEqualTo("""
                Issue   Action        Runs         Time       Cost        Elapsed
                #7      unknown          0           0s      $0.25              -
                #7      total            0           0s      $0.25             0s
                #8      coding           2       6m 55s      $1.50              -
                #8      build            1          37s          -              -
                #8      total            3       7m 32s      $1.50     1h 00m 00s
                All     total            3       7m 32s      $1.75              -""");
    }

    @Test
    void theActionsThatWaitForTheOwnerDoNotCount() throws IOException {
        String table = formatTable("""
                {"time":"2026-11-22T10:00:00Z","type":"action-end","issue":8,"action":"conversation","duration_s":90}
                {"time":"2026-11-22T10:00:00Z","type":"action-end","issue":8,"action":"approval","duration_s":1}
                """);

        assertThat(table).doesNotContain("conversation", "approval");
    }

    @Test
    void formatsADurationWithItsLargestUnit() {
        assertThat(StatisticsTable.formatDuration(Duration.ofSeconds(9))).isEqualTo("9s");
        assertThat(StatisticsTable.formatDuration(Duration.ofSeconds(69))).isEqualTo("1m 09s");
        assertThat(StatisticsTable.formatDuration(Duration.ofSeconds(3669))).isEqualTo("1h 01m 09s");
    }
}
