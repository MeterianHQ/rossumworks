package com.meterian.factory.agent;

import com.meterian.factory.environment.CommandContext;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * One run of claude: the session, the folder, the prompt, and the allowed tools of the definition of the issue.
 *
 * @param context the facts that the environment of the issue needs before the run
 */
public record PhaseRequest(int issueNumber, UUID sessionId, boolean newSession, Path workingDirectory, String prompt,
                           List<String> allowedTools, CommandContext context) {

    public PhaseRequest {
        allowedTools = List.copyOf(allowedTools);
    }
}
