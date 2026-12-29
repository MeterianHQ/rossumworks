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
        assertThat(names.nameClaudeVolume()).matches("rossumworks-meterianhq-rossumworks-claude-[0-9a-f]{12}")
                .isEqualTo(new ContainerNames(new RepositoryName("meterianhq", "rossumworks")).nameClaudeVolume());
    }

    /** The two repositories give the same prefix, but they must not share a login or the sessions. */
    @Test
    void twoRepositoriesWithTheSamePrefixHaveTwoVolumesOfClaude() {
        String first = new ContainerNames(new RepositoryName("a-b", "c")).nameClaudeVolume();
        String second = new ContainerNames(new RepositoryName("a", "b-c")).nameClaudeVolume();

        assertThat(first).startsWith("rossumworks-a-b-c-claude-").isNotEqualTo(second);
    }

    @Test
    void eachWorkFolderHasItsOwnStartNetwork() {
        assertThat(names.nameStartNetwork(Path.of("/work/first")))
                .matches("rossumworks-meterianhq-rossumworks-start-[0-9a-f]{12}")
                .isNotEqualTo(names.nameStartNetwork(Path.of("/work/second")));
    }
}
