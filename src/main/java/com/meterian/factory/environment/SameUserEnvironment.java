package com.meterian.factory.environment;

import com.meterian.factory.agent.ClaudeCommand;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.ProcessGit;
import com.meterian.factory.process.ProcessGroup;
import com.meterian.factory.process.ProcessGroupLauncher;
import java.io.File;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the commands as the user of the worker, directly in the worktree. The commands and the worker use the same
 * files, so recover, prepare, collect, and remove do nothing.
 */
public final class SameUserEnvironment implements IssueEnvironment {

    private static final File EMPTY_INPUT = new File("/dev/null");

    private final Map<String, String> parentEnvironment;
    private final ProcessGroupLauncher processGroupLauncher = ProcessGroupLauncher.createForThisSystem();
    private final Git worktreeGit = new ProcessGit();
    private final ResultFiles resultFiles = new SameUserResultFiles();
    private final SessionFiles sessionFiles;
    private final LiveConversations liveConversations;
    private final LiveFolder liveFolder;

    /** @param parentEnvironment the variables of the worker; the commands get them without the credentials */
    public SameUserEnvironment(Path claudeHome, Path liveDirectory, Map<String, String> parentEnvironment) {
        this.parentEnvironment = Map.copyOf(parentEnvironment);
        this.sessionFiles = new SameUserSessionFiles(claudeHome);
        this.liveConversations = new SameUserLiveConversations(parentEnvironment);
        this.liveFolder = new SameUserLiveFolder(liveDirectory);
    }

    @Override
    public void recover(Path worktree) {
        // The files of an interrupted command are already in the worktree.
    }

    @Override
    public void prepare(Path worktree, CommandContext context) {
        // The worktree is ready for each command.
    }

    /** The process leads its own process group, so that a stop ends the group. */
    @Override
    public ProcessBuilder createProcess(IssueCommand command) {
        Map<String, String> variables = new LinkedHashMap<>(parentEnvironment);
        variables.putAll(command.variables());
        ProcessBuilder builder = processGroupLauncher.prepare(command.arguments(),
                ClaudeCommand.environment(variables));
        builder.directory(command.worktree().toFile());
        builder.redirectInput(switch (command.input()) {
            case FROM_WORKER -> ProcessBuilder.Redirect.PIPE;
            case NONE -> ProcessBuilder.Redirect.from(EMPTY_INPUT);
        });
        return builder;
    }

    @Override
    public void stop(Path worktree, Process process) {
        ProcessGroup.terminate(process);
    }

    @Override
    public void collect(Path worktree, CommandType type) {
        // The command wrote its files directly in the worktree.
    }

    @Override
    public List<String> takeNotes(Path worktree) {
        return List.of();
    }

    @Override
    public void remove(Path worktree) {
        // The worker removes the worktree with git.
    }

    @Override
    public Git worktreeGit() {
        return worktreeGit;
    }

    @Override
    public boolean usesBuildVariablesOfTheMachine() {
        return true;
    }

    @Override
    public ResultFiles resultFiles() {
        return resultFiles;
    }

    @Override
    public SessionFiles sessionFiles() {
        return sessionFiles;
    }

    @Override
    public LiveConversations liveConversations() {
        return liveConversations;
    }

    @Override
    public LiveFolder liveFolder() {
        return liveFolder;
    }
}
