package com.meterian.factory.container;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * The standard error of a process. It can come from the agent, so the worker keeps only the first bytes in memory
 * and discards the other bytes. No byte goes to the disk of the host.
 */
final class ErrorOutput {

    private static final int MAXIMUM_BYTES = 4_000;

    private final CompletableFuture<String> text;

    private ErrorOutput(CompletableFuture<String> text) {
        this.text = text;
    }

    /** Starts the read at once, because a process stops when nobody reads its output. */
    static ErrorOutput readFrom(Process process) {
        return new ErrorOutput(CompletableFuture.supplyAsync(
                () -> readStart(process.getErrorStream()), task -> Thread.ofVirtual().start(task)));
    }

    /** Waits for the end of the output, and gives its start without the white space around it. */
    String readText() {
        return text.join().strip();
    }

    private static String readStart(InputStream source) {
        try (source) {
            byte[] start = source.readNBytes(MAXIMUM_BYTES);
            source.transferTo(OutputStream.nullOutputStream());
            return new String(start, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            return "The error output cannot be read: " + exception.getMessage();
        }
    }
}
