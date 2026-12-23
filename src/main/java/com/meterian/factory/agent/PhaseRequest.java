package com.meterian.factory.agent;

import com.meterian.factory.state.ActionType;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * One run of claude: the action that starts it, the session, the folder, the prompt, and the allowed
 * tools of the definition of the issue.
 */
public record PhaseRequest(int issueNumber, ActionType action, UUID sessionId, boolean newSession,
                           Path workingDirectory, String prompt, List<String> allowedTools) {

    public PhaseRequest {
        allowedTools = List.copyOf(allowedTools);
    }
}
