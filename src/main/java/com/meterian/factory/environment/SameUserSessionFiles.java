package com.meterian.factory.environment;

import com.meterian.factory.agent.ClaudeSessionFile;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/** Reads the session files in the claude home of the user. */
public final class SameUserSessionFiles implements SessionFiles {

    private final Path claudeHome;

    public SameUserSessionFiles(Path claudeHome) {
        this.claudeHome = claudeHome;
    }

    @Override
    public boolean isSaved(UUID sessionId, Path worktree) {
        return Files.isRegularFile(ClaudeSessionFile.locate(claudeHome, sessionId, worktree));
    }

    @Override
    public Optional<String> readEnd(UUID sessionId, Path worktree, int maximumBytes) {
        Path file = ClaudeSessionFile.locate(claudeHome, sessionId, worktree);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try (SeekableByteChannel channel = Files.newByteChannel(file, LinkOption.NOFOLLOW_LINKS)) {
            long start = Math.max(0, channel.size() - maximumBytes);
            channel.position(start);
            ByteBuffer buffer = ByteBuffer.allocate((int) (channel.size() - start));
            while (buffer.hasRemaining() && channel.read(buffer) >= 0) {
                continue;
            }
            return Optional.of(new String(buffer.array(), 0, buffer.position(), StandardCharsets.UTF_8));
        } catch (IOException exception) {
            return Optional.empty();
        }
    }
}
