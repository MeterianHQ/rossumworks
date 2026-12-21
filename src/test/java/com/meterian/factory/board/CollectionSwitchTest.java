package com.meterian.factory.board;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CollectionSwitchTest {

    @TempDir
    Path temporaryDirectory;

    private Path workDirectory() {
        return temporaryDirectory.resolve("work");
    }

    @Test
    void aNewFactoryCollectsNewIssues() {
        assertThat(new CollectionSwitch(workDirectory()).isPaused()).isFalse();
    }

    @Test
    void aPauseStaysAfterARestart() {
        CollectionSwitch collectionSwitch = new CollectionSwitch(workDirectory());

        collectionSwitch.pause();

        assertThat(collectionSwitch.isPaused()).isTrue();
        assertThat(new CollectionSwitch(workDirectory()).isPaused()).isTrue();
    }

    @Test
    void aResumeStaysAfterARestart() {
        CollectionSwitch collectionSwitch = new CollectionSwitch(workDirectory());
        collectionSwitch.pause();

        collectionSwitch.resume();

        assertThat(collectionSwitch.isPaused()).isFalse();
        assertThat(new CollectionSwitch(workDirectory()).isPaused()).isFalse();
    }

    @Test
    void aPauseDoesNotStopTheFactory() {
        new CollectionSwitch(workDirectory()).pause();

        assertThat(new FactorySwitch(workDirectory()).isStopRequested()).isFalse();
    }

    @Test
    void aPauseWithoutItsMarkerFileChangesNothing() throws IOException {
        Files.writeString(workDirectory(), "a file in the place of the work folder");
        CollectionSwitch collectionSwitch = new CollectionSwitch(workDirectory());

        assertThatThrownBy(collectionSwitch::pause).isInstanceOf(UncheckedIOException.class);

        assertThat(collectionSwitch.isPaused()).isFalse();
    }

    @Test
    void aResumeThatCannotDeleteTheMarkerFileChangesNothing() throws IOException {
        Path marker = workDirectory().resolve(CollectionSwitch.MARKER_NAME);
        Files.createDirectories(marker.resolve("a folder that is not empty"));
        CollectionSwitch collectionSwitch = new CollectionSwitch(workDirectory());

        assertThatThrownBy(collectionSwitch::resume).isInstanceOf(UncheckedIOException.class);

        assertThat(collectionSwitch.isPaused()).isTrue();
    }
}
