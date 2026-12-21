package com.meterian.factory.testing;

import com.meterian.factory.environment.IssueCommand;
import com.meterian.factory.environment.IssueEnvironment;
import com.meterian.factory.environment.LiveConversations;
import com.meterian.factory.environment.LiveFolder;
import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.environment.SameUserEnvironment;
import com.meterian.factory.environment.SessionFiles;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** The environment of the mode same-user, which also records each life-cycle step with the name of the worktree. */
public final class RecordingEnvironment implements IssueEnvironment {

    private final IssueEnvironment environment;
    private final List<String> steps = new CopyOnWriteArrayList<>();

    public RecordingEnvironment(IssueEnvironment environment) {
        this.environment = environment;
    }

    /** The real environment of the mode same-user, with its claude home and its live folder in the folder. */
    public static SameUserEnvironment createSameUser(Path folder, Map<String, String> parentEnvironment) {
        return new SameUserEnvironment(folder.resolve("claude-home"), folder.resolve("live"), parentEnvironment);
    }

    public List<String> steps() {
        return List.copyOf(steps);
    }

    /** Adds a step of the test, for example the start of an agent session. */
    public void recordStep(String name, Path worktree) {
        steps.add(name + " " + worktree.getFileName());
    }

    @Override
    public void recover(Path worktree) {
        recordStep("recover", worktree);
        environment.recover(worktree);
    }

    @Override
    public void prepare(Path worktree) {
        recordStep("prepare", worktree);
        environment.prepare(worktree);
    }

    @Override
    public ProcessBuilder createProcess(IssueCommand command) {
        recordStep("create-process", command.worktree());
        return environment.createProcess(command);
    }

    @Override
    public void stop(Path worktree, Process process) {
        environment.stop(worktree, process);
    }

    @Override
    public void collect(Path worktree) {
        recordStep("collect", worktree);
        environment.collect(worktree);
    }

    @Override
    public void remove(Path worktree) {
        recordStep("remove", worktree);
        environment.remove(worktree);
    }

    @Override
    public ResultFiles resultFiles() {
        return environment.resultFiles();
    }

    @Override
    public SessionFiles sessionFiles() {
        return environment.sessionFiles();
    }

    @Override
    public LiveConversations liveConversations() {
        return environment.liveConversations();
    }

    @Override
    public LiveFolder liveFolder() {
        return environment.liveFolder();
    }
}
