package com.meterian.factory.environment;

import java.io.IOException;
import java.nio.file.Path;

/** The result files of an issue: the files of its folder .factory-work. The caller uses only fixed file names. */
public interface ResultFiles {

    /** True only for a regular file. A symbolic link counts as a missing file. */
    boolean exists(Path worktree, String fileName);

    /** Reads the file from its start, up to the maximum. A missing file or a symbolic link is a failure. */
    byte[] read(Path worktree, String fileName, int maximumBytes) throws IOException;

    void write(Path worktree, String fileName, byte[] content) throws IOException;

    /** A missing file is not a failure. */
    void delete(Path worktree, String fileName) throws IOException;
}
