package com.meterian.factory.merge;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.github.CheckRun;
import com.meterian.factory.github.CheckRunPage;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** One commit can have two check runs with the same name, for example from a workflow on push and on pull_request. */
class GitHubChecksTest {

    private static final List<String> REQUIRED_CHECKS = List.of("build");

    private static CheckRun completedCheckRun(String conclusion) {
        return new CheckRun("build", "completed", Optional.of(conclusion), "https://github.com/checks/" + conclusion);
    }

    private static CheckRun runningCheckRun() {
        return new CheckRun("build", "in_progress", Optional.empty(), "https://github.com/checks/running");
    }

    private static CheckRunPage pageOf(CheckRun... checkRuns) {
        return new CheckRunPage(checkRuns.length, List.of(checkRuns));
    }

    @Test
    void aSkippedCheckRunDoesNotHideAFailedCheckRunWithTheSameName() {
        CheckRun failed = completedCheckRun("failure");

        GitHubChecks checks = GitHubChecks.evaluate(pageOf(failed, completedCheckRun("skipped")), REQUIRED_CHECKS);

        assertThat(checks).isEqualTo(new GitHubChecks.Failed(List.of(failed)));
    }

    @Test
    void aCancelledCheckRunDoesNotCountNextToAPassedCheckRunWithTheSameName() {
        GitHubChecks checks = GitHubChecks.evaluate(
                pageOf(completedCheckRun("cancelled"), completedCheckRun("success")), REQUIRED_CHECKS);

        assertThat(checks).isEqualTo(new GitHubChecks.Passed());
    }

    @Test
    void aFailedCheckRunRefusesTheMergeAlsoNextToAPassedCheckRunWithTheSameName() {
        CheckRun failed = completedCheckRun("failure");

        GitHubChecks checks = GitHubChecks.evaluate(pageOf(completedCheckRun("success"), failed), REQUIRED_CHECKS);

        assertThat(checks).isEqualTo(new GitHubChecks.Failed(List.of(failed)));
    }

    @Test
    void aRunningCheckRunMakesTheMergeWaitAlsoNextToAPassedCheckRunWithTheSameName() {
        GitHubChecks checks = GitHubChecks.evaluate(pageOf(completedCheckRun("success"), runningCheckRun()),
                REQUIRED_CHECKS);

        assertThat(checks).isEqualTo(new GitHubChecks.NotComplete(List.of("build"), Optional.empty()));
    }

    @Test
    void aLoneCancelledCheckRunIsAFailure() {
        CheckRun cancelled = completedCheckRun("cancelled");

        GitHubChecks checks = GitHubChecks.evaluate(pageOf(cancelled), REQUIRED_CHECKS);

        assertThat(checks).isEqualTo(new GitHubChecks.Failed(List.of(cancelled)));
    }

    @Test
    void aLoneSkippedCheckRunPasses() {
        GitHubChecks checks = GitHubChecks.evaluate(pageOf(completedCheckRun("skipped")), REQUIRED_CHECKS);

        assertThat(checks).isEqualTo(new GitHubChecks.Passed());
    }
}
