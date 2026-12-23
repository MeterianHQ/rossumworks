package com.meterian.factory.feature;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.github.GitHubClient;

/** The check of the feature issue. It needs no clone, so a wrong number leaves no work folder. */
public final class FeatureIssueCheck {

    private final GitHubClient gitHub;

    public FeatureIssueCheck(GitHubClient gitHub) {
        this.gitHub = gitHub;
    }

    /** @throws StartupException when the number does not name an open issue */
    public void verifyIsOpenIssue(int number) throws StartupException {
        switch (gitHub.findIssueKind(number)) {
            case MISSING -> throw new StartupException("The feature issue #" + number + " does not exist.");
            case CLOSED_ISSUE -> throw new StartupException("The feature issue #" + number
                    + " is closed. Open it, and start the worker again.");
            case PULL_REQUEST -> throw new StartupException("#" + number + " is a pull request, not an issue.");
            case OPEN_ISSUE -> {
            }
        }
    }
}
