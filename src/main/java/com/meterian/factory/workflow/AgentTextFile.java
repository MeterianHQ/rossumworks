package com.meterian.factory.workflow;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Reads a text that the agent wrote for the pull request. The agent controls the file, so a link is not safe. */
final class AgentTextFile {

    private static final int MAXIMUM_BYTES = 1_000_000;

    private AgentTextFile() {
    }

    /** The text, or an empty text when the file is missing, too large, a link, or not readable. */
    static String read(Path file) {
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return "";
            }
            try (InputStream stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                byte[] content = stream.readNBytes(MAXIMUM_BYTES + 1);
                return content.length > MAXIMUM_BYTES ? "" : new String(content, StandardCharsets.UTF_8);
            }
        } catch (IOException exception) {
            return "";
        }
    }
}
