package com.meterian.factory.container;

import com.meterian.factory.agent.ShellQuoting;
import com.meterian.factory.usage.UsageProbe;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The container of the usage session at start. It has the volume of claude, and it connects only to the proxy, as the
 * container of an issue. The check of the login and the login of claude use the same container options.
 */
public final class UsageSessionContainer implements UsageProbe.SessionProcess {

    private static final System.Logger LOGGER = System.getLogger(UsageSessionContainer.class.getName());
    private static final String MEMORY = "1g";
    private static final String MAXIMUM_PROCESSES = "256";
    private static final List<String> LOGIN_STATUS_ARGUMENTS = List.of("auth", "status");
    private static final Pattern NO_LOGIN = Pattern.compile("\"loggedIn\"\\s*:\\s*false");

    private final DockerCommand docker;
    private final ContainerNames names;
    private final String name;
    private final String networkName;
    private final String image;
    private final String claudeCommand;

    /**
     * @param image         the ID of the image of the owner
     * @param claudeCommand claude.command of worker.yaml: the command of claude in the image
     */
    UsageSessionContainer(DockerCommand docker, ContainerNames names, String name, String networkName, String image,
            String claudeCommand) {
        this.docker = docker;
        this.names = names;
        this.name = name;
        this.networkName = networkName;
        this.image = image;
        this.claudeCommand = claudeCommand;
    }

    /** A container of an earlier start that did not end goes away first. */
    @Override
    public ProcessBuilder create(List<String> claudeArguments) {
        remove();
        return docker.createLongProcess(createRunCommand(List.of("--interactive"), claudeArguments));
    }

    /** The end of the docker client does not end the container, so the worker removes it. */
    @Override
    public void end(Process process) {
        process.destroyForcibly();
        remove();
    }

    /**
     * Runs claude auth status in the volume of claude. A session at the usage limit also fails, so only this command
     * tells that the login is missing.
     *
     * @return the answer of claude, or the failure of the command with this answer, when claude has no login
     */
    public Optional<String> findMissingLogin() {
        remove();
        try {
            String answer = docker.runWithOutputInFailure(createRunCommand(List.of(), LOGIN_STATUS_ARGUMENTS)).strip();
            return NO_LOGIN.matcher(answer).find() ? Optional.of(answer) : Optional.empty();
        } catch (DockerException exception) {
            return Optional.of(exception.getMessage());
        } finally {
            remove();
        }
    }

    /**
     * The command that the owner runs one time to log in to claude in the volume of the factory.
     *
     * @param imageName the name of the image in worker.yaml, which the owner knows
     */
    public String describeLoginCommand(String imageName) {
        List<String> command = new ArrayList<>(List.of("docker", "run", "-it", "--rm"));
        command.addAll(createOptions());
        command.addAll(List.of("--entrypoint", claudeCommand, imageName));
        return ShellQuoting.join(command);
    }

    private List<String> createRunCommand(List<String> runOptions, List<String> claudeArguments) {
        List<String> arguments = new ArrayList<>(List.of("container", "run", "--rm"));
        arguments.addAll(runOptions);
        arguments.addAll(List.of("--name", name));
        arguments.addAll(createOptions());
        arguments.addAll(List.of("--entrypoint", claudeCommand, image));
        arguments.addAll(claudeArguments);
        return arguments;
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
