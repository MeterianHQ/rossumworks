package com.meterian.factory.container;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The result files that the worker keeps on the host, in the folder result-files/issue-N of the work folder. */
final class HostResultFolder {

    private final Path folder;

    HostResultFolder(Path workFolder) {
        this.folder = workFolder.resolve("result-files");
    }

    boolean exists(int issueNumber, String fileName) {
        return Files.isRegularFile(locate(issueNumber, fileName));
    }

    byte[] read(int issueNumber, String fileName) throws IOException {
        return Files.readAllBytes(locate(issueNumber, fileName));
    }

    void write(int issueNumber, String fileName, byte[] content) throws IOException {
        Path file = locate(issueNumber, fileName);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }

    /** A missing file is not a failure. */
    void delete(int issueNumber, String fileName) throws IOException {
        Files.deleteIfExists(locate(issueNumber, fileName));
    }

    private Path locate(int issueNumber, String fileName) {
        return folder.resolve("issue-" + issueNumber).resolve(fileName);
    }
}
