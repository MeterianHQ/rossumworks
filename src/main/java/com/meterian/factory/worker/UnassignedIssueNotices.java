package com.meterian.factory.worker;

import java.util.HashSet;
import java.util.Set;

/**
 * The issues with a log line about their missing assignee, so that each poll does not write the line again. Only the
 * poll thread uses this class.
 */
final class UnassignedIssueNotices {

    private final Set<Integer> issuesWithNotice = new HashSet<>();

    /** @return true when the issue has no notice yet */
    boolean remember(int issueNumber) {
        return issuesWithNotice.add(issueNumber);
    }

    void forget(int issueNumber) {
        issuesWithNotice.remove(issueNumber);
    }

    /** An issue that left the poll needs no memory. */
    void forgetAllExcept(Set<Integer> issueNumbers) {
        issuesWithNotice.retainAll(issueNumbers);
    }
}
