package com.meterian.factory.environment;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/** The files where claude saves its sessions. The worker only reads them. */
public interface SessionFiles {

    boolean isSaved(UUID sessionId, Path worktree);

    /** Reads the last bytes of the session file. Empty for a missing file, a symbolic link, or a failed read. */
    Optional<String> readEnd(UUID sessionId, Path worktree, int maximumBytes);
}
