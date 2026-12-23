package com.meterian.factory.configuration;

import com.meterian.factory.process.OperatingSystem;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The facts of this machine. The workflow, the build are in the folder .factory. */
public record FactoryConfiguration(
        RepositoryName repository,
        Path workDirectory,
        Path gatekeeperDirectory,
        Path liveDirectory,
        WorkerLimits limits,
        Map<String, String> buildEnvironment,
        IsolationMode isolationMode,
        ClaudeSettings claude,
        Optional<WebSettings> web,
        List<String> terminalCommand,
        boolean onlyAssignedIssues) {

    public static final List<String> DEFAULT_TERMINAL_COMMAND =
            DefaultTerminalCommand.findFor(OperatingSystem.detect());
    public static final boolean DEFAULT_ONLY_ASSIGNED_ISSUES = true;

    private static final String CLONE_FOLDER = "repository";
    private static final String LIVE_FOLDER = "live";

    /** The live folder when the configuration gives none. */
    public static Path defaultLiveDirectory(Path workDirectory) {
        return workDirectory.resolve(LIVE_FOLDER);
    }

    public Path cloneDirectory() {
        return workDirectory.resolve(CLONE_FOLDER);
    }
}
