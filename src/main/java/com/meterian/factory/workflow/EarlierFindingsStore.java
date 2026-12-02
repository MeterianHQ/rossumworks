package com.meterian.factory.workflow;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meterian.factory.prompt.Finding;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Keeps the findings of the last rejected review round of each issue in the work folder, outside the worktree.
 * GitHub does not show them, and the tools of the coding agent cannot write there. The record keeps only their
 * hash, so the worker finds a change of the file.
 */
final class EarlierFindingsStore {

    private static final String FOLDER_NAME = "earlier-findings";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<Finding>> FINDINGS_TYPE = new TypeReference<>() {
    };

    private final Path folder;

    EarlierFindingsStore(Path workDirectory) {
        this.folder = workDirectory.resolve(FOLDER_NAME);
    }

    /** Returns the hash of the findings, for the record. */
    String write(int issueNumber, List<Finding> findings) {
        try {
            String json = MAPPER.writeValueAsString(findings);
            Files.createDirectories(folder);
            Files.writeString(resolveFileOf(issueNumber), json, StandardCharsets.UTF_8);
            return computeHash(json);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot write the earlier findings in " + folder, exception);
        }
    }

    /** Empty when the file does not exist, or when its content does not have the hash of the record. */
    Optional<List<Finding>> read(int issueNumber, String expectedHash) {
        Path file = resolveFileOf(issueNumber);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            if (!computeHash(json).equals(expectedHash)) {
                return Optional.empty();
            }
            return Optional.of(MAPPER.readValue(json, FINDINGS_TYPE));
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the earlier findings in " + file, exception);
        }
    }

    void delete(int issueNumber) {
        try {
            Files.deleteIfExists(resolveFileOf(issueNumber));
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot delete the earlier findings in " + folder, exception);
        }
    }

    private Path resolveFileOf(int issueNumber) {
        return folder.resolve("issue-" + issueNumber + ".json");
    }

    private static String computeHash(String json) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The SHA-256 algorithm is missing", exception);
        }
    }
}
