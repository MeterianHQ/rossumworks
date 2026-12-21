package com.meterian.factory.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConsoleLinesTest {

    @TempDir
    Path folder;

    private static String blockedLine(int issueNumber) {
        return "{\"time\":\"2026-11-22T17:20:04Z\",\"type\":\"blocked\",\"issue\":" + issueNumber
                + ",\"reason\":\"No build\"}";
    }

    private static List<Integer> issueNumbersOf(ConsoleLines lines) {
        return lines.snapshot().stream().map(line -> line.fields().path("issue").asInt()).toList();
    }

    @Test
    void keepsTheLinesInTheirOrder() {
        ConsoleLines lines = new ConsoleLines();

        lines.append(blockedLine(1));
        lines.append(blockedLine(2));

        assertThat(issueNumbersOf(lines)).containsExactly(1, 2);
        assertThat(lines.snapshot().getFirst().type()).isEqualTo(ConsoleLineType.BLOCKED);
    }

    @Test
    void keepsOnlyTheNewestLinesAndTheirNumbers() {
        ConsoleLines lines = new ConsoleLines();

        for (int issueNumber = 1; issueNumber <= ConsoleLines.MAXIMUM_LINES + 1; issueNumber++) {
            lines.append(blockedLine(issueNumber));
        }

        assertThat(lines.snapshot()).hasSize(ConsoleLines.MAXIMUM_LINES);
        assertThat(lines.snapshot().getFirst().number()).isEqualTo(2);
        assertThat(issueNumbersOf(lines)).startsWith(2).endsWith(ConsoleLines.MAXIMUM_LINES + 1);
    }

    @Test
    void skipsTheLinesThatTheConsoleDoesNotShow() {
        ConsoleLines lines = new ConsoleLines();

        lines.append("{\"time\":\"2026-11-22T17:20:04Z\",\"type\":\"cost\",\"issue\":1,\"cost_usd\":0.5}");
        lines.append("{\"time\":\"2026-11-22T17:20:04Z\",\"type\":\"of a later version\"}");
        lines.append("{\"time\":\"yesterday\",\"type\":\"blocked\",\"reason\":\"No build\"}");
        lines.append("{\"time\":\"2026-11-22T17:2");
        lines.append("");

        assertThat(lines.snapshot()).isEmpty();
    }

    @Test
    void readsTheLinesOfTheEarlierRuns() throws Exception {
        Path file = folder.resolve("events.jsonl");
        Files.writeString(file, blockedLine(1) + "\nnot JSON\n" + blockedLine(2) + "\n");

        ConsoleLines lines = ConsoleLines.readFrom(file);
        lines.append(blockedLine(3));

        assertThat(issueNumbersOf(lines)).containsExactly(1, 2, 3);
    }

    @Test
    void startsEmptyWithoutAFile() {
        assertThat(ConsoleLines.readFrom(folder.resolve("events.jsonl")).snapshot()).isEmpty();
    }

    @Test
    void startsEmptyWhenTheFileCannotBeRead() {
        assertThat(ConsoleLines.readFrom(folder).snapshot()).isEmpty();
    }
}
