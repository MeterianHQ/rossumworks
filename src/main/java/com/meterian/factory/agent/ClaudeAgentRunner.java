package com.meterian.factory.agent;

import com.meterian.factory.configuration.ClaudeSettings;
import com.meterian.factory.environment.CommandInput;
import com.meterian.factory.environment.IssueCommand;
import com.meterian.factory.environment.IssueEnvironment;
import com.meterian.factory.environment.RunningCommand;
import com.meterian.factory.provider.Provider;
import java.nio.file.Path;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;

public final class ClaudeAgentRunner implements AgentRunner {

    private static final System.Logger LOGGER = System.getLogger(ClaudeAgentRunner.class.getName());
    private static final String STOPPED_TEXT = "The action was stopped.";
    private static final String STOPPING_TEXT = "The factory is stopping.";
    private static final String UNKNOWN_SOURCE_MESSAGE = "The session did not report its credential source.";

    private final ClaudeSettings settings;
    private final Clock clock;
    private final Provider provider;
    private final IssueEnvironment environment;
    private final IntConsumer afterRegistration;
    private final Map<Integer, RunningCommand> runs = new ConcurrentHashMap<>();
    private final Set<Integer> refusedIssues = ConcurrentHashMap.newKeySet();
    private volatile boolean refusesNewPhases;

    public ClaudeAgentRunner(ClaudeSettings settings, Clock clock, Provider provider, IssueEnvironment environment) {
        this(settings, clock, provider, environment, issueNumber -> { });
    }

    ClaudeAgentRunner(ClaudeSettings settings, Clock clock, Provider provider, IssueEnvironment environment,
            IntConsumer afterRegistration) {
        this.settings = settings;
        this.clock = clock;
        this.provider = provider;
        this.environment = environment;
        this.afterRegistration = afterRegistration;
    }

    @Override
    public SessionReport runPhase(PhaseRequest request) throws AgentException, CredentialMismatchException {
        RunningCommand run = new RunningCommand(environment, request.workingDirectory(), request.context().type());
        if (runs.putIfAbsent(request.issueNumber(), run) != null) {
            throw new AgentException("An agent session already runs for the issue " + request.issueNumber() + ".");
        }
        try {
            // The check after the registration: a stopPhase after refuseNewPhases always sees this run.
            if (refusesNewPhases) {
                throw new PhaseRefusedException(STOPPING_TEXT);
            }
            // The same order as the stop: a refusePhasesOf after this check always sees the run, and stops it.
            if (refusedIssues.contains(request.issueNumber())) {
                return createStoppedReport();
            }
            afterRegistration.accept(request.issueNumber());
            return runInEnvironment(request, run);
        } finally {
            runs.remove(request.issueNumber());
        }
    }

    /**
     * The close ends the process and then collects the files, also when the session failed or stopped. The first
     * exception wins when the close also fails, as in a try with resources.
     */
    private SessionReport runInEnvironment(PhaseRequest request, RunningCommand run)
            throws AgentException, CredentialMismatchException {
        environment.prepare(request.workingDirectory(), request.context());
        SessionReport report;
        try {
            run.attach(startProcess(request));
            report = readSession(request, run);
        } catch (Throwable failure) {
            closeAfterAFailure(run, failure);
            throw failure;
        }
        collectFiles(run, report);
        // The check after the close: a stop during the collect is not lost.
        return run.isStopRequested() ? createUnsuccessfulReport(report, true) : report;
    }

    private static void closeAfterAFailure(RunningCommand run, Throwable failure) {
        try {
            run.close();
        } catch (RuntimeException exception) {
            failure.addSuppressed(exception);
        }
    }

    /** The session ended, so its report goes with the failure of the collect: the guard must count the session. */
    private static void collectFiles(RunningCommand run, SessionReport report) {
        try {
            run.close();
        } catch (UncheckedIOException exception) {
            throw new UncollectedSessionException(report, exception);
        }
    }

    /** The usage and the cost of the session stay in the report. */
    private static SessionReport createUnsuccessfulReport(SessionReport report, boolean stopped) {
        return new SessionReport(false, report.resultText(), report.apiKeySource(),
                report.contextUsage(), report.usageWindows(), stopped, report.costUsd(), report.claudeVersion());
    }

    @Override
    public void stopPhase(int issueNumber) {
        RunningCommand run = runs.get(issueNumber);
        if (run != null) {
            run.requestStop();
        }
    }

    /** The caller stops the running phase after this call. */
    @Override
    public void refusePhasesOf(int issueNumber) {
        refusedIssues.add(issueNumber);
    }

    @Override
    public void acceptPhasesOf(int issueNumber) {
        refusedIssues.remove(issueNumber);
    }

    private static SessionReport createStoppedReport() {
        return new SessionReport(false, STOPPED_TEXT, Optional.empty(), Optional.empty(), List.of(), true);
    }

    @Override
    public boolean hasSavedSession(UUID sessionId, Path worktree) {
        return environment.sessionFiles().isSaved(sessionId, worktree);
    }

    @Override
    public void refuseNewPhases() {
        refusesNewPhases = true;
    }

    private Process startProcess(PhaseRequest request) throws AgentException {
        List<String> command = ClaudeCommand.arguments(settings, request, provider.phaseArguments());
        ProcessBuilder builder = environment.createProcess(
                new IssueCommand(request.context().type(), request.workingDirectory(), command, Map.of(),
                        CommandInput.FROM_WORKER));
        try {
            Process process = builder.start();
            logStandardError(process, request.issueNumber());
            writePrompt(process, request);
            return process;
        } catch (IOException exception) {
            throw new AgentException("The claude process did not start: " + exception.getMessage(), exception);
        }
    }

    private void writePrompt(Process process, PhaseRequest request) {
        Thread.ofVirtual().start(() -> {
            try (OutputStream input = process.getOutputStream()) {
                input.write(request.prompt().getBytes(StandardCharsets.UTF_8));
            } catch (IOException exception) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "claude #" + request.issueNumber() + ": the prompt was not written: " + exception.getMessage());
            }
        });
    }

    private SessionReport readSession(PhaseRequest request, RunningCommand run)
            throws AgentException, CredentialMismatchException {
        StreamEventParser parser = new StreamEventParser(clock);
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(run.process().getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                parser.accept(line);
                verifyCredential(parser, run);
            }
            return buildReport(run, parser);
        } catch (IOException exception) {
            if (run.isStopRequested()) {
                return createStoppedReport();
            }
            throw new AgentException("The claude output cannot be read: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AgentException("The claude run was interrupted.", exception);
        }
    }

    private void verifyCredential(StreamEventParser parser, RunningCommand run) throws CredentialMismatchException {
        Optional<String> source = parser.apiKeySource();
        if (source.isEmpty()) {
            return;
        }
        try {
            provider.verifyCredentialSource(source.get());
        } catch (CredentialMismatchException exception) {
            endAfterAFailure(run, exception);
            throw exception;
        }
    }

    /** The mismatch must stop the worker, also when the end of the process fails. */
    private static void endAfterAFailure(RunningCommand run, Exception failure) {
        try {
            run.end();
        } catch (RuntimeException exception) {
            failure.addSuppressed(exception);
        }
    }

    private SessionReport buildReport(RunningCommand run, StreamEventParser parser)
            throws InterruptedException, CredentialMismatchException {
        int exitCode = run.process().waitFor();
        SessionReport report = parser.report();
        if (report.success() && report.apiKeySource().isEmpty()) {
            throw new CredentialMismatchException(UNKNOWN_SOURCE_MESSAGE);
        }
        provider.verifyFinishedSession(report);
        return report.success() && exitCode != 0 ? createUnsuccessfulReport(report, false) : report;
    }

    private void logStandardError(Process process, int issueNumber) {
        Thread.ofVirtual().start(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                reader.lines().forEach(line -> LOGGER.log(System.Logger.Level.INFO, "claude #{0}: {1}", issueNumber, line));
            } catch (IOException exception) {
                LOGGER.log(System.Logger.Level.WARNING, "The claude error output cannot be read.", exception);
            }
        });
    }
}
