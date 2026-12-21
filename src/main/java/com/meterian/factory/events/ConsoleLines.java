package com.meterian.factory.events;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** The newest log events in memory, for the console of the board. */
public final class ConsoleLines implements EventLines {

    static final int MAXIMUM_LINES = 200;
    private static final System.Logger LOGGER = System.getLogger(ConsoleLines.class.getName());

    private final Deque<ConsoleLine> lines = new ArrayDeque<>();
    private long nextNumber = 1;

    /** Reads the history of the earlier runs. Without a readable file, the console starts empty. */
    public static ConsoleLines readFrom(Path eventsFile) {
        if (!Files.exists(eventsFile)) {
            return new ConsoleLines();
        }
        try {
            return readLines(eventsFile);
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The console of the board starts empty, because " + eventsFile
                    + " cannot be read: " + exception.getMessage());
            return new ConsoleLines();
        }
    }

    /** An InputStreamReader replaces the bytes that are not UTF-8, so one bad line does not stop the read. */
    private static ConsoleLines readLines(Path eventsFile) throws IOException {
        ConsoleLines history = new ConsoleLines();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(Files.newInputStream(eventsFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                history.append(line);
            }
        }
        return history;
    }

    @Override
    public synchronized void append(String line) {
        ConsoleLine.parse(nextNumber, line).ifPresent(this::keep);
    }

    /** The oldest line is the first. */
    public synchronized List<ConsoleLine> snapshot() {
        return List.copyOf(lines);
    }

    private void keep(ConsoleLine line) {
        lines.addLast(line);
        nextNumber++;
        if (lines.size() > MAXIMUM_LINES) {
            lines.removeFirst();
        }
    }
}
