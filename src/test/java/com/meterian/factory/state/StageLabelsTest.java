package com.meterian.factory.state;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.definition.StageNames;
import org.junit.jupiter.api.Test;

class StageLabelsTest {

    private static final int GITHUB_LABEL_MAXIMUM_LENGTH = 50;

    @Test
    void theLabelOfTheLongestStageFitsInAGitHubLabel() {
        String longestStage = "a".repeat(StageNames.MAXIMUM_LENGTH);

        assertThat(StageLabels.labelName(longestStage)).hasSize(GITHUB_LABEL_MAXIMUM_LENGTH);
    }
}
