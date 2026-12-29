package com.meterian.factory.workflow;

import com.meterian.factory.configuration.IsolationMode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The isolation mode of each worktree. In the mode container, git writes a symbolic link of the agent as a small text
 * file. Thus a worktree of one mode has wrong links in the other mode. The file of the mode is in the git folder of the
 * worktree: git deletes it with the worktree, and the agent never writes there. Only the mode container writes the
 * file, so a worktree without it has the mode same-user.
 */
public final class WorktreeModes {

    private static final String MODE_FILE = "rossumworks-isolation-mode";
    private static final String GIT_FILE = ".git";
    private static final String GIT_FOLDER_PREFIX = "gitdir:";
    private static final Pattern WORKTREE_NAME = Pattern.compile("issue-(\\d+)");

    private WorktreeModes() {
    }

    /** Keeps the mode of a new worktree. The mode same-user writes nothing. */
    public static void write(Path worktree, IsolationMode mode) {
        if (mode == IsolationMode.SAME_USER) {
            return;
        }
        Path file = locateModeFile(worktree).orElseThrow(() -> new UncheckedIOException(
                new IOException("The file .git of the worktree " + worktree + " does not name a git folder.")));
        try {
            Files.writeString(file, mode.name(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot write the isolation mode of the worktree to " + file, exception);
        }
    }

    /** The numbers of the issues whose worktree in the work folder has another isolation mode. */
    public static List<Integer> findIssuesOfOtherMode(Path workFolder, IsolationMode mode) {
        if (!Files.isDirectory(workFolder)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(workFolder)) {
            return entries.filter(entry -> Files.isRegularFile(entry.resolve(GIT_FILE)))
                    .map(entry -> WORKTREE_NAME.matcher(entry.getFileName().toString()))
                    .filter(Matcher::matches)
                    .map(matcher -> Integer.valueOf(matcher.group(1)))
                    .filter(issueNumber -> readMode(new WorkspaceLayout(workFolder).worktree(issueNumber)) != mode)
                    .sorted()
                    .toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the work folder " + workFolder, exception);
        }
    }

    /** A worktree without a git folder has no mode file. The mode same-user wrote no file, so it is its mode. */
    static IsolationMode readMode(Path worktree) {
        Optional<Path> file = locateModeFile(worktree);
        if (file.isEmpty() || !Files.exists(file.get())) {
            return IsolationMode.SAME_USER;
        }
        try {
            return IsolationMode.valueOf(Files.readString(file.get(), StandardCharsets.UTF_8).strip());
        } catch (IOException | IllegalArgumentException exception) {
            throw new UncheckedIOException(new IOException("Cannot read the isolation mode of the worktree in "
                    + file.get(), exception));
        }
    }

    /** The file .git of a worktree names its git folder, with an absolute or a relative path. */
    private static Optional<Path> locateModeFile(Path worktree) {
        Path gitFile = worktree.resolve(GIT_FILE);
        try {
            return Files.readAllLines(gitFile, StandardCharsets.UTF_8).stream()
                    .filter(line -> line.startsWith(GIT_FOLDER_PREFIX))
                    .findFirst()
                    .map(line -> line.substring(GIT_FOLDER_PREFIX.length()).strip())
                    .map(folder -> worktree.resolve(folder).normalize().resolve(MODE_FILE));
        } catch (IOException exception) {
            return Optional.empty();
        }
    }
}
