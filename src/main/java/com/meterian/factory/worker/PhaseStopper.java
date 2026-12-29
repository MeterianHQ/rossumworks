package com.meterian.factory.worker;

import com.meterian.factory.agent.AgentRunner;
import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.build.BuildRunner;
import com.meterian.factory.workflow.LiveFileCollector;
import com.meterian.factory.workflow.WorkspaceLayout;

/** Stops the work of the factory on an issue: the agent phase, the build, and the live session. */
public final class PhaseStopper {

    private static final System.Logger LOGGER = System.getLogger(PhaseStopper.class.getName());

    private final AgentRunner agentRunner;
    private final BuildRunner buildRunner;
    private final WorkspaceLayout layout;
    private final LiveSessions liveSessions;
    private final LiveFileCollector liveFileCollector;

    public PhaseStopper(AgentRunner agentRunner, BuildRunner buildRunner, WorkspaceLayout layout,
                        LiveSessions liveSessions, LiveFileCollector liveFileCollector) {
        this.agentRunner = agentRunner;
        this.buildRunner = buildRunner;
        this.layout = layout;
        this.liveSessions = liveSessions;
        this.liveFileCollector = liveFileCollector;
    }

    /** A block stops all the work on the issue, also the live session of the owner. */
    public void stopIssue(int issueNumber) {
        stopRunningWork(issueNumber);
        closeLiveSession(issueNumber);
    }

    /**
     * Stops an issue whose loop still runs. The loop can still open the live session or use its files, so this does
     * not collect them. The caller calls closeLiveSession after the end of the loop.
     */
    public void stopIssueInWork(int issueNumber) {
        stopRunningWorkOfABlockedIssue(issueNumber);
        tryToClose(issueNumber);
    }

    /**
     * A stop of the worker keeps the live session: tmux keeps it, and the next worker finds it again. A stop that
     * fails, for example with a Docker that does not answer, does not stop the other steps. The issue gets its
     * block, and the next action recovers the files.
     */
    public void stopRunningWork(int issueNumber) {
        runAndLogFailure(issueNumber, "agent session", () -> agentRunner.stopPhase(issueNumber));
        runAndLogFailure(issueNumber, "build", () -> buildRunner.stopBuild(layout.worktree(issueNumber)));
    }

    /**
     * Stops an issue whose loop runs, and refuses each later agent phase of the issue until the release of its
     * block. Between two reviews, no phase runs, so only the refusal stops the next review.
     */
    private void stopRunningWorkOfABlockedIssue(int issueNumber) {
        agentRunner.refusePhasesOf(issueNumber);
        stopRunningWork(issueNumber);
    }

    /** The loop of the issue ended, or the block of the issue went away: the next phases of the issue can start. */
    public void releaseBlock(int issueNumber) {
        agentRunner.acceptPhasesOf(issueNumber);
    }

    /** After this call, no new agent phase and no new build starts. The running builds end. */
    public void refuseNewWork() {
        agentRunner.refuseNewPhases();
        buildRunner.stopAllBuilds();
    }

    private static void runAndLogFailure(int issueNumber, String work, Runnable stop) {
        try {
            stop.run();
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The {0} of the issue #{1} did not stop: {2}", work,
                    issueNumber, exception.getMessage());
        }
    }

    /** Closes the live session, and brings its files to the worktree. A session that did not close keeps its files. */
    public void closeLiveSession(int issueNumber) {
        if (tryToClose(issueNumber)) {
            liveFileCollector.collectAfterTheClose(layout.worktree(issueNumber));
        }
    }

    /** A failure of tmux never stops the block: the issue still goes to the block target. */
    private boolean tryToClose(int issueNumber) {
        try {
            liveSessions.close(issueNumber);
            return true;
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The live session of the issue #{0} did not close: {1}",
                    issueNumber, exception.getMessage());
            return false;
        }
    }
}
