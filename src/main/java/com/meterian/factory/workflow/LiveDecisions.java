package com.meterian.factory.workflow;

import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.github.GitHubClient;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Posts the decisions that the agent wrote in a live conversation as a comment on the issue. Call it only at the end
 * of a conversation: at another time, the agent can write the file without the owner.
 */
public final class LiveDecisions {

    private static final System.Logger LOGGER = System.getLogger(LiveDecisions.class.getName());

    private final GitHubClient gitHub;
    private final ResultFiles resultFiles;

    public LiveDecisions(GitHubClient gitHub, ResultFiles resultFiles) {
        this.gitHub = gitHub;
        this.resultFiles = resultFiles;
    }

    /** The file goes away only after the comment, so a failure of GitHub or of the read never loses the decisions. */
    public void post(int issueNumber, Path worktree) {
        FactoryFolder factoryFolder = new FactoryFolder(resultFiles, worktree);
        Optional<String> decisions = factoryFolder.readDecisions();
        if (decisions.isPresent()) {
            gitHub.createComment(issueNumber, DecisionsComment.render(decisions.get()));
            factoryFolder.deleteDecisions();
        } else if (factoryFolder.hasDecisionsFile()) {
            LOGGER.log(System.Logger.Level.WARNING, "The decisions file of the issue #{0} is empty, too large, or not "
                    + "readable, so the worker posts no decisions.", issueNumber);
        }
    }
}
