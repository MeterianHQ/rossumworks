package com.meterian.factory.agent;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClaudeVersionTest {

    @ParameterizedTest
    @ValueSource(strings = {"2.1.277", "2.1.357", "2.2.0", "3.0.0"})
    void aNewVersionReportsTheTotalOfTheSession(String text) {
        assertThat(ClaudeVersion.parse(text).orElseThrow().reportsSessionTotal()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"2.1.276", "2.1.99", "2.0.300", "1.9.999"})
    void anOldVersionReportsTheCostOfThePhase(String text) {
        assertThat(ClaudeVersion.parse(text).orElseThrow().reportsSessionTotal()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "unknown", "2.1", "2.1.x", "2.1.99999999999"})
    void aTextThatIsNotAVersionGivesNoVersion(String text) {
        assertThat(ClaudeVersion.parse(text)).isEmpty();
    }

    @Test
    void readsTheThreeNumbers() {
        assertThat(ClaudeVersion.parse("2.1.357")).contains(new ClaudeVersion(2, 1, 357));
    }
}
