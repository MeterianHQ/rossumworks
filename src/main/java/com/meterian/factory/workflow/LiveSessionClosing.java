package com.meterian.factory.workflow;

import com.meterian.factory.agent.LiveSessions;
import java.nio.file.Path;

/** Closes a live session after a failure. A failure of the close never hides the first failure. */
final class LiveSessionClosing {

    private LiveSessionClosing() {
    }

    static void closeAfterAFailure(LiveSessions liveSessions, LiveFileCollector fileCollector, int issueNumber,
                                   Path worktree, RuntimeException failure) {
        try {
            liveSessions.close(issueNumber);
            fileCollector.collectAfterTheClose(worktree);
        } catch (RuntimeException closeFailure) {
            failure.addSuppressed(closeFailure);
        }
    }
}
