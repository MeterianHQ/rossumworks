package com.meterian.factory.container;

import com.meterian.factory.environment.TmuxProcess;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * The agent can put its own program tmux on the PATH of the container. So the output has a maximum size, no byte of
 * it goes to the disk of the host, and the error text is code.
 */
record ContainerTmuxProcess(Process process, CompletableFuture<byte[]> output, ErrorOutput errorOutput)
        implements TmuxProcess {

    private static final int MAXIMUM_OUTPUT_BYTES = 1_000_000;

    /** Starts the two reads at once, because a process stops when nobody reads its output. */
    static ContainerTmuxProcess start(ProcessBuilder builder) throws IOException {
        Process process = builder.start();
        CompletableFuture<byte[]> output = CompletableFuture.supplyAsync(
                () -> readLimitedOutput(process), task -> Thread.ofVirtual().start(task));
        return new ContainerTmuxProcess(process, output, ErrorOutput.readFrom(process));
    }

    /** @throws DockerException when the output is larger than the maximum */
    @Override
    public String readOutput() {
        byte[] bytes = output.join();
        if (bytes.length > MAXIMUM_OUTPUT_BYTES) {
            throw new DockerException("The output of tmux in the container is too large.");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @Override
    public String readErrorText() {
        return CodeText.format(errorOutput.readText());
    }

    /** The pipes close at the end of the process. */
    @Override
    public void close() {
    }

    /** One byte more than the maximum shows that the output is too large. */
    private static byte[] readLimitedOutput(Process process) {
        try (InputStream source = process.getInputStream()) {
            byte[] start = source.readNBytes(MAXIMUM_OUTPUT_BYTES + 1);
            if (start.length > MAXIMUM_OUTPUT_BYTES) {
                process.destroyForcibly();
            }
            return start;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
