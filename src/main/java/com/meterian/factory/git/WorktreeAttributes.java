package com.meterian.factory.git;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The attributes of git that change the files that git writes in a worktree. In the isolation mode container, the
 * agent writes the file .gitattributes. With working-tree-encoding, for example, the files in the worktree of the
 * worker can be larger than the size limit of a transfer. The file info/attributes of the clone wins over the
 * .gitattributes files, so the worker writes its rule there. Each worktree then gets the bytes of git.
 */
public final class WorktreeAttributes {

    static final String HEADER = "# RossumWorks: the isolation mode container turns off the attributes of the agent.";
    static final String RULE = "* -text -eol -working-tree-encoding -filter -ident";

    private final ProcessGit git = new ProcessGit();
    private final Path clone;

    /** @param clone the repository of the worktrees */
    public WorktreeAttributes(Path clone) {
        this.clone = clone.toAbsolutePath();
    }

    /** Adds the rule to info/attributes of the clone. A rule that is there already stays one time. */
    public void turnOff() {
        Path file = locateFile();
        List<String> lines = readLines(file);
        if (!lines.contains(RULE)) {
            lines.add(HEADER);
            lines.add(RULE);
            writeLines(file, lines);
        }
    }

    /** Removes the rule of turnOff, for the isolation mode same-user. The other lines of the file stay. */
    public void restore() {
        Path file = locateFile();
        List<String> lines = readLines(file);
        if (lines.remove(RULE)) {
            lines.remove(HEADER);
            writeLines(file, lines);
        }
    }

    /** All the worktrees of the clone read the file of the common folder of git. */
    private Path locateFile() {
        Path commonFolder = clone.resolve(git.run(clone, "rev-parse", "--git-common-dir").strip());
        return commonFolder.resolve("info").resolve("attributes");
    }

    private static List<String> readLines(Path file) {
        try {
            return Files.exists(file) ? new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8))
                    : new ArrayList<>();
        } catch (IOException exception) {
            throw new GitException("Cannot read the file " + file, exception);
        }
    }

    private static void writeLines(Path file, List<String> lines) {
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new GitException("Cannot write the file " + file, exception);
        }
    }
}
