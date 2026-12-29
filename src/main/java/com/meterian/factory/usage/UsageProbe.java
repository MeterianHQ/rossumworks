package com.meterian.factory.usage;

import com.meterian.factory.agent.ClaudeCommand;
import com.meterian.factory.agent.SessionReport;
import com.meterian.factory.agent.StreamEventParser;
import com.meterian.factory.agent.UsageWindow;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

/**
 * Reads the usage of the subscription with one very short claude session, so that the page shows the usage before
 * the first agent session. The session has no tools, no MCP servers, and no saved session. Fails closed: a session that
 * does not report the subscription as its credential source, that fails, or that does not end in time gives no
 * usage.
 */
public final class UsageProbe {

    /** The prompt of the session. The answer does not matter: only the usage events count. */
    public static final String PROMPT = "Reply with the word OK.";
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);

    private static final System.Logger LOGGER = System.getLogger(UsageProbe.class.getName());
    private static final String NO_API_KEY = "none";
    private static final List<String> ARGUMENTS = List.of("-p", "--output-format", "stream-json", "--verbose",
            "--no-session-persistence", "--tools", "", "--strict-mcp-config");

    /** The place where the usage session runs: this machine, or a container. */
    public interface SessionProcess {

        /** Builds the process of claude with these arguments. The probe sets the folder and the outputs. */
        ProcessBuilder create(List<String> claudeArguments);

        /** Ends the process and each process that it started. */
        void end(Process process);
    }

    private final SessionProcess sessionProcess;
    private final Clock clock;
    private final Duration timeout;

    /** The usage session runs on this machine. */
    public UsageProbe(String claudeCommand, Map<String, String> parentEnvironment, Clock clock, Duration timeout) {
        this(new HostSessionProcess(claudeCommand, parentEnvironment), clock, timeout);
    }

    public UsageProbe(SessionProcess sessionProcess, Clock clock, Duration timeout) {
        this.sessionProcess = sessionProcess;
        this.clock = clock;
        this.timeout = timeout;
    }

    /** The session gets only the variables of claude, and no key of an Anthropic API. */
    private record HostSessionProcess(String claudeCommand, Map<String, String> parentEnvironment)
            implements SessionProcess {

        @Override
        public ProcessBuilder create(List<String> claudeArguments) {
            ProcessBuilder builder = new ProcessBuilder(
                    Stream.concat(Stream.of(claudeCommand), claudeArguments.stream()).toList());
            builder.environment().clear();
            builder.environment().putAll(ClaudeCommand.environment(parentEnvironment));
            return builder;
        }

        @Override
        public void end(Process process) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }
    }

    /** Records the usage windows in the tracker, in a background thread, so that the start of the worker does not wait. */
    public Thread startRecording(UsageTracker tracker) {
        return Thread.ofVirtual().name("usage-probe").start(() -> tracker.record(readUsageWindows()));
    }

    /** Returns the usage windows of the session, or an empty list when the probe fails. */
    public List<UsageWindow> readUsageWindows() {
        return readUsageWindowsOfAWorkingSession().orElse(List.of());
    }

    /** Returns the usage windows of the session, or nothing when the session does not work with the subscription. */
    private Optional<List<UsageWindow>> readUsageWindowsOfAWorkingSession() {
        Path workingDirectory = null;
        try {
            workingDirectory = Files.createTempDirectory("factory-usage-probe");
            return runSession(workingDirectory);
        } catch (IOException exception) {
            return refuse("The usage probe did not run: " + exception.getMessage());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return refuse("The usage probe was interrupted.");
        } finally {
            deleteQuietly(workingDirectory);
        }
    }

    private Optional<List<UsageWindow>> runSession(Path workingDirectory) throws IOException, InterruptedException {
        Process process = startProcess(workingDirectory);
        writePrompt(process);
        CompletableFuture<Optional<SessionReport>> session = CompletableFuture.supplyAsync(
                () -> readSession(process), runnable -> Thread.ofVirtual().start(runnable));
        try {
            Optional<SessionReport> report = session.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            boolean ended = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (report.isEmpty() || !ended || process.exitValue() != 0) {
                return refuse("The usage probe session did not end with success.");
            }
            return acceptReport(report.get());
        } catch (TimeoutException exception) {
            return refuse("The usage probe session did not end in " + timeout.toSeconds() + " s.");
        } catch (ExecutionException exception) {
            return refuse("The usage probe output cannot be read: " + exception.getCause().getMessage());
        } finally {
            sessionProcess.end(process);
        }
    }

    private Process startProcess(Path workingDirectory) throws IOException {
        ProcessBuilder builder = sessionProcess.create(ARGUMENTS);
        builder.directory(workingDirectory.toFile());
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        return builder.start();
    }

    /** A session that does not read its input closes the pipe: this is not an error of the probe. */
    private void writePrompt(Process process) {
        try (OutputStream input = process.getOutputStream()) {
            input.write(PROMPT.getBytes(StandardCharsets.UTF_8));
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.DEBUG, "The usage probe prompt was not written: " + exception.getMessage());
        }
    }

    /** Stops at once when the session reports a credential source that is not the subscription. */
    private Optional<SessionReport> readSession(Process process) {
        StreamEventParser parser = new StreamEventParser(clock);
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                parser.accept(line);
                if (parser.apiKeySource().filter(source -> !NO_API_KEY.equals(source)).isPresent()) {
                    return Optional.of(parser.report());
                }
            }
            return Optional.of(parser.report());
        } catch (IOException exception) {
            throw new IllegalStateException(exception.getMessage(), exception);
        }
    }

    private Optional<List<UsageWindow>> acceptReport(SessionReport report) {
        if (!report.apiKeySource().equals(Optional.of(NO_API_KEY))) {
            return refuse("The usage probe session did not use the subscription. Its credential source: "
                    + report.apiKeySource().orElse("unknown") + ".");
        }
        if (!report.success()) {
            return refuse("The usage probe session did not end with success.");
        }
        LOGGER.log(System.Logger.Level.INFO, "The usage probe read " + report.usageWindows().size()
                + " usage windows.");
        return Optional.of(report.usageWindows());
    }

    private static Optional<List<UsageWindow>> refuse(String message) {
        LOGGER.log(System.Logger.Level.WARNING, message + " The page shows the usage after the first agent session.");
        return Optional.empty();
    }

    private static void deleteQuietly(Path directory) {
        if (directory == null) {
            return;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.DEBUG, "The usage probe folder stays: " + directory);
        }
    }
}
