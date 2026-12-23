package com.meterian.factory.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.Main.StartupException;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkFolderLockTest {

    private static final String LOCKED_LINE = "locked";

    @TempDir
    Path temporaryDirectory;

    private Path workDirectory;

    @BeforeEach
    void selectTheWorkFolder() {
        workDirectory = temporaryDirectory.resolve("parent").resolve("work-feature-170");
    }

    /** Another process that takes the lock, and keeps it until the test closes its input. */
    static final class LockingProgram {

        public static void main(String[] arguments) throws Exception {
            try (WorkFolderLock lock = WorkFolderLock.acquire(Path.of(arguments[0]))) {
                System.out.println(LOCKED_LINE);
                System.in.read();
            }
        }
    }

    @Test
    void refusesAWorkFolderOfAnotherProcess() throws Exception {
        Process otherWorker = startOtherWorker();
        try (BufferedReader output = otherWorker.inputReader()) {
            assertThat(output.readLine()).isEqualTo(LOCKED_LINE);

            assertRefusal();
        } finally {
            otherWorker.destroyForcibly().waitFor();
        }

        assertThatCode(() -> WorkFolderLock.acquire(workDirectory).close()).doesNotThrowAnyException();
    }

    @Test
    void refusesASecondLockInTheSameProcess() throws Exception {
        try (WorkFolderLock lock = WorkFolderLock.acquire(workDirectory)) {
            assertRefusal();
        }

        assertThatCode(() -> WorkFolderLock.acquire(workDirectory).close()).doesNotThrowAnyException();
    }

    @Test
    void tellsWhenTheWorkFolderCannotBeUsed() throws IOException {
        Files.createDirectories(workDirectory.getParent());
        Files.writeString(workDirectory, "A file, not a folder.");

        assertThatThrownBy(() -> WorkFolderLock.acquire(workDirectory)).isInstanceOf(StartupException.class)
                .hasMessageStartingWith("The worker cannot lock the work folder " + workDirectory + ": ");
    }

    private void assertRefusal() {
        assertThatThrownBy(() -> WorkFolderLock.acquire(workDirectory)).isInstanceOf(StartupException.class)
                .hasMessage("A worker already uses the work folder " + workDirectory + ".");
    }

    private Process startOtherWorker() throws IOException {
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), LockingProgram.class.getName(),
                workDirectory.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    }
}
