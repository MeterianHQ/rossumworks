package com.meterian.factory.agent;

import com.meterian.factory.configuration.ClaudeSettings;
import com.meterian.factory.process.ChildEnvironment;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ClaudeCommand {

    private static final Set<String> REMOVED_NAMES = Set.of("GH_TOKEN", "GITHUB_TOKEN", "FACTORY_GITHUB_TOKEN");

    /**
     * The variables that a parent Claude Code session gives to the worker. With them, each session of the worker
     * thinks that it is a child of that parent session. A fixed list, so that other CLAUDE_CODE_ variables stay.
     */
    public static final Set<String> PARENT_SESSION_NAMES = Set.of(
            "CLAUDECODE",
            "CLAUDE_CODE_CHILD_NOTES_DIR",
            "CLAUDE_CODE_CHILD_SESSION",
            "CLAUDE_CODE_ENTRYPOINT",
            "CLAUDE_CODE_EXECPATH",
            "CLAUDE_CODE_MESSAGING_SOCKET",
            "CLAUDE_CODE_MESSAGING_TOKEN",
            "CLAUDE_CODE_SESSION_ATTENDED",
            "CLAUDE_CODE_SESSION_ID",
            "CLAUDE_EFFORT",
            "CLAUDE_PID");

    /** The rule for each text that an agent writes to a human: a question, a description, or a conversation. */
    public static final String HUMAN_LANGUAGE_RULE = "When you write to a human, write in Simplified Technical "
            + "English (ASD-STE100): short sentences, active voice, simple tenses, and one word for one thing.";

    /** The option --tools does not remove the MCP tools, so a second option removes the MCP servers. */
    private static final List<String> READ_ONLY_ARGUMENTS =
            List.of("--tools", "Read,Glob,Grep", "--strict-mcp-config");

    private ClaudeCommand() {
    }

    /** The prompt is not an argument: the runner writes it to the standard input, after the tool lists. */
    public static List<String> arguments(ClaudeSettings settings, PhaseRequest request) {
        return arguments(settings, request, List.of());
    }

    /** @param providerArguments the arguments of the provider; they come before the tool lists */
    public static List<String> arguments(ClaudeSettings settings, PhaseRequest request,
                                         List<String> providerArguments) {
        List<String> arguments = new ArrayList<>();
        arguments.add(settings.command());
        arguments.add("-p");
        arguments.add(request.newSession() ? "--session-id" : "--resume");
        arguments.add(request.sessionId().toString());
        arguments.addAll(List.of("--output-format", "stream-json", "--verbose"));
        arguments.addAll(List.of("--permission-mode", "acceptEdits"));
        arguments.addAll(humanLanguageArguments());
        arguments.addAll(providerArguments);
        if (request.readOnly()) {
            arguments.addAll(READ_ONLY_ARGUMENTS);
        }
        arguments.add("--allowedTools");
        arguments.addAll(request.allowedTools());
        arguments.add("--disallowedTools");
        arguments.addAll(settings.disallowedTools());
        return arguments;
    }

    /** The arguments that give the agent the language rule. They come before the tool lists, which take every later word. */
    public static List<String> humanLanguageArguments() {
        return List.of("--append-system-prompt", HUMAN_LANGUAGE_RULE);
    }

    public static Map<String, String> environment(Map<String, String> parent) {
        Map<String, String> environment = new LinkedHashMap<>(parent);
        environment.keySet().removeIf(ClaudeCommand::isRemoved);
        return environment;
    }

    private static boolean isRemoved(String name) {
        return REMOVED_NAMES.contains(name) || PARENT_SESSION_NAMES.contains(name)
                || ChildEnvironment.hasCredentialPrefix(name);
    }
}
