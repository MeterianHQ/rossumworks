package com.meterian.factory.worker;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class StartRefusalsTest {

    private static final String NO_FREE_SLOT = "no free slot of parallel-issues.";
    private final StartRefusals refusals = new StartRefusals();

    @Test
    void theFirstReasonIsNew() {
        assertThat(refusals.rememberReason(7, NO_FREE_SLOT)).isTrue();
    }

    @Test
    void theSameReasonAgainIsNotNew() {
        refusals.rememberReason(7, NO_FREE_SLOT);

        assertThat(refusals.rememberReason(7, NO_FREE_SLOT)).isFalse();
    }

    @Test
    void aChangedReasonIsNew() {
        refusals.rememberReason(7, NO_FREE_SLOT);

        assertThat(refusals.rememberReason(7, "the worker stops.")).isTrue();
    }

    @Test
    void eachIssueHasItsOwnReason() {
        refusals.rememberReason(7, NO_FREE_SLOT);

        assertThat(refusals.rememberReason(8, NO_FREE_SLOT)).isTrue();
    }

    @Test
    void aForgottenIssueGetsItsReasonAgain() {
        refusals.rememberReason(7, NO_FREE_SLOT);

        refusals.forget(7);

        assertThat(refusals.rememberReason(7, NO_FREE_SLOT)).isTrue();
    }

    @Test
    void onlyTheKeptIssuesRememberTheirReason() {
        refusals.rememberReason(7, NO_FREE_SLOT);
        refusals.rememberReason(8, NO_FREE_SLOT);

        refusals.forgetAllExcept(Set.of(8));

        assertThat(refusals.rememberReason(7, NO_FREE_SLOT)).isTrue();
        assertThat(refusals.rememberReason(8, NO_FREE_SLOT)).isFalse();
    }
}
