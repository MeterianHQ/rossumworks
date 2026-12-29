package com.meterian.factory.container;

import com.meterian.factory.agent.ShellQuoting;
import com.meterian.factory.usage.UsageProbe;
import java.util.ArrayList;
import java.util.List;

/**
 * The container of the usage session at start. It has the volume of claude, and it connects only to the proxy, as the
 * container of an issue. The login of claude uses the same container options.
 */
public final class UsageSessionContainer implements UsageProbe.SessionProcess {

    private static final System.Logger LOGGER = System.getLogger(UsageSessionContainer.class.getName());
    private static final String MEMORY = "1g";
    private static final String MAXIMUM_PROCESSES = "256";
    private static final String CLAUDE_PROGRAM = "claude";

    private final DockerCommand docker;
    private final ContainerNames names;
    private final String name;
    private final String networkName;
    private final String image;

    /** @param image the ID of the image of the owner */
    UsageSessionContainer(DockerCommand docker, ContainerNames names, String name, String networkName, String image) {
        this.docker = docker;
        this.names = names;
        this.name = name;
        this.networkName = networkName;
        this.image = image;
    }

    /** A container of an earlier start that did not end goes away first. */
    @Override
    public ProcessBuilder create(List<String> claudeArguments) {
        remove();
        List<String> arguments = new ArrayList<>(List.of("container", "run", "--rm", "--interactive",
                "--name", name));
        arguments.addAll(createOptions());
        arguments.addAll(List.of("--entrypoint", CLAUDE_PROGRAM, image));
        arguments.addAll(claudeArguments);
        return docker.createLongProcess(arguments);
    }

    /** The end of the docker client does not end the container, so the worker removes it. */
    @Override
    public void end(Process process) {
        process.destroyForcibly();
        remove();
    }

    /**
     * The command that the owner runs one time to log in to claude in the volume of the factory.
     *
     * @param imageName the name of the image in worker.yaml, which the owner knows
     */
    public String describeLoginCommand(String imageName) {
        List<String> command = new ArrayList<>(List.of("docker", "run", "-it", "--rm"));
        command.addAll(createOptions());
        command.addAll(List.of("--entrypoint", CLAUDE_PROGRAM, imageName));
        return ShellQuoting.join(command);
    }

    private List<String> createOptions() {
        List<String> options = new ArrayList<>(List.of("--pull", "never", "--network", networkName, "--init",
                "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--memory", MEMORY, "--memory-swap", MEMORY, "--pids-limit", MAXIMUM_PROCESSES,
                "--mount", ClaudeVolume.toMountOption(names),
                "--env", "CLAUDE_CONFIG_DIR=" + ClaudeVolume.FOLDER, "--env", "LANG=" + ContainerProcesses.LOCALE,
                "--workdir", "/tmp"));
        options.addAll(ProxyVariables.createFactoryOptions());
        return options;
    }

    private void remove() {
        try {
            docker.run(List.of("container", "rm", "--force", name));
        } catch (DockerException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The container {0} of the usage session stays: {1}", name,
                    exception.getMessage());
        }
    }
}
