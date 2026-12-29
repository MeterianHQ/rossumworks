package com.meterian.factory.environment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The output goes to files, not to pipes: a tmux server that starts can keep a pipe open. */
record SameUserTmuxProcess(Process process, Path outputFile, Path errorFile) implements TmuxProcess {

    static SameUserTmuxProcess start(ProcessBuilder builder) throws IOException {
        Path outputFile = Files.createTempFile("tmux-output", ".txt");
        Path errorFile = Files.createTempFile("tmux-error", ".txt");
        try {
            Process process = builder.redirectOutput(outputFile.toFile()).redirectError(errorFile.toFile()).start();
            return new SameUserTmuxProcess(process, outputFile, errorFile);
        } catch (IOException exception) {
            deleteQuietly(outputFile);
            deleteQuietly(errorFile);
            throw exception;
        }
    }

    @Override
    public String readOutput() throws IOException {
        return Files.readString(outputFile);
    }

    @Override
    public String readErrorText() throws IOException {
        return Files.readString(errorFile).strip();
    }

    @Override
    public void close() {
        deleteQuietly(outputFile);
        deleteQuietly(errorFile);
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException exception) {
            file.toFile().deleteOnExit();
        }
    }
}
