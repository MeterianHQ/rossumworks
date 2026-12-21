package com.meterian.factory.container;

import com.meterian.factory.agent.ClaudeCommand;
import com.meterian.factory.environment.CommandInput;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.IssueCommand;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** The processes of the sessions and the builds in the containers. On the host, each one is a docker exec. */
final class ContainerProcesses {

    private static final System.Logger LOGGER = System.getLogger(ContainerProcesses.class.getName());
    private static final File EMPTY_INPUT = new File("/dev/null");
    private static final String GROUP_FILE = "/tmp/rossumworks-command.group";
    private static final String LOCALE = "C.UTF-8";
    /** The script waits 2 seconds or less. A program of the agent on the PATH can make it longer. */
    private static final Duration END_REQUEST_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration CLIENT_END_TIMEOUT = Duration.ofSeconds(1);

    /**
     * Parameters: the group file, and then the command. The command leads its own process group. The script waits for
     * it and gives its exit code. The last line keeps the shell: without it, the shell could replace itself with
     * setsid, and setsid would then not wait.
     */
    private static final String LAUNCH = """
            rm -rf "$1"
            setsid sh -c 'echo $$ > "$1"; shift; exec "$@"' factory "$@"
            exit $?
            """;

    /** Parameter: the group file. The agent can change this file, so the restart of the container is the sure stop. */
    private static final String REQUEST_END = """
            group=$(cat "$1" 2> /dev/null)
            case "$group" in ''|*[!0-9]*) exit 0;; esac
            kill -TERM "-$group" 2> /dev/null || exit 0
            attempt=0
            while [ "$attempt" -lt 20 ] && kill -0 "-$group" 2> /dev/null; do
              sleep 0.1
              attempt=$((attempt + 1))
            done
            """;

    private final DockerCommand docker;

    ContainerProcesses(DockerCommand docker) {
        this.docker = docker;
    }

    /** The command runs in the clone of the agent. It gets no variable of the worker. */
    ProcessBuilder create(String containerName, IssueCommand command) {
        boolean readsInput = command.input() == CommandInput.FROM_WORKER;
        List<String> arguments = new ArrayList<>(List.of("container", "exec"));
        if (readsInput) {
            arguments.add("--interactive");
        }
        arguments.addAll(List.of("--workdir",
                ContainerClone.locate(WorkspaceLayout.issueNumberOf(command.worktree()))));
        createVariables(command).forEach((name, value) -> arguments.addAll(List.of("--env", name + "=" + value)));
        arguments.addAll(List.of(containerName, "sh", "-c", LAUNCH, "factory", GROUP_FILE));
        arguments.addAll(command.arguments());
        return docker.createLongProcess(arguments).redirectInput(
                readsInput ? ProcessBuilder.Redirect.PIPE : ProcessBuilder.Redirect.from(EMPTY_INPUT));
    }

    /** HOME, PATH, and the variables of the tools come from the image. A build does not get the folder of claude. */
    private static Map<String, String> createVariables(IssueCommand command) {
        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("LANG", LOCALE);
        if (command.type() != CommandType.BUILD) {
            variables.put("CLAUDE_CONFIG_DIR", ClaudeVolume.FOLDER);
        }
        variables.putAll(ClaudeCommand.environment(command.variables()));
        return variables;
    }

    /**
     * Asks the command to end, so that claude can save its session, and then ends the docker exec on the host. Other
     * processes can still run in the container after this call, so the caller restarts the container.
     */
    void requestEnd(String containerName, Process process) {
        if (process.isAlive()) {
            sendTheEndRequest(containerName);
            endTheClient(process);
        }
    }

    /** A failure does not stop the restart, which ends each process. */
    private void sendTheEndRequest(String containerName) {
        try {
            new ContainerShell(docker, containerName, END_REQUEST_TIMEOUT).run(REQUEST_END, GROUP_FILE);
        } catch (DockerException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The command in the container {0} did not get the signal: {1}",
                    containerName, exception.getMessage());
        }
    }

    /** A client that did not start its command yet must not start it after the restart of the container. */
    private static void endTheClient(Process process) {
        try {
            if (!process.waitFor(CLIENT_END_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly().waitFor();
            }
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }
}
