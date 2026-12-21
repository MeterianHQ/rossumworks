package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.configuration.RepositoryName;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ContainerNamesTest {

    private final ContainerNames names = new ContainerNames(new RepositoryName("MeterianHQ", "RossumWorks"));

    @Test
    void theNameOfAContainerIsInLowerCase() {
        assertThat(names.nameIssueContainer(7)).isEqualTo("rossumworks-meterianhq-rossumworks-issue-7");
    }

    /** The proxy stays after the last issue, so it must not block a factory with another work folder. */
    @Test
    void eachWorkFolderHasItsOwnProxy() {
        String name = names.nameProxyContainer(Path.of("/work/first"));

        assertThat(name).matches("rossumworks-meterianhq-rossumworks-proxy-[0-9a-f]{12}")
                .isEqualTo(names.nameProxyContainer(Path.of("/work/first")))
                .isNotEqualTo(names.nameProxyContainer(Path.of("/work/second")));
    }

    @Test
    void theIssuesOfOneFactoryShareTheVolumeOfClaude() {
        assertThat(names.nameClaudeVolume()).isEqualTo("rossumworks-meterianhq-rossumworks-claude");
    }
}
