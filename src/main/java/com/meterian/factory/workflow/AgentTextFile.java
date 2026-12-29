package com.meterian.factory.workflow;

import com.meterian.factory.environment.ResultFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Reads a text that the agent wrote for GitHub. The agent controls the file, so a link is not safe. */
final class AgentTextFile {

    private static final int MAXIMUM_BYTES = 1_000_000;

    private AgentTextFile() {
    }

    /** The text, or an empty text when the result file is missing, too large, a link, or not readable. */
    static String read(ResultFiles resultFiles, Path worktree, String fileName) {
        try {
            if (!resultFiles.exists(worktree, fileName)) {
                return "";
            }
            byte[] content = resultFiles.read(worktree, fileName, MAXIMUM_BYTES + 1);
            return content.length > MAXIMUM_BYTES ? "" : new String(content, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            return "";
        }
    }
}
