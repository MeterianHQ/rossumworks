package com.meterian.factory.github;

import java.util.Optional;
import java.util.Set;

/**
 * A check run of GitHub on a commit, for example a job of GitHub Actions.
 *
 * @param name       the name of the check run
 * @param status     the status of GitHub, for example "queued", "in_progress", or "completed"
 * @param conclusion the conclusion of GitHub, for example "success" or "failure". Empty until the check run is
 *                   complete.
 * @param url        the link to the page of the check run on GitHub
 */
public record CheckRun(String name, String status, Optional<String> conclusion, String url) {

    private static final String COMPLETED_STATUS = "completed";
    private static final Set<String> PASSED_CONCLUSIONS = Set.of("success", "skipped", "neutral");
    private static final Set<String> CONCLUSIONS_WITHOUT_A_RESULT = Set.of("skipped", "cancelled");

    public boolean isComplete() {
        return COMPLETED_STATUS.equals(status);
    }

    /** A check run that GitHub skipped or cancelled gives no result of the build. */
    public boolean isSkippedOrCancelled() {
        return conclusion.filter(CONCLUSIONS_WITHOUT_A_RESULT::contains).isPresent();
    }

    /** A complete check run with a conclusion that is not success, skipped, or neutral is a failed check run. */
    public boolean hasFailed() {
        return isComplete() && conclusion.filter(PASSED_CONCLUSIONS::contains).isEmpty();
    }
}
