package com.meterian.factory.workflow;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.prompt.Finding;
import com.meterian.factory.prompt.ReviewResultReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** The files of the factory in the scratch folder of a worktree. Git does not commit this folder. */
final class FactoryFolder {

    private static final String QUESTION_FILE = "question.md";
    private static final String DECISIONS_FILE = "decisions.md";
    private static final String PENDING_FINDINGS_FILE = "pending-findings.json";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<Finding>> FINDINGS_TYPE = new TypeReference<>() {
    };
    private static final String RISK_FILE = "risk.json";

    private final ResultFiles resultFiles;
    private final Path worktree;

    FactoryFolder(ResultFiles resultFiles, Path worktree) {
        this.resultFiles = resultFiles;
        this.worktree = worktree;
    }

    boolean hasQuestion() {
        return resultFiles.exists(worktree, QUESTION_FILE);
    }

    String readQuestion() {
        return read(QUESTION_FILE);
    }

    /** The live conversation or an owner comment answers the question, so the merge gate sees no open question. */
    void deleteQuestion() {
        delete(QUESTION_FILE);
    }

    /** The decisions of the owner that the agent wrote in the live conversation. Empty when it wrote none. */
    Optional<String> readDecisions() {
        return Optional.of(AgentTextFile.read(resultFiles, worktree, DECISIONS_FILE).strip())
                .filter(decisions -> !decisions.isEmpty());
    }

    boolean hasDecisionsFile() {
        return resultFiles.exists(worktree, DECISIONS_FILE);
    }

    void deleteDecisions() {
        delete(DECISIONS_FILE);
    }

    /** Keeps the findings of the pending prompt for the next coding action, also after a restart of the worker. */
    void writePendingFindings(List<Finding> findings) {
        try {
            resultFiles.write(worktree, PENDING_FINDINGS_FILE,
                    MAPPER.writeValueAsString(findings).getBytes(StandardCharsets.UTF_8));
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot write the pending findings in "
                    + worktree.resolve(ScratchFolder.NAME), exception);
        }
    }

    /** Empty when the file does not exist. */
    Optional<List<Finding>> readPendingFindings() {
        if (!resultFiles.exists(worktree, PENDING_FINDINGS_FILE)) {
            return Optional.empty();
        }
        try {
            return Optional.of(MAPPER.readValue(read(PENDING_FINDINGS_FILE), FINDINGS_TYPE));
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the pending findings in " + locate(PENDING_FINDINGS_FILE),
                    exception);
        }
    }

    void deleteReviewResult(String reviewName) {
        delete(ReviewResultReader.fileNameOf(reviewName));
    }

    void deleteRiskResult() {
        delete(RISK_FILE);
    }

    /** A text that is not valid UTF-8 is a failure. */
    private String read(String fileName) {
        try {
            byte[] content = resultFiles.read(worktree, fileName, Integer.MAX_VALUE);
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the file " + locate(fileName), exception);
        }
    }

    private void delete(String fileName) {
        try {
            resultFiles.delete(worktree, fileName);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot delete the old file " + locate(fileName), exception);
        }
    }

    /** The path is only for the text of a failure. */
    private Path locate(String fileName) {
        return worktree.resolve(ScratchFolder.NAME).resolve(fileName);
    }
}
