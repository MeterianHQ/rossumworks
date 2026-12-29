package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.board.FactoryState;
import org.junit.jupiter.api.Test;

class FactoryStateTextTest {

    @Test
    void aRunningFactoryWithAnIssueInWorkIsRunning() {
        assertThat(FactoryStateText.describe(FactoryState.RUNNING, 1))
                .isEqualTo(new FactoryStateText("Running", "running"));
    }

    @Test
    void aRunningFactoryWithoutAnIssueInWorkIsPolling() {
        assertThat(FactoryStateText.describe(FactoryState.RUNNING, 0))
                .isEqualTo(new FactoryStateText("Polling", "polling"));
    }

    @Test
    void aStoppingAndAStoppedFactoryKeepTheirNames() {
        assertThat(FactoryStateText.describe(FactoryState.STOPPING, 1))
                .isEqualTo(new FactoryStateText("Stopping", "stopping"));
        assertThat(FactoryStateText.describe(FactoryState.STOPPED, 0))
                .isEqualTo(new FactoryStateText("Stopped", "stopped"));
    }
}
