package com.meterian.factory.configuration;

import com.meterian.factory.container.AllowedHost;
import com.meterian.factory.container.ContainerSettings;
import com.meterian.factory.container.ReadOnlyMount;
import com.meterian.factory.state.FeatureTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** The lines that tell the owner the configuration of the worker, and the source of each value. No secret. */
public final class ConfigurationReport {

    private static final String FILE_SOURCE = "worker.yaml";
    private static final String DEFAULT_SOURCE = "default";
    private static final String ORIGIN_SOURCE = "origin remote";
    private static final String FEATURE_SOURCE = "--feature";
    private static final String FEATURE_BRANCH_SOURCE = "--feature-branch";
    private static final Set<String> KEYS_THAT_A_FEATURE_CHANGES =
            Set.of("work-directory", "gatekeeper-directory", "live-directory", "web");

    private final FactoryConfiguration configuration;
    private final Set<String> keysFromFile;
    private final List<String> lines = new ArrayList<>();

    private ConfigurationReport(FactoryConfiguration configuration, Set<String> keysFromFile) {
        this.configuration = configuration;
        this.keysFromFile = keysFromFile;
    }

    /**
     * The lines of the report.
     *
     * @param configuration the configuration of the worker
     * @param keysFromFile  the key paths that worker.yaml gives, for example limits.parallel-issues; empty in the
     *                      default mode
     */
    public static List<String> describe(FactoryConfiguration configuration, Set<String> keysFromFile) {
        return new ConfigurationReport(configuration, keysFromFile).writeLines();
    }

    private List<String> writeLines() {
        lines.add("The configuration of the worker:");
        addRepository();
        configuration.feature().ifPresent(this::addFeature);
        addLine("work-directory", configuration.workDirectory().toString());
        addLine("gatekeeper-directory", configuration.gatekeeperDirectory().toString());
        addLine("live-directory", configuration.liveDirectory().toString());
        addLine("only-assigned-issues", String.valueOf(configuration.onlyAssignedIssues()));
        addLine("claude.provider", configuration.claude().provider().configurationValue());
        addLimits(configuration.limits());
        addLine("isolation.mode", configuration.isolationMode().configurationValue());
        configuration.containerSettings().ifPresent(this::addContainerSettings);
        addLine("claude.command", configuration.claude().command());
        addLine("build.environment", describeEnvironmentNames());
        addLine("web", describeWeb(configuration.web()));
        addLine("commits", configuration.commitIdentity().describe());
        return List.copyOf(lines);
    }

    private void addRepository() {
        String source = keysFromFile.contains("repository") ? FILE_SOURCE : ORIGIN_SOURCE;
        lines.add("  repository: " + configuration.repository().fullName() + " (" + source + ")");
    }

    private void addFeature(FeatureTarget feature) {
        lines.add("  feature: #" + feature.issueNumber() + " (" + FEATURE_SOURCE + ")");
        lines.add("  feature-branch: " + feature.branch() + " (" + FEATURE_BRANCH_SOURCE + ")");
    }

    private void addLimits(WorkerLimits limits) {
        limits.dailyBudgetUsd().ifPresent(budget -> addLine("limits.daily-budget-usd", budget.toPlainString()));
        addLine("limits.parallel-issues", String.valueOf(limits.parallelIssues()));
        addLine("limits.poll-interval", limits.pollInterval().toSeconds() + "s");
        addLine("limits.usage-threshold", String.valueOf(limits.usageThreshold()));
    }

    private void addContainerSettings(ContainerSettings settings) {
        addLine("isolation.image", settings.image());
        addLine("isolation.memory", settings.memory());
        addLine("isolation.allowed-hosts", describeAllowedHosts(settings.allowedHosts()));
        addLine("isolation.read-only-mounts", describeMounts(settings.readOnlyMounts()));
    }

    private static String describeAllowedHosts(List<AllowedHost> hosts) {
        return hosts.isEmpty() ? "none" : hosts.stream().map(AllowedHost::name).collect(Collectors.joining(", "));
    }

    private static String describeMounts(List<ReadOnlyMount> mounts) {
        return mounts.isEmpty() ? "none" : mounts.stream()
                .map(mount -> mount.hostFolder() + " at " + mount.containerFolder())
                .collect(Collectors.joining(", "));
    }

    private void addLine(String key, String value) {
        lines.add("  " + key + ": " + value + " (" + findSource(key) + ")");
    }

    private String findSource(String key) {
        if (isChangedByTheFeature(key)) {
            return FEATURE_SOURCE;
        }
        return keysFromFile.contains(key) ? FILE_SOURCE : DEFAULT_SOURCE;
    }

    /** A feature changes only the port of the web page, so it changes nothing without a web page. */
    private boolean isChangedByTheFeature(String key) {
        boolean isMissingWebPage = key.equals("web") && configuration.web().isEmpty();
        return configuration.feature().isPresent() && KEYS_THAT_A_FEATURE_CHANGES.contains(key) && !isMissingWebPage;
    }

    /** Only the names: a value can hold a secret. */
    private String describeEnvironmentNames() {
        Set<String> names = new TreeSet<>(configuration.buildEnvironment().keySet());
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    /** Never the password hash. */
    private static String describeWeb(Optional<WebSettings> web) {
        if (web.isEmpty()) {
            return "no web page";
        }
        WebSettings settings = web.get();
        String port = settings.port() == WebSettings.FREE_PORT ? "a free port" : "port " + settings.port();
        String password = settings.passwordHash().isPresent() ? "password" : "no password";
        return settings.address() + ", " + port + ", " + password;
    }
}
