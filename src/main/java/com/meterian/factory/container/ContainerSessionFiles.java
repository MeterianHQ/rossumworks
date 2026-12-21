package com.meterian.factory.container;

import com.meterian.factory.agent.ClaudeSessionFile;
import com.meterian.factory.environment.SessionFiles;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/** Reads the session files in the volume of claude. The path of the clone gives the name of their folder. */
final class ContainerSessionFiles implements SessionFiles {

    private static final String PRESENT = "present";
    private static final String CHECK = """
            if [ -f "$1" ] && [ ! -L "$1" ]; then echo present; fi
            """;
    private static final String READ_END = """
            if [ ! -f "$1" ] || [ -L "$1" ]; then echo "The file is missing." >&2; exit 1; fi
            tail -c "$2" "$1"
            """;

    private final IssueContainers containers;
    private final ClaudeVolume volume;

    ContainerSessionFiles(IssueContainers containers, ClaudeVolume volume) {
        this.containers = containers;
        this.volume = volume;
    }

    /** The volume keeps the sessions when the container of the issue is gone. */
    @Override
    public boolean isSaved(UUID sessionId, Path worktree) {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        Path file = locate(sessionId, issueNumber);
        return containers.openShell(issueNumber)
                .map(shell -> shell.run(CHECK, file.toString()).equals(PRESENT))
                .orElseGet(() -> volume.hasFile(file));
    }

    @Override
    public Optional<String> readEnd(UUID sessionId, Path worktree, int maximumBytes) {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        try {
            return containers.openShell(issueNumber)
                    .flatMap(shell -> readEnd(shell, locate(sessionId, issueNumber), maximumBytes));
        } catch (DockerException exception) {
            return Optional.empty();
        }
    }

    private static Optional<String> readEnd(ContainerShell shell, Path file, int maximumBytes) {
        try {
            Path copy = Files.createTempFile("factory-session", ".copy");
            try {
                boolean isComplete = shell.writeOutput(copy, maximumBytes, READ_END, file.toString(),
                        String.valueOf(maximumBytes));
                return isComplete ? Optional.of(new String(Files.readAllBytes(copy), StandardCharsets.UTF_8))
                        : Optional.empty();
            } finally {
                Files.deleteIfExists(copy);
            }
        } catch (IOException exception) {
            return Optional.empty();
        }
    }

    private static Path locate(UUID sessionId, int issueNumber) {
        return ClaudeSessionFile.locate(Path.of(ClaudeVolume.FOLDER), sessionId,
                Path.of(ContainerClone.locate(issueNumber)));
    }
}
