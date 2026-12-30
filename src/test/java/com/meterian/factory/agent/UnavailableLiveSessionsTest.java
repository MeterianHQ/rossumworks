package com.meterian.factory.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.environment.SameUserLiveFolder;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UnavailableLiveSessionsTest {

    private static final String MESSAGE =
            "The live mode is not available with the provider anthropic-api-key. Answer on GitHub.";

    @TempDir
    Path temporaryDirectory;

    private UnavailableLiveSessions sessions;

    @BeforeEach
    void createSessions() {
        LiveFiles liveFiles = new LiveFiles(new SameUserLiveFolder(temporaryDirectory.resolve("live")));
        liveFiles.install();
        sessions = new UnavailableLiveSessions(liveFiles);
    }

    @Test
    void refusesToOpenASession() {
        assertThatThrownBy(() -> sessions.open(7, UUID.randomUUID(), Path.of("/work"), List.of("Read")))
                .isInstanceOf(LiveSessionException.class)
                .hasMessage(MESSAGE);
    }

    @Test
    void refusesToOpenATerminal() {
        assertThatThrownBy(() -> sessions.openTerminal(7))
                .isInstanceOf(LiveSessionException.class)
                .hasMessage(MESSAGE);
    }

    @Test
    void hasNoOpenSession() {
        assertThat(sessions.isOpen(7)).isFalse();
    }

    @Test
    void keepsAContinueRequestUntilTheWorkerClearsIt() {
        sessions.requestContinue(7);
        boolean requestedBeforeTheClear = sessions.isContinueRequested(7);

        sessions.clearContinueRequest(7);

        assertThat(requestedBeforeTheClear).isTrue();
        assertThat(sessions.isContinueRequested(7)).isFalse();
    }
}
