package com.meterian.factory.agent;

import java.io.UncheckedIOException;

/**
 * The session ended, but its files did not come to the worktree. The session used the subscription or the budget, so
 * the exception keeps its report for the phase guard. The files stay in the environment for the next recover.
 */
public final class UncollectedSessionException extends UncheckedIOException {

    private final transient SessionReport report;

    /** @param failure the failure of the collect, with its message for the owner */
    public UncollectedSessionException(SessionReport report, UncheckedIOException failure) {
        super(failure.getMessage(), failure.getCause());
        this.report = report;
    }

    public SessionReport report() {
        return report;
    }
}
