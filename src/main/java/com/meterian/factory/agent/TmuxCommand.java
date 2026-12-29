package com.meterian.factory.agent;

import com.meterian.factory.environment.LiveConversations;
import com.meterian.factory.environment.TmuxProcess;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Runs tmux commands on one tmux server. Each command has a time limit of 10 seconds. */
final class TmuxCommand {

    /** The socket name of the tmux server of the factory. The default server of the owner never gets a command. */
    static final String FACTORY_SERVER = "rossumworks";

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private record CompletedCommand(int exitCode, String output, String error) {
    }

    private static final String TMUX_PROGRAM = "tmux";

    private final LiveConversations conversations;
    private final String program;
    private final List<String> serverOptions;

    /** Uses the tmux server of the factory, so the token of the worker never reaches the server of the owner. */
    TmuxCommand(LiveConversations conversations) {
        this(conversations, TMUX_PROGRAM, FACTORY_SERVER);
    }

    /** Uses the private tmux server with this socket name. */
    TmuxCommand(LiveConversations conversations, String socketName) {
        this(conversations, TMUX_PROGRAM, socketName);
    }

    /** Uses another tmux program, for the tests, on the private tmux server with this socket name. */
    TmuxCommand(LiveConversations conversations, String program, String socketName) {
        this.conversations = conversations;
        this.program = program;
        this.serverOptions = List.of("-L", socketName);
    }

    /** Runs the command for the issue and returns its standard output. A failure names the command. */
    String run(int issueNumber, String... arguments) throws LiveSessionException {
        CompletedCommand completed = execute(issueNumber, arguments);
        if (completed.exitCode() != 0) {
            throw new LiveSessionException("The command " + describe(arguments) + " failed: "
                    + completed.error());
        }
        return completed.output();
    }

    /** Runs the command for the issue and tells if its exit code is 0. */
    boolean succeeds(int issueNumber, String... arguments) throws LiveSessionException {
        return execute(issueNumber, arguments).exitCode() == 0;
    }

    private CompletedCommand execute(int issueNumber, String... arguments) throws LiveSessionException {
        try (TmuxProcess tmux = start(issueNumber, arguments)) {
            waitForTheEnd(tmux.process(), arguments);
            return new CompletedCommand(tmux.process().exitValue(), tmux.readOutput(), tmux.readErrorText());
        } catch (IOException exception) {
            throw new LiveSessionException("The command " + describe(arguments) + " cannot run.", exception);
        }
    }

    private TmuxProcess start(int issueNumber, String[] arguments) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(program);
        command.addAll(serverOptions);
        command.addAll(List.of(arguments));
        return conversations.startTmux(conversations.createTmuxProcess(issueNumber, command)
                .redirectInput(ProcessBuilder.Redirect.from(Path.of("/dev/null").toFile())));
    }

    private void waitForTheEnd(Process process, String[] arguments) throws LiveSessionException {
        try {
            if (!process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new LiveSessionException("The command " + describe(arguments) + " did not end in "
                        + TIMEOUT.toSeconds() + " seconds.");
            }
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new LiveSessionException("The command " + describe(arguments) + " was interrupted.", exception);
        }
    }

    /** Names only the subcommand: the other arguments can contain the environment of the session. */
    private String describe(String[] arguments) {
        return "tmux " + arguments[0];
    }
}
