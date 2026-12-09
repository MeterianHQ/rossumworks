package com.meterian.factory.worker;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The last reason why each issue did not start. The log gets a line only when the reason of an issue changes, so
 * that a queued issue does not write the same line at each poll.
 */
final class StartRefusals {

    private final Map<Integer, String> lastReasons = new HashMap<>();

    /** @return true when the reason is not the last reason of the issue */
    synchronized boolean rememberReason(int issueNumber, String reason) {
        return !Objects.equals(lastReasons.put(issueNumber, reason), reason);
    }

    /** The issue started, so its next refusal writes a line again. */
    synchronized void forget(int issueNumber) {
        lastReasons.remove(issueNumber);
    }

    /** An issue that left the poll needs no memory. */
    synchronized void forgetAllExcept(Set<Integer> issueNumbers) {
        lastReasons.keySet().retainAll(issueNumbers);
    }
}
