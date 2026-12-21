package com.meterian.factory.container;

import com.meterian.factory.environment.LiveConversations;
import com.meterian.factory.environment.TmuxProcess;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Runs tmux in the container of the issue. Each tmux command is a docker exec. */
final class ContainerLiveConversations implements LiveConversations {

    private static final System.Logger LOGGER = System.getLogger(ContainerLiveConversations.class.getName());
    /** Without this locale, tmux shows an underscore for each character that is not ASCII. */
    private static final String LOCALE_VARIABLE = "LANG=" + ContainerProcesses.LOCALE;
    private static final String CLAUDE_FOLDER_VARIABLE = "CLAUDE_CONFIG_DIR";
    /** The script waits 2 seconds or less. A program of the agent on the PATH can make it longer. */
    private static final Duration END_TIMEOUT = Duration.ofSeconds(5);

    /** Parameter: a variable that only the session and its processes have. */
    private static final String WAIT_FOR_THE_END = """
            attempt=0
            while [ "$attempt" -lt 20 ] && grep -qs "$1=" /proc/[0-9]*/environ; do
              sleep 0.1
              attempt=$((attempt + 1))
            done
            """;

    private final DockerCommand docker;
    private final IssueContainers containers;

    ContainerLiveConversations(DockerCommand docker, IssueContainers containers) {
        this.docker = docker;
        this.containers = containers;
    }

    /** A container that does not run has no process, thus no live conversation. */
    @Override
    public boolean canRunTmux(int issueNumber) {
        return containers.isRunning(issueNumber);
    }

    @Override
    public ProcessBuilder createTmuxProcess(int issueNumber, List<String> command) {
        List<String> arguments = new ArrayList<>(List.of("container", "exec", "--env", LOCALE_VARIABLE,
                containers.nameContainer(issueNumber)));
        arguments.addAll(command);
        return docker.createLongProcess(arguments);
    }

    @Override
    public TmuxProcess startTmux(ProcessBuilder builder) throws IOException {
        return ContainerTmuxProcess.start(builder);
    }

    /** The end of a docker exec leaves its tmux client in the container, so the option -d detaches the old client. */
    @Override
    public List<String> createAttachCommand(int issueNumber, String tmuxServer, String sessionName) {
        return docker.createCommand(List.of("exec", "-it", "--env", LOCALE_VARIABLE,
                containers.nameContainer(issueNumber), "tmux", "-L", tmuxServer, "attach", "-d", "-t", sessionName));
    }

    @Override
    public Path locateWorktree(Path worktree) {
        return Path.of(ContainerClone.locate(WorkspaceLayout.issueNumberOf(worktree)));
    }

    /** The other variables stay, because they come from the image and from the options of the container. */
    @Override
    public List<String> variableRemovalOptions() {
        return List.of("-u", "TMUX", "-u", "TMUX_PANE", "-u", "TERM_PROGRAM", "-u", "TERM_PROGRAM_VERSION");
    }

    @Override
    public Map<String, String> sessionVariables() {
        return Map.of("LANG", ContainerProcesses.LOCALE, CLAUDE_FOLDER_VARIABLE, ClaudeVolume.FOLDER);
    }

    /**
     * Gives claude the time to save its session after the close of tmux. A failure is not important, because the
     * caller restarts the container.
     */
    void waitForTheEnd(int issueNumber) {
        String containerName = containers.nameContainer(issueNumber);
        try {
            new ContainerShell(docker, containerName, END_TIMEOUT).run(WAIT_FOR_THE_END, CLAUDE_FOLDER_VARIABLE);
        } catch (DockerException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The wait for the live conversation in the container {0} failed: {1}",
                    containerName, exception.getMessage());
        }
    }
}
