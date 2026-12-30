package com.meterian.factory.workflow;

import com.meterian.factory.state.IssueRecord;

/** The rule of Continue, for the page and for the label factory:continue. */
public final class ContinueCheck {

    private ContinueCheck() {
    }

    /** A live conversation and a state without an action end with a continue request. */
    public static boolean waitsForContinue(IssueRecord record) {
        return record.live().isPresent() || record.action().isEmpty();
    }
}
