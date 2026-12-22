package com.meterian.factory.feature;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.testing.FakeGitHubClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FeatureIssueCheckTest {

    private static final int FEATURE_ISSUE = 170;

    private final FakeGitHubClient gitHub = new FakeGitHubClient();
    private final FeatureIssueCheck check = new FeatureIssueCheck(gitHub);

    @BeforeEach
    void addTheFeatureIssue() {
        gitHub.addIssue(FEATURE_ISSUE, "Isolation", "The feature.");
    }

    @Test
    void acceptsAnOpenIssue() {
        assertThatCode(() -> check.verifyIsOpenIssue(FEATURE_ISSUE)).doesNotThrowAnyException();
    }

    @Test
    void refusesAMissingIssue() {
        assertRefusal(171, "The feature issue #171 does not exist.");
    }

    @Test
    void refusesAClosedIssue() {
        gitHub.closeIssueByAPerson(FEATURE_ISSUE);

        assertRefusal(FEATURE_ISSUE, "The feature issue #170 is closed. Open it, and start the worker again.");
    }

    @Test
    void refusesAPullRequest() {
        int number = gitHub.createPullRequest("some-branch", "main", "A change", "The change.").number();

        assertRefusal(number, "#" + number + " is a pull request, not an issue.");
    }

    private void assertRefusal(int number, String message) {
        assertThatThrownBy(() -> check.verifyIsOpenIssue(number))
                .isInstanceOf(StartupException.class)
                .hasMessage(message);
    }
}
