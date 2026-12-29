package com.meterian.factory.agent;

import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.state.ActionType;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * One run of claude: the action that starts it, the session, the folder, the prompt, and the allowed
 * tools of the definition of the issue.
 *
 * @param readOnly true when the session gets only the tools that read files, also when the allowed tools can write
 * @param context  the facts that the environment of the issue needs before the run
 */
public record PhaseRequest(int issueNumber, ActionType action, UUID sessionId, boolean newSession,
                           Path workingDirectory, String prompt, List<String> allowedTools, boolean readOnly,
                           CommandContext context) {

    public PhaseRequest {
        allowedTools = List.copyOf(allowedTools);
    }

    public PhaseRequest(int issueNumber, ActionType action, UUID sessionId, boolean newSession,
                        Path workingDirectory, String prompt, List<String> allowedTools, CommandContext context) {
        this(issueNumber, action, sessionId, newSession, workingDirectory, prompt, allowedTools, false, context);
    }

    public PhaseRequest asReadOnly() {
        return new PhaseRequest(issueNumber, action, sessionId, newSession, workingDirectory, prompt, allowedTools,
                true, context);
    }
}
