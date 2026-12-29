package com.meterian.factory.container;

import java.util.ArrayList;
import java.util.List;

/**
 * The requirements of the image of the owner: the programs of the sessions, of the live mode, and of the scripts of
 * the worker, a user that is not root, and the folders of the worker. The check runs in a container without a network
 * that goes away after the check.
 */
final class ImageRequirements {

    /**
     * The programs on the PATH of the image, after claude.command. The scripts of the transfer, of the stop, of the
     * result files, and of the live mode use the programs after tmux and jq.
     */
    static final List<String> PROGRAMS = List.of("bash", "sh", "git", "tmux", "jq", "setsid", "kill",
            "sleep", "id", "env", "mktemp", "find", "grep", "head", "tail", "dirname", "cp", "cat", "rm", "mv",
            "chmod", "mkdir");
    /** Root runs these programs before the code of the agent, so their paths are absolute. */
    static final List<String> ROOT_PROGRAMS = List.of("/bin/mkdir", "/bin/chmod");

    private static final String ROOT_USER_ID = "0";
    private static final String MISSING = "missing ";
    private static final String USER = "user ";
    private static final String CLAUDE_FOLDER_MISSING = "claude-folder missing";
    private static final String CLAUDE_FOLDER_OF_ANOTHER_USER = "claude-folder other-owner";
    private static final String WORKSPACE_OF_ANOTHER_USER = "workspace other-owner";

    /**
     * Parameters: the programs. Root can change /workspace only when root or the user of the image owns it, because
     * the container has no capability.
     */
    private static final String CHECK = """
            for program in "$@"; do
              case "$program" in
                /*) [ -x "$program" ] || echo "missing $program" ;;
                *) command -v "$program" > /dev/null 2>&1 || echo "missing $program" ;;
              esac
            done
            user=$(id -u)
            echo "user $user"
            if [ ! -d /claude ]; then
              echo "claude-folder missing"
            elif [ -z "$(find /claude -maxdepth 0 -user "$user")" ]; then
              echo "claude-folder other-owner"
            fi
            if [ -e /workspace ] && [ -z "$(find /workspace -maxdepth 0 \\( -user 0 -o -user "$user" \\))" ]; then
              echo "workspace other-owner"
            fi
            """;

    private final DockerCommand docker;
    private final String imageName;

    ImageRequirements(DockerCommand docker, String imageName) {
        this.docker = docker;
        this.imageName = imageName;
    }

    /**
     * @param claudeCommand claude.command of worker.yaml: the sessions in the containers run this command
     * @throws DockerException with each requirement that the image does not meet
     */
    void verify(String imageId, String claudeCommand) {
        List<String> problems = findProblems(docker.run(createCommand(imageId, claudeCommand)).lines().toList());
        if (!problems.isEmpty()) {
            throw new DockerException("The image " + imageName + " is not ready for the isolation mode container. "
                    + String.join(" ", problems) + " See docs/container-isolation.md.");
        }
    }

    private List<String> findProblems(List<String> lines) {
        List<String> missingPrograms = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (String line : lines) {
            if (line.startsWith(MISSING)) {
                missingPrograms.add(line.substring(MISSING.length()));
            } else if (line.equals(USER + ROOT_USER_ID)) {
                problems.add("It runs as root. Set a user that is not root with USER in its Dockerfile.");
            } else if (line.equals(CLAUDE_FOLDER_MISSING)) {
                problems.add("It has no folder /claude. Make it, and give it to the user of the image.");
            } else if (line.equals(CLAUDE_FOLDER_OF_ANOTHER_USER)) {
                problems.add("The user of the image does not own the folder /claude. Give it to this user.");
            } else if (line.equals(WORKSPACE_OF_ANOTHER_USER)) {
                problems.add("The folder /workspace belongs to a user that is not root and not the user of the"
                        + " image. Remove this folder from the image, or give it to the user of the image.");
            }
        }
        if (!missingPrograms.isEmpty()) {
            problems.addFirst("It does not have these programs: " + String.join(", ", missingPrograms) + ".");
        }
        return problems;
    }

    private static List<String> createCommand(String imageId, String claudeCommand) {
        List<String> command = new ArrayList<>(List.of("container", "run", "--rm", "--pull", "never",
                "--network", "none", "--cap-drop", "ALL", "--security-opt", "no-new-privileges"));
        command.addAll(ProxyVariables.createEmptyOptions());
        command.addAll(List.of("--entrypoint", "sh", imageId, "-c", CHECK, "factory", claudeCommand));
        command.addAll(PROGRAMS);
        command.addAll(ROOT_PROGRAMS);
        return command;
    }
}
