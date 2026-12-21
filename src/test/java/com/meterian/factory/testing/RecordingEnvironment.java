package com.meterian.factory.testing;

import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.IssueCommand;
import com.meterian.factory.environment.IssueEnvironment;
import com.meterian.factory.environment.LiveConversations;
import com.meterian.factory.environment.LiveFolder;
import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.environment.SameUserEnvironment;
import com.meterian.factory.environment.SessionFiles;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** The environment of the mode same-user, which also records each life-cycle step with the name of the worktree. */
public final class RecordingEnvironment implements IssueEnvironment {

    private final IssueEnvironment environment;
    private final List<String> steps = new CopyOnWriteArrayList<>();
    private final List<String> notes = new CopyOnWriteArrayList<>();
    private volatile Optional<CommandType> uncollectedCommand = Optional.empty();
    private volatile boolean failsTheNextRecover;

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
        if (failsTheNextRecover) {
            failsTheNextRecover = false;
            throw new UncheckedIOException(new IOException("the transfer failed"));
        }
        environment.recover(worktree);
        uncollectedCommand = Optional.empty();
    }

    /** The step also has the type of the command and the target branch, and the reviews approved tree if any. */
    @Override
    public void prepare(Path worktree, CommandContext context) {
        String approvedTree = context.reviewsApprovedTree().map(tree -> "-" + tree).orElse("");
        recordStep("prepare-" + context.type() + "-" + context.targetBranch() + approvedTree, worktree);
        environment.prepare(worktree, context);
        uncollectedCommand = Optional.of(context.type());
    }

    /** The type of the last command, when no collect, recover, or remove came after its prepare. */
    public Optional<CommandType> uncollectedCommand() {
        return uncollectedCommand;
    }

    /** The next recover fails as a transfer that fails: the files stay in the environment. */
    public void failTheNextRecover() {
        failsTheNextRecover = true;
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
    public void collect(Path worktree, CommandType type) {
        recordStep("collect-" + type, worktree);
        environment.collect(worktree, type);
        uncollectedCommand = Optional.empty();
    }

    /** Acts as an environment that has a note for the issue. */
    public void addNote(String note) {
        notes.add(note);
    }

    @Override
    public List<String> takeNotes(Path worktree) {
        List<String> taken = List.copyOf(notes);
        notes.clear();
        return taken;
    }

    @Override
    public void remove(Path worktree) {
        recordStep("remove", worktree);
        environment.remove(worktree);
        uncollectedCommand = Optional.empty();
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
