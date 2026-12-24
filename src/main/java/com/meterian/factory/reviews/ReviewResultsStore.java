package com.meterian.factory.reviews;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Optional;

/**
 * Keeps the review results of each issue in the work folder, one file for each issue and one line for each review.
 * Only the owner reads them: the worker makes no decision from these files, and it does not delete them.
 */
public final class ReviewResultsStore {

    static final String FOLDER_NAME = "review-results";
    private static final System.Logger LOGGER = System.getLogger(ReviewResultsStore.class.getName());

    private final Path folder;

    public ReviewResultsStore(Path workDirectory) {
        this.folder = workDirectory.resolve(FOLDER_NAME);
    }

    /** A failure to write gives a warning, and the review round continues. */
    public void append(int issueNumber, RecordedReview review) {
        Path file = resolveFileOf(issueNumber);
        try {
            Files.createDirectories(folder);
            String lineStart = endsWithCutLine(file) ? "\n" : "";
            Files.writeString(file, lineStart + RecordedReviewJson.write(review) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The review result is not in " + file + ": " + exception);
        }
    }

    /** The results in the order of their ends. A line that is not valid does not count. */
    public List<RecordedReview> read(int issueNumber) throws IOException {
        Path file = resolveFileOf(issueNumber);
        if (Files.notExists(file)) {
            return List.of();
        }
        // This constructor accepts a character that a crash cut, and Files.readString does not.
        String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        return content.lines().map(RecordedReviewJson::read).flatMap(Optional::stream).toList();
    }

    /** A worker that stops during a write leaves a line without a line end. */
    private static boolean endsWithCutLine(Path file) throws IOException {
        if (Files.notExists(file)) {
            return false;
        }
        try (RandomAccessFile content = new RandomAccessFile(file.toFile(), "r")) {
            if (content.length() == 0) {
                return false;
            }
            content.seek(content.length() - 1);
            return content.read() != '\n';
        }
    }

    private Path resolveFileOf(int issueNumber) {
        return folder.resolve("issue-" + issueNumber + ".jsonl");
    }
}
