package com.meterian.factory.environment;

import com.meterian.factory.agent.ClaudeCommand;
import com.meterian.factory.process.ChildEnvironment;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Runs tmux as the user of the worker, directly on the machine. */
public final class SameUserLiveConversations implements LiveConversations {

    private final Map<String, String> parentEnvironment;

    public SameUserLiveConversations(Map<String, String> parentEnvironment) {
        this.parentEnvironment = Map.copyOf(parentEnvironment);
    }

    @Override
    public boolean canRunTmux(int issueNumber) {
        return true;
    }

    @Override
    public ProcessBuilder createTmuxProcess(int issueNumber, List<String> command) {
        ProcessBuilder builder = new ProcessBuilder(command);
        ChildEnvironment.removeAnthropicCredentials(builder.environment());
        return builder;
    }

    @Override
    public TmuxProcess startTmux(ProcessBuilder builder) throws IOException {
        return SameUserTmuxProcess.start(builder);
    }

    @Override
    public List<String> createAttachCommand(int issueNumber, String tmuxServer, String sessionName) {
        return List.of("tmux", "-L", tmuxServer, "attach", "-t", sessionName);
    }

    @Override
    public Path locateWorktree(Path worktree) {
        return worktree;
    }

    /** The tmux server can have a credential of the worker, so no variable of it stays. */
    @Override
    public List<String> variableRemovalOptions() {
        return List.of("-i");
    }

    /** The same filter as a phase: no credential variable and no variable of a parent session. */
    @Override
    public Map<String, String> sessionVariables() {
        return ClaudeCommand.environment(parentEnvironment);
    }
}
