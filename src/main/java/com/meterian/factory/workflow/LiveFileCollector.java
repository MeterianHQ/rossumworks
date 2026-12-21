package com.meterian.factory.workflow;

import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.IssueEnvironment;
import java.nio.file.Path;

/**
 * Brings the files of a live conversation to the worktree when something other than the continue closed it, for
 * example a block. The caller closes the conversation first.
 */
public final class LiveFileCollector {

    private static final System.Logger LOGGER = System.getLogger(LiveFileCollector.class.getName());

    private final IssueEnvironment environment;

    public LiveFileCollector(IssueEnvironment environment) {
        this.environment = environment;
    }

    /** A failure only writes a log line: the files stay in the environment, and the next recover brings them. */
    public void collectAfterTheClose(Path worktree) {
        try {
            environment.collect(worktree, CommandType.LIVE_CONVERSATION);
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The files of the live conversation in {0} did not arrive: {1}",
                    worktree.getFileName(), exception.getMessage());
        }
    }
}
