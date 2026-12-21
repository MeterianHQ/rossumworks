package com.meterian.factory.setup;

import com.meterian.factory.configuration.ClaudeSettings;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.configuration.WebSettings;
import com.meterian.factory.configuration.WorkerLimits;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/** The configuration of the default mode: the default values, and no worker.yaml. */
public final class DefaultConfiguration {

    private DefaultConfiguration() {
    }

    /**
     * The configuration that run --defaults uses.
     *
     * @param repository the GitHub repository of the current folder
     * @param home       the folder of the default work folders
     */
    public static FactoryConfiguration forRepository(RepositoryName repository, Path home) {
        Path workDirectory = WorkerSettings.defaultWorkDirectory(home, repository);
        return new FactoryConfiguration(
                repository,
                workDirectory,
                WorkerSettings.gatekeeperDirectoryIn(workDirectory),
                FactoryConfiguration.defaultLiveDirectory(workDirectory),
                WorkerLimits.createDefaults(),
                Map.of(),
                IsolationMode.SAME_USER,
                ClaudeSettings.createDefaults(),
                Optional.of(new WebSettings(WebSettings.DEFAULT_ADDRESS, WebSettings.FREE_PORT, Optional.empty())),
                FactoryConfiguration.DEFAULT_TERMINAL_COMMAND,
                FactoryConfiguration.DEFAULT_ONLY_ASSIGNED_ISSUES);
    }
}
