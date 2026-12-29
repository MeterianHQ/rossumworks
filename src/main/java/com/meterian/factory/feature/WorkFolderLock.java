package com.meterian.factory.feature;

import com.meterian.factory.Main.StartupException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * The lock of a work folder, so that only one worker uses the folder. The operating system releases the lock when the
 * process ends, also after a crash. The lock file stays in the folder.
 */
public final class WorkFolderLock implements AutoCloseable {

    private static final String LOCK_FILE = "worker.lock";

    /** The open channel holds the lock. */
    private final FileChannel channel;

    private WorkFolderLock(FileChannel channel) {
        this.channel = channel;
    }

    /**
     * Locks the work folder, and creates the folder when it does not exist.
     *
     * @throws StartupException when another worker has the lock, or when the lock file cannot be used
     */
    public static WorkFolderLock acquire(Path workDirectory) throws StartupException {
        try {
            Files.createDirectories(workDirectory);
            FileChannel channel = FileChannel.open(workDirectory.resolve(LOCK_FILE), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE);
            if (!tryToLock(channel)) {
                channel.close();
                throw new StartupException("A worker already uses the work folder " + workDirectory + ".");
            }
            return new WorkFolderLock(channel);
        } catch (IOException exception) {
            throw new StartupException("The worker cannot lock the work folder " + workDirectory + ": " + exception);
        }
    }

    @Override
    public void close() {
        try {
            channel.close();
        } catch (IOException exception) {
            throw new UncheckedIOException("The worker cannot release the lock of the work folder", exception);
        }
    }

    /** Another process gives no lock. Another lock of this process gives an exception. */
    private static boolean tryToLock(FileChannel channel) throws IOException {
        try {
            return channel.tryLock() != null;
        } catch (OverlappingFileLockException exception) {
            return false;
        }
    }
}
