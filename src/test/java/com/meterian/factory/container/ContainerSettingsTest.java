package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContainerSettingsTest {

    private static final ReadOnlyMount TOOLS = new ReadOnlyMount(Path.of("/opt/tools"), "/opt/tools");
    private static final ContainerSettings SETTINGS =
            new ContainerSettings("my-image:1", "6g", List.of(TOOLS), List.of());

    @Test
    void equalSettingsGiveTheSameHash() {
        ContainerSettings sameSettings = new ContainerSettings("my-image:1", "6g", List.of(TOOLS), List.of());

        assertThat(sameSettings.computeHash("sha256:1")).isEqualTo(SETTINGS.computeHash("sha256:1"));
    }

    /** Only the proxy uses the allowed hosts, so a change must not replace the container of an issue. */
    @Test
    void anotherAllowedHostGivesTheSameHash() {
        ContainerSettings otherHost = new ContainerSettings("my-image:1", "6g", List.of(TOOLS),
                List.of(new AllowedHost("example.com")));

        assertThat(otherHost.computeHash("sha256:1")).isEqualTo(SETTINGS.computeHash("sha256:1"));
    }

    @Test
    void eachChangeGivesAnotherHash() {
        String hash = SETTINGS.computeHash("sha256:1");

        assertThat(SETTINGS.computeHash("sha256:2")).isNotEqualTo(hash);
        assertThat(SETTINGS.computeHash("sha256:1", "next version")).isNotEqualTo(hash);
        assertThat(new ContainerSettings("my-image:2", "6g", List.of(TOOLS), List.of()).computeHash("sha256:1"))
                .isNotEqualTo(hash);
        assertThat(new ContainerSettings("my-image:1", "4g", List.of(TOOLS), List.of()).computeHash("sha256:1"))
                .isNotEqualTo(hash);
        assertThat(new ContainerSettings("my-image:1", "6g", List.of(), List.of()).computeHash("sha256:1"))
                .isNotEqualTo(hash);
    }
}
