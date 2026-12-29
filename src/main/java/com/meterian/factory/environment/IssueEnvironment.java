package com.meterian.factory.environment;

import com.meterian.factory.git.Git;
import java.nio.file.Path;
import java.util.List;

/**
 * The place where the sessions, the builds, and the live conversations of the issues run. The worktree names the
 * issue. A life-cycle step that fails throws an UncheckedIOException, so that the issue goes to the block state.
 */
public interface IssueEnvironment {

    /**
     * Recovers the files of a command that a stop of the worker interrupted. It runs before each action that does
     * not discard the files.
     */
    void recover(Path worktree);

    /** Makes the environment ready for a session, a build, or a live conversation. */
    void prepare(Path worktree, CommandContext context);

    /** Builds the process of the command. The caller sets the output and starts the process. */
    ProcessBuilder createProcess(IssueCommand command);

    /** Ends the command and the processes that it started. The process comes from createProcess. */
    void stop(Path worktree, Process process);

    /**
     * Brings the changed files to the worktree after a command, also after a command that failed. A command that
     * ends without this call keeps its files in the environment, and the next recover brings them.
     *
     * @param type the type that prepare got for this command
     */
    void collect(Path worktree, CommandType type);

    /** Gives the notes of the environment for the owner since the last call. Each note comes one time. */
    List<String> takeNotes(Path worktree);

    /** Removes the environment of an issue that is done or that starts again. */
    void remove(Path worktree);

    /** The git for all the commands of the worker in the worktrees. */
    Git worktreeGit();

    /** True when a build gets the variables of build.environment in worker.yaml. */
    boolean usesBuildVariablesOfTheMachine();

    ResultFiles resultFiles();

    SessionFiles sessionFiles();

    LiveConversations liveConversations();

    LiveFolder liveFolder();
}
