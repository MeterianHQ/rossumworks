package com.meterian.factory.environment;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * One command of an issue: a session or a build.
 *
 * @param type      the type that the prepare of this command got
 * @param worktree  the folder where the command runs
 * @param arguments the program and its arguments
 * @param variables the variables that only this command gets. They replace the variables of the environment.
 */
public record IssueCommand(CommandType type, Path worktree, List<String> arguments, Map<String, String> variables,
                           CommandInput input) {

    public IssueCommand {
        arguments = List.copyOf(arguments);
        variables = Map.copyOf(variables);
    }
}
