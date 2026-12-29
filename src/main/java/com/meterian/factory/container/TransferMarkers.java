package com.meterian.factory.container;

import com.meterian.factory.environment.CommandType;
import com.meterian.factory.file.AtomicFileWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The transfer markers of the issues. A marker is a file on the host with the type of a command. It exists from the
 * start of the command until its files are on the host, also after a stop of the worker.
 */
final class TransferMarkers {

    private static final String PRIVATE_FILE_PERMISSIONS = "rw-------";
    private static final Pattern MARKER_NAME = Pattern.compile("issue-(\\d+)\\.in-container");

    private final Path folder;

    TransferMarkers(Path folder) {
        this.folder = folder;
    }

    void write(int issueNumber, CommandType type) {
        try {
            AtomicFileWriter.write(locate(issueNumber), type.name().getBytes(StandardCharsets.UTF_8),
                    PRIVATE_FILE_PERMISSIONS);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot write the transfer marker " + locate(issueNumber), exception);
        }
    }

    Optional<CommandType> read(int issueNumber) {
        Path file = locate(issueNumber);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(CommandType.valueOf(Files.readString(file).strip()));
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the transfer marker " + file, exception);
        } catch (IllegalArgumentException exception) {
            throw new UncheckedIOException(new IOException("The transfer marker " + file + " has an unknown type.",
                    exception));
        }
    }

    /** The issues that have a marker with this type. */
    Set<Integer> findIssues(CommandType type) {
        if (!Files.isDirectory(folder)) {
            return Set.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> MARKER_NAME.matcher(file.getFileName().toString()))
                    .filter(Matcher::matches)
                    .map(matcher -> Integer.valueOf(matcher.group(1)))
                    .filter(issueNumber -> read(issueNumber).equals(Optional.of(type)))
                    .collect(Collectors.toSet());
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the folder " + folder, exception);
        }
    }

    /** A missing marker is not a failure. */
    void delete(int issueNumber) {
        try {
            Files.deleteIfExists(locate(issueNumber));
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot delete the transfer marker " + locate(issueNumber), exception);
        }
    }

    private Path locate(int issueNumber) {
        return folder.resolve("issue-" + issueNumber + ".in-container");
    }
}
