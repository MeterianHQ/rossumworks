package com.meterian.factory.worker;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class UnassignedIssueNoticesTest {

    private final UnassignedIssueNotices notices = new UnassignedIssueNotices();

    @Test
    void eachIssueGetsOneNotice() {
        assertThat(notices.remember(7)).isTrue();
        assertThat(notices.remember(7)).isFalse();
        assertThat(notices.remember(8)).isTrue();
    }

    @Test
    void aForgottenIssueGetsItsNoticeAgain() {
        notices.remember(7);

        notices.forget(7);

        assertThat(notices.remember(7)).isTrue();
    }

    @Test
    void onlyTheKeptIssuesRememberTheirNotice() {
        notices.remember(7);
        notices.remember(8);

        notices.forgetAllExcept(Set.of(8));

        assertThat(notices.remember(7)).isTrue();
        assertThat(notices.remember(8)).isFalse();
    }
}
