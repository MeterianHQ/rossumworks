package com.meterian.factory.configuration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.meterian.factory.container.ContainerSettings;
import com.meterian.factory.container.ReadOnlyMount;
import com.meterian.factory.git.CommitIdentity;
import com.meterian.factory.git.CommitSigning;
import com.meterian.factory.git.SigningFormat;
import com.meterian.factory.web.login.PasswordHash;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

public final class ConfigurationLoader {

    /** A shorter interval uses up the rate limit of the GitHub API. */
    private static final Duration MINIMUM_POLL_INTERVAL = Duration.ofSeconds(10);

    /** A hash with fewer iterations is too quick to guess. */
    private static final int MINIMUM_HASH_ITERATIONS = 100_000;

    private ConfigurationLoader() {
    }

    /** The keys of the old form of the file. They moved to the folder .factory of the repository. */
    private static final List<String> OLD_FORM_KEYS = List.of(
            "target", "merge", "accounts", "prompts-directory", "limits.fix-loops", "claude.allowed-tools");

    public static FactoryConfiguration load(Path file) throws ConfigurationException {
        return load(file, Path.of(System.getProperty("user.home")), System.getenv());
    }

    /**
     * @param home        the home folder of the owner, which no container may read
     * @param environment the environment of the worker, for the sockets that no container may read
     */
    static FactoryConfiguration load(Path file, Path home, Map<String, String> environment)
            throws ConfigurationException {
        JsonNode tree = readTree(file);
        verifyNewForm(file, tree);
        ConfigurationSection root = new ConfigurationSection(tree, "");
        Path workDirectory = root.requirePath("work-directory");
        WorkerLimits limits = readLimits(root);
        ClaudeSettings claude = readClaudeSettings(root);
        verifyBudgetOfProvider(claude, limits);
        RepositoryName repository = RepositoryName.parse(root.requireText("repository"));
        Path gatekeeperDirectory = root.requirePath("gatekeeper-directory");
        Path liveDirectory =
                root.findPath("live-directory").orElse(FactoryConfiguration.defaultLiveDirectory(workDirectory));
        ReadOnlyMountRules mountRules = createMountRules(home, workDirectory, gatekeeperDirectory, liveDirectory,
                environment);
        IsolationSectionReader.Isolation isolation = new IsolationSectionReader(mountRules).read(root);
        return new FactoryConfiguration(
                repository,
                workDirectory,
                gatekeeperDirectory,
                liveDirectory,
                limits,
                readBuildEnvironment(root),
                isolation.mode(),
                claude,
                readWebSettings(root),
                readTerminalCommand(root),
                root.findBoolean("only-assigned-issues").orElse(FactoryConfiguration.DEFAULT_ONLY_ASSIGNED_ISSUES),
                Optional.empty(),
                readCommitIdentity(root),
                isolation.containerSettings());
    }

    /**
     * A feature factory has other folders than the ones of worker.yaml, so its mounts need the check again.
     *
     * @throws ConfigurationException when a container could read a folder of the final configuration
     */
    public static void verifyReadOnlyMounts(FactoryConfiguration configuration) throws ConfigurationException {
        verifyReadOnlyMounts(configuration, Path.of(System.getProperty("user.home")), System.getenv());
    }

    static void verifyReadOnlyMounts(FactoryConfiguration configuration, Path home, Map<String, String> environment)
            throws ConfigurationException {
        ReadOnlyMountRules mountRules = createMountRules(home, configuration.workDirectory(),
                configuration.gatekeeperDirectory(), configuration.liveDirectory(), environment);
        List<ReadOnlyMount> mounts = configuration.containerSettings()
                .map(ContainerSettings::readOnlyMounts)
                .orElse(List.of());
        for (ReadOnlyMount mount : mounts) {
            mountRules.verify(mount);
        }
    }

    private static ReadOnlyMountRules createMountRules(Path home, Path workDirectory, Path gatekeeperDirectory,
            Path liveDirectory, Map<String, String> environment) {
        return new ReadOnlyMountRules(home, List.of(workDirectory, gatekeeperDirectory, liveDirectory), environment);
    }

    /** The dotted paths of all the keys of the file, for example limits and limits.parallel-issues. */
    public static Set<String> listKeyPaths(Path file) throws ConfigurationException {
        Set<String> keyPaths = new TreeSet<>();
        addKeyPaths(readTree(file), "", keyPaths);
        return keyPaths;
    }

    private static void addKeyPaths(JsonNode node, String prefix, Set<String> keyPaths) {
        node.fieldNames().forEachRemaining(key -> {
            String keyPath = prefix + key;
            keyPaths.add(keyPath);
            JsonNode child = node.get(key);
            if (child.isObject()) {
                addKeyPaths(child, keyPath + ".", keyPaths);
            }
        });
    }

    private static void verifyNewForm(Path file, JsonNode tree) throws ConfigurationException {
        for (String key : OLD_FORM_KEYS) {
            if (containsKeyPath(tree, key)) {
                throw new ConfigurationException("The configuration file " + file + " has the old form (the key "
                        + key + "). The workflow, the build, and the merge are now in the folder "
                        + ".factory of the repository. Run java -jar <path of the jar> create to write the new configuration.");
            }
        }
    }

    private static boolean containsKeyPath(JsonNode tree, String keyPath) {
        JsonNode node = tree;
        for (String key : keyPath.split("\\.")) {
            node = node.get(key);
            if (node == null || node.isNull()) {
                return false;
            }
        }
        return true;
    }

    private static JsonNode readTree(Path file) throws ConfigurationException {
        try {
            JsonNode tree = new YAMLMapper().readTree(file.toFile());
            if (tree == null || !tree.isObject()) {
                throw new ConfigurationException("The configuration file " + file + " is empty.");
            }
            return tree;
        } catch (IOException exception) {
            throw new ConfigurationException("Cannot read the configuration file " + file
                    + ": " + exception.getMessage(), exception);
        }
    }

    private static Map<String, String> readBuildEnvironment(ConfigurationSection root)
            throws ConfigurationException {
        ConfigurationSection section = root.findSection("build").orElse(null);
        return section == null ? Map.of() : section.findTextMap("environment");
    }

    private static WorkerLimits readLimits(ConfigurationSection root) throws ConfigurationException {
        WorkerLimits defaults = WorkerLimits.createDefaults();
        ConfigurationSection section = root.findSection("limits").orElse(null);
        if (section == null) {
            return defaults;
        }
        return new WorkerLimits(
                readPositiveInteger(section, "parallel-issues", defaults.parallelIssues()),
                readPollInterval(section, defaults.pollInterval()),
                readUsageThreshold(section, defaults.usageThreshold()),
                readDailyBudget(section));
    }

    private static int readPositiveInteger(ConfigurationSection section, String key, int defaultValue)
            throws ConfigurationException {
        int value = section.findInteger(key).orElse(defaultValue);
        if (value < 1) {
            throw section.createInvalidKeyException(key, "must be 1 or more");
        }
        return value;
    }

    private static Duration readPollInterval(ConfigurationSection section, Duration defaultValue)
            throws ConfigurationException {
        String key = "poll-interval";
        String text = section.findText(key).orElse(null);
        if (text == null) {
            return defaultValue;
        }
        Duration interval;
        try {
            interval = PollIntervalParser.parse(text);
        } catch (IllegalArgumentException exception) {
            throw section.createInvalidKeyException(key, "is not valid. " + exception.getMessage());
        }
        if (interval.compareTo(MINIMUM_POLL_INTERVAL) < 0) {
            throw section.createInvalidKeyException(key, "must be 10 seconds or more");
        }
        return interval;
    }

    private static double readUsageThreshold(ConfigurationSection section, double defaultValue)
            throws ConfigurationException {
        double value = section.findNumber("usage-threshold").orElse(defaultValue);
        boolean isInRange = value > 0.0 && value <= 1.0;
        if (!isInRange) {
            throw section.createInvalidKeyException("usage-threshold", "must be more than 0 and at most 1");
        }
        return value;
    }

    private static CommitIdentity readCommitIdentity(ConfigurationSection root) throws ConfigurationException {
        ConfigurationSection section = root.findSection("commits").orElse(null);
        if (section == null) {
            return CommitIdentity.FACTORY;
        }
        return new CommitIdentity(section.requireText("name"), section.requireText("email"),
                readCommitSigning(section));
    }

    /** Without signing-format, the format is openpgp, the default of git. */
    private static Optional<CommitSigning> readCommitSigning(ConfigurationSection section)
            throws ConfigurationException {
        Optional<String> formatText = section.findText("signing-format");
        Optional<String> key = section.findText("signing-key");
        Optional<String> program = section.findText("signing-program");
        if (key.isEmpty()) {
            verifyNothingNeedsTheSigningKey(section, formatText, program);
            return Optional.empty();
        }
        SigningFormat format = formatText.isEmpty()
                ? SigningFormat.OPENPGP
                : readSigningFormat(section, formatText.get());
        return Optional.of(new CommitSigning(format, key.get(), program));
    }

    private static void verifyNothingNeedsTheSigningKey(ConfigurationSection section, Optional<String> formatText,
                                                      Optional<String> program) throws ConfigurationException {
        if (formatText.isPresent()) {
            throw section.createInvalidKeyException("signing-format", "needs the key commits.signing-key");
        }
        if (program.isPresent()) {
            throw section.createInvalidKeyException("signing-program", "needs the key commits.signing-key");
        }
    }

    private static SigningFormat readSigningFormat(ConfigurationSection section, String text)
            throws ConfigurationException {
        return SigningFormat.findByGitValue(text).orElseThrow(() ->
                section.createInvalidKeyException("signing-format", "must be openpgp, ssh, or x509"));
    }

    private static ClaudeSettings readClaudeSettings(ConfigurationSection root) throws ConfigurationException {
        ConfigurationSection section = root.findSection("claude").orElse(null);
        if (section == null) {
            return ClaudeSettings.createDefaults();
        }
        return new ClaudeSettings(
                section.findText("command").orElse(ClaudeSettings.DEFAULT_COMMAND),
                section.findTextList("disallowed-tools").orElse(ClaudeSettings.DEFAULT_DISALLOWED_TOOLS),
                readProvider(section));
    }

    private static ProviderName readProvider(ConfigurationSection section) throws ConfigurationException {
        String key = "provider";
        String value = section.findText(key).orElse(ProviderName.SUBSCRIPTION.configurationValue());
        Optional<ProviderName> provider = ProviderName.findByConfigurationValue(value);
        if (provider.isEmpty()) {
            throw section.createInvalidKeyException(key, "must be subscription or anthropic-api-key");
        }
        return provider.get();
    }

    private static Optional<BigDecimal> readDailyBudget(ConfigurationSection section)
            throws ConfigurationException {
        String key = "daily-budget-usd";
        Optional<Double> value = section.findNumber(key);
        if (value.isPresent() && (!Double.isFinite(value.get()) || value.get() <= 0.0)) {
            throw section.createInvalidKeyException(key, "must be more than 0");
        }
        return value.map(BigDecimal::valueOf);
    }

    private static void verifyBudgetOfProvider(ClaudeSettings claude, WorkerLimits limits)
            throws ConfigurationException {
        if (claude.provider() == ProviderName.ANTHROPIC_API_KEY && limits.dailyBudgetUsd().isEmpty()) {
            throw new ConfigurationException("The provider anthropic-api-key needs the key limits.daily-budget-usd.");
        }
    }

    private static Optional<WebSettings> readWebSettings(ConfigurationSection root) throws ConfigurationException {
        ConfigurationSection section = root.findSection("web").orElse(null);
        if (section == null) {
            return Optional.empty();
        }
        return Optional.of(new WebSettings(
                section.findText("address").orElse(WebSettings.DEFAULT_ADDRESS),
                readPort(section),
                readPasswordHash(section)));
    }

    private static List<String> readTerminalCommand(ConfigurationSection root) throws ConfigurationException {
        ConfigurationSection section = root.findSection("live").orElse(null);
        if (section == null) {
            return FactoryConfiguration.DEFAULT_TERMINAL_COMMAND;
        }
        List<String> command = section.findTextList("terminal-command")
                .orElse(FactoryConfiguration.DEFAULT_TERMINAL_COMMAND);
        if (command.isEmpty()) {
            throw new ConfigurationException("live.terminal-command must have at least one value.");
        }
        return command;
    }

    private static int readPort(ConfigurationSection section) throws ConfigurationException {
        int port = section.findInteger("port").orElse(WebSettings.DEFAULT_PORT);
        if (port < 1 || port > 65535) {
            throw new ConfigurationException("web.port must be from 1 to 65535");
        }
        return port;
    }

    private static Optional<PasswordHash> readPasswordHash(ConfigurationSection section)
            throws ConfigurationException {
        Optional<String> text = section.findText("password-hash");
        if (text.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(parsePasswordHash(text.get()));
    }

    private static PasswordHash parsePasswordHash(String text) throws ConfigurationException {
        PasswordHash hash;
        try {
            hash = PasswordHash.parse(text);
        } catch (IllegalArgumentException exception) {
            throw new ConfigurationException("web.password-hash is not valid. Make a new one with hash-password.");
        }
        if (hash.iterations() < MINIMUM_HASH_ITERATIONS) {
            throw new ConfigurationException("web.password-hash is too weak. Make a new one with hash-password.");
        }
        return hash;
    }
}
