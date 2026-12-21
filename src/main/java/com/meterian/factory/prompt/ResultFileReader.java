package com.meterian.factory.prompt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meterian.factory.environment.ResultFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Reads a JSON result file of an agent. A missing, large, or invalid file gives an empty result. */
final class ResultFileReader {

    static final int MAXIMUM_BYTES = 1_000_000;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ResultFileReader() {
    }

    static Optional<JsonNode> readObject(ResultFiles resultFiles, Path worktree, String fileName) {
        try {
            if (!resultFiles.exists(worktree, fileName)) {
                return Optional.empty();
            }
            byte[] content = resultFiles.read(worktree, fileName, MAXIMUM_BYTES + 1);
            if (content.length > MAXIMUM_BYTES) {
                return Optional.empty();
            }
            JsonNode node = MAPPER.readTree(content);
            return node != null && node.isObject() ? Optional.of(node) : Optional.empty();
        } catch (IOException exception) {
            return Optional.empty();
        }
    }
}
