package com.meterian.factory.github;

/**
 * GitHub refuses the read of the check runs with 403 or 404, and not because of the rate limit. A new attempt
 * gets the same answer, for example when the token has no permission "Checks: read".
 */
public final class CheckRunsRefusedException extends GitHubException {

    private final int statusCode;

    public CheckRunsRefusedException(String message, int statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    public int statusCode() {
        return statusCode;
    }
}
