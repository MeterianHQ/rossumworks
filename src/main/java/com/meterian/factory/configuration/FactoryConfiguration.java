package com.meterian.factory.configuration;

import com.meterian.factory.container.ContainerSettings;
import com.meterian.factory.git.CommitIdentity;
import com.meterian.factory.process.OperatingSystem;
import com.meterian.factory.state.FeatureTarget;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The facts of this machine. The workflow, the build are in the folder .factory.
 *
 * @param feature           the work of a feature factory; empty in a normal factory
 * @param commitIdentity    the author of the commits of the factory, and their signature
 * @param containerSettings the image and the limits of the containers; present only in the isolation mode container
 */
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
        boolean onlyAssignedIssues,
        Optional<FeatureTarget> feature,
        CommitIdentity commitIdentity,
        Optional<ContainerSettings> containerSettings) {

    public static final List<String> DEFAULT_TERMINAL_COMMAND =
            DefaultTerminalCommand.findFor(OperatingSystem.detect());
    public static final boolean DEFAULT_ONLY_ASSIGNED_ISSUES = true;

    private static final String CLONE_FOLDER = "repository";
    private static final String LIVE_FOLDER = "live";
    private static final String GATEKEEPER_FOLDER = "gatekeeper.git";
    private static final String FEATURE_SUFFIX = "-feature-";

    public FactoryConfiguration {
        if ((isolationMode == IsolationMode.CONTAINER) != containerSettings.isPresent()) {
            throw new IllegalArgumentException("The isolation mode container needs the container settings, and only"
                    + " this mode has them.");
        }
    }

    /** The configuration of a factory in the isolation mode same-user. */
    public FactoryConfiguration(RepositoryName repository, Path workDirectory, Path gatekeeperDirectory,
                                Path liveDirectory, WorkerLimits limits, Map<String, String> buildEnvironment,
                                IsolationMode isolationMode, ClaudeSettings claude, Optional<WebSettings> web,
                                List<String> terminalCommand, boolean onlyAssignedIssues,
                                Optional<FeatureTarget> feature, CommitIdentity commitIdentity) {
        this(repository, workDirectory, gatekeeperDirectory, liveDirectory, limits, buildEnvironment, isolationMode,
                claude, web, terminalCommand, onlyAssignedIssues, feature, commitIdentity, Optional.empty());
    }

    /** The configuration of a normal factory. */
    public FactoryConfiguration(RepositoryName repository, Path workDirectory, Path gatekeeperDirectory,
                                Path liveDirectory, WorkerLimits limits, Map<String, String> buildEnvironment,
                                IsolationMode isolationMode, ClaudeSettings claude, Optional<WebSettings> web,
                                List<String> terminalCommand, boolean onlyAssignedIssues) {
        this(repository, workDirectory, gatekeeperDirectory, liveDirectory, limits, buildEnvironment, isolationMode,
                claude, web, terminalCommand, onlyAssignedIssues, Optional.empty(), CommitIdentity.FACTORY);
    }

    /** The configuration of a factory that commits with the identity rossumworks, without a signature. */
    public FactoryConfiguration(RepositoryName repository, Path workDirectory, Path gatekeeperDirectory,
                                Path liveDirectory, WorkerLimits limits, Map<String, String> buildEnvironment,
                                IsolationMode isolationMode, ClaudeSettings claude, Optional<WebSettings> web,
                                List<String> terminalCommand, boolean onlyAssignedIssues,
                                Optional<FeatureTarget> feature) {
        this(repository, workDirectory, gatekeeperDirectory, liveDirectory, limits, buildEnvironment, isolationMode,
                claude, web, terminalCommand, onlyAssignedIssues, feature, CommitIdentity.FACTORY);
    }

    /** The gatekeeper folder in a work folder. */
    public static Path defaultGatekeeperDirectory(Path workDirectory) {
        return workDirectory.resolve(GATEKEEPER_FOLDER);
    }

    /** The live folder when the configuration gives none. */
    public static Path defaultLiveDirectory(Path workDirectory) {
        return workDirectory.resolve(LIVE_FOLDER);
    }

    /**
     * The configuration of a feature factory. It has its own folders and a free port for the page, so that it can
     * run together with the normal factory.
     *
     * @param feature the feature issue and the feature branch
     */
    public FactoryConfiguration forFeature(FeatureTarget feature) {
        Path normalWorkDirectory = workDirectory.toAbsolutePath().normalize();
        Path featureWorkDirectory = normalWorkDirectory.resolveSibling(
                normalWorkDirectory.getFileName() + FEATURE_SUFFIX + feature.issueNumber());
        return new FactoryConfiguration(repository, featureWorkDirectory,
                defaultGatekeeperDirectory(featureWorkDirectory), defaultLiveDirectory(featureWorkDirectory), limits,
                buildEnvironment, isolationMode, claude, web.map(WebSettings::withFreePort), terminalCommand,
                onlyAssignedIssues, Optional.of(feature), commitIdentity, containerSettings);
    }

    public Path cloneDirectory() {
        return workDirectory.resolve(CLONE_FOLDER);
    }
}
