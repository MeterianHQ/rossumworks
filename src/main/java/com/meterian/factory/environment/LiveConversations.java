package com.meterian.factory.environment;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** The place where tmux runs the live conversations. */
public interface LiveConversations {

    /**
     * False when tmux cannot run for the issue, so that no live conversation of the issue is open. A place that gives
     * no answer throws an UncheckedIOException, so that an open live conversation never counts as closed, and so that
     * the issue goes to the block state.
     */
    boolean canRunTmux(int issueNumber);

    /** Builds the process of a tmux command. The caller sets the input, and startTmux sets the output. */
    ProcessBuilder createTmuxProcess(int issueNumber, List<String> command);

    /** Starts a process of createTmuxProcess and receives its output. */
    TmuxProcess startTmux(ProcessBuilder builder) throws IOException;

    /** The command that a terminal window on the machine runs to show the tmux session. */
    List<String> createAttachCommand(int issueNumber, String tmuxServer, String sessionName);

    /** The folder with the files of the worktree, as the live conversation sees it. */
    Path locateWorktree(Path worktree);

    /** The options of the program env that remove the variables of tmux before the session gets its variables. */
    List<String> variableRemovalOptions();

    /** The variables of the claude session of a live conversation. No credential is in them. */
    Map<String, String> sessionVariables();
}
