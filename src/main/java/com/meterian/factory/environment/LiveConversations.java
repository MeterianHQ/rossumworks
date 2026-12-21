package com.meterian.factory.environment;

import java.util.List;
import java.util.Map;

/** The place where tmux runs the live conversations. */
public interface LiveConversations {

    /** Builds the process of a tmux command. The caller sets the input and the output, and starts the process. */
    ProcessBuilder createTmuxProcess(int issueNumber, List<String> command);

    /** The command that a terminal window on the machine runs to show the tmux session. */
    List<String> createAttachCommand(int issueNumber, String tmuxServer, String sessionName);

    /** The variables of the claude session of a live conversation. No credential is in them. */
    Map<String, String> sessionVariables();
}
