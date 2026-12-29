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
import com.meterian.factory.git.Git;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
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
    private volatile boolean failsEachPrepare;
    private volatile boolean failsEachCollect;
    private volatile boolean failsTheNextStop;
    private volatile boolean ignoresBuildVariablesOfTheMachine;
    private volatile Duration stopDelay = Duration.ZERO;
    private volatile Runnable stepDuringEachPrepare = () -> { };
    private volatile Runnable stepDuringEachCollect = () -> { };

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
        if (failsEachPrepare) {
            throw new UncheckedIOException(new IOException("the environment is not ready"));
        }
        environment.prepare(worktree, context);
        uncollectedCommand = Optional.of(context.type());
        stepDuringEachPrepare.run();
    }

    /** Runs the step of the test during each prepare, for example a stop while a container starts. */
    public void runDuringEachPrepare(Runnable step) {
        stepDuringEachPrepare = step;
    }

    /** The type of the last command, when no collect, recover, or remove came after its prepare. */
    public Optional<CommandType> uncollectedCommand() {
        return uncollectedCommand;
    }

    /** The next recover fails as a transfer that fails: the files stay in the environment. */
    public void failTheNextRecover() {
        failsTheNextRecover = true;
    }

    /** Each prepare fails, as with a Docker that does not answer. */
    public void failEachPrepare() {
        failsEachPrepare = true;
    }

    /** Each collect fails as a transfer that fails. */
    public void failEachCollect() {
        failsEachCollect = true;
    }

    /** Each stop takes this time, as the stop in a container. */
    public void delayEachStop(Duration delay) {
        stopDelay = delay;
    }

    @Override
    public ProcessBuilder createProcess(IssueCommand command) {
        recordStep("create-process", command.worktree());
        return environment.createProcess(command);
    }

    /** The next stop fails before it ends the process, as with a Docker that does not answer. */
    public void failTheNextStop() {
        failsTheNextStop = true;
    }

    /** The step comes at the end of the stop, so the steps show if a collect waits for this end. */
    @Override
    public void stop(Path worktree, Process process) {
        if (failsTheNextStop) {
            failsTheNextStop = false;
            recordStep("failed-stop", worktree);
            throw new UncheckedIOException(new IOException("Docker does not answer"));
        }
        environment.stop(worktree, process);
        waitForTheStopDelay();
        recordStep("stop", worktree);
    }

    private void waitForTheStopDelay() {
        try {
            Thread.sleep(stopDelay);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void collect(Path worktree, CommandType type) {
        recordStep("collect-" + type, worktree);
        if (failsEachCollect) {
            throw new UncheckedIOException(new IOException("the transfer failed"));
        }
        environment.collect(worktree, type);
        uncollectedCommand = Optional.empty();
        stepDuringEachCollect.run();
    }

    /** Runs the step of the test during each collect, for example a stop while the files come to the host. */
    public void runDuringEachCollect(Runnable step) {
        stepDuringEachCollect = step;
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
    public Git worktreeGit() {
        return environment.worktreeGit();
    }

    @Override
    public boolean usesBuildVariablesOfTheMachine() {
        return !ignoresBuildVariablesOfTheMachine && environment.usesBuildVariablesOfTheMachine();
    }

    /** Acts as an environment on another system, for example a container. */
    public void ignoreBuildVariablesOfTheMachine() {
        ignoresBuildVariablesOfTheMachine = true;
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
