package com.meterian.factory.environment;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** The place where tmux runs the live conversations. */
public interface LiveConversations {

    /**
     * False when tmux cannot run for the issue, so that no live conversation of the issue is open. A place that gives
     * no answer throws an exception, so that an open live conversation never counts as closed.
     */
    boolean canRunTmux(int issueNumber);

    /** Builds the process of a tmux command. The caller sets the input and the output, and starts the process. */
    ProcessBuilder createTmuxProcess(int issueNumber, List<String> command);

    /** The command that a terminal window on the machine runs to show the tmux session. */
    List<String> createAttachCommand(int issueNumber, String tmuxServer, String sessionName);

    /** The folder with the files of the worktree, as the live conversation sees it. */
    Path locateWorktree(Path worktree);

    /** The options of the program env that remove the variables of tmux before the session gets its variables. */
    List<String> variableRemovalOptions();

    /** The variables of the claude session of a live conversation. No credential is in them. */
    Map<String, String> sessionVariables();
}
