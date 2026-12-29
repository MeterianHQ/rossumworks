package com.meterian.factory.environment;

import com.meterian.factory.workflow.ScratchFolder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Reads and writes the result files directly in the scratch folder of the worktree. */
public final class SameUserResultFiles implements ResultFiles {

    @Override
    public boolean exists(Path worktree, String fileName) {
        return Files.isRegularFile(locate(worktree, fileName), LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public byte[] read(Path worktree, String fileName, int maximumBytes) throws IOException {
        try (InputStream stream = Files.newInputStream(locate(worktree, fileName), LinkOption.NOFOLLOW_LINKS)) {
            return stream.readNBytes(maximumBytes);
        }
    }

    @Override
    public void write(Path worktree, String fileName, byte[] content) throws IOException {
        Path file = locate(worktree, fileName);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }

    @Override
    public void delete(Path worktree, String fileName) throws IOException {
        Files.deleteIfExists(locate(worktree, fileName));
    }

    private static Path locate(Path worktree, String fileName) {
        return worktree.resolve(ScratchFolder.NAME).resolve(fileName);
    }
}
