package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.configuration.RepositoryName;
import org.junit.jupiter.api.Test;

class ContainerNamesTest {

    private final ContainerNames names = new ContainerNames(new RepositoryName("MeterianHQ", "RossumWorks"));

    @Test
    void theNameOfAContainerIsInLowerCase() {
        assertThat(names.nameIssueContainer(7)).isEqualTo("rossumworks-meterianhq-rossumworks-issue-7");
    }

    @Test
    void theIssuesOfOneFactoryShareTheVolumeOfClaude() {
        assertThat(names.nameClaudeVolume()).isEqualTo("rossumworks-meterianhq-rossumworks-claude");
    }
}
