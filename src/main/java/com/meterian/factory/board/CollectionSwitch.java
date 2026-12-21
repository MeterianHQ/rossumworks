package com.meterian.factory.board;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Tells if the owner paused the collection of new issues. A pause changes nothing for the cards on the board. A
 * local marker file keeps the pause after a restart of the worker.
 */
public final class CollectionSwitch {

    static final String MARKER_NAME = "collection-paused";

    private final Path markerFile;
    private boolean paused;

    public CollectionSwitch(Path workDirectory) {
        this.markerFile = workDirectory.resolve(MARKER_NAME);
        this.paused = Files.exists(markerFile);
    }

    public synchronized boolean isPaused() {
        return paused;
    }

    /** @throws UncheckedIOException when the marker file cannot be written: the state does not change */
    public synchronized void pause() {
        try {
            Files.createDirectories(markerFile.getParent());
            Files.writeString(markerFile, "");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        paused = true;
    }

    /** @throws UncheckedIOException when the marker file cannot be deleted: the state does not change */
    public synchronized void resume() {
        try {
            Files.deleteIfExists(markerFile);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        paused = false;
    }
}
