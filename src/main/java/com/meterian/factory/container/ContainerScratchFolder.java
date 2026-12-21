package com.meterian.factory.container;

import com.meterian.factory.workflow.ScratchFolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** The folder .factory-work in the clone of the agent. The agent can write each file of it. */
final class ContainerScratchFolder {

    private static final int MAXIMUM_BYTES = 1_000_000;

    private static final String PRESENT = "present";
    private static final String CHECK = """
            if [ -f "$1" ] && [ ! -L "$1" ]; then echo present; fi
            """;
    private static final String READ = """
            if [ ! -f "$1" ] || [ -L "$1" ]; then echo "The file is missing." >&2; exit 1; fi
            head -c "$2" "$1"
            """;
    /** The script removes the old file first, so that it does not write through a symbolic link. */
    private static final String WRITE = """
            set -eu
            mkdir -p "$(dirname "$1")"
            rm -rf "$1"
            cat > "$1"
            """;
    private static final String DELETE = """
            rm -rf "$1"
            """;

    private final ContainerShell shell;
    private final int issueNumber;

    ContainerScratchFolder(ContainerShell shell, int issueNumber) {
        this.shell = shell;
        this.issueNumber = issueNumber;
    }

    /** True only for a regular file. A symbolic link counts as a missing file. */
    boolean exists(String fileName) {
        return shell.run(CHECK, locate(fileName)).equals(PRESENT);
    }

    /** A missing file and a file of more than 1 MB are failures. */
    byte[] read(String fileName) throws IOException {
        return readWithinTheMaximum(fileName)
                .orElseThrow(() -> new IOException("The result file " + fileName + " is larger than 1 MB."));
    }

    /** Empty for a file of more than 1 MB. A missing file is a failure. */
    Optional<byte[]> readWithinTheMaximum(String fileName) throws IOException {
        Path copy = Files.createTempFile("factory-result", ".copy");
        try {
            boolean isComplete = shell.writeOutput(copy, MAXIMUM_BYTES, READ, locate(fileName),
                    String.valueOf(MAXIMUM_BYTES + 1));
            return isComplete ? Optional.of(Files.readAllBytes(copy)) : Optional.empty();
        } finally {
            Files.deleteIfExists(copy);
        }
    }

    void write(String fileName, byte[] content) throws IOException {
        Path copy = Files.createTempFile("factory-result", ".copy");
        try {
            Files.write(copy, content);
            shell.runWithInput(copy, WRITE, locate(fileName));
        } finally {
            Files.deleteIfExists(copy);
        }
    }

    /** A missing file is not a failure. */
    void delete(String fileName) {
        shell.run(DELETE, locate(fileName));
    }

    private String locate(String fileName) {
        return ContainerClone.locate(issueNumber) + "/" + ScratchFolder.NAME + "/" + fileName;
    }
}
