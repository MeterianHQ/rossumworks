package com.meterian.factory;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.setup.WorkerFileFinder;
import com.meterian.factory.state.FeatureTarget;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The arguments of the command run: --config <file> or --defaults, --definition <folder>, and --feature <issue> with
 * --feature-branch <branch>, in any order.
 *
 * @param defaults true with --defaults: the worker uses the default configuration and reads no worker.yaml
 * @param feature  the feature issue and the feature branch of a feature factory
 */
public record RunOptions(Optional<Path> configurationFile, Optional<Path> definitionFolder, boolean defaults,
                         Optional<FeatureTarget> feature) {

    public static final String USAGE = "Usage: rossumworks run [--config <file> | --defaults] "
            + "[--definition <folder>] [--feature <issue> --feature-branch <branch>]";
    private static final String COMMAND = "run";
    private static final String CONFIG_OPTION = "--config";
    private static final String DEFINITION_OPTION = "--definition";
    private static final String DEFAULTS_OPTION = "--defaults";
    private static final String FEATURE_OPTION = "--feature";
    private static final String FEATURE_BRANCH_OPTION = "--feature-branch";
    private static final String OPTION_PREFIX = "--";

    public static RunOptions parse(String[] arguments) throws StartupException {
        return parse(COMMAND, arguments);
    }

    /** Another command can have the same options as run. */
    static RunOptions parse(String command, String[] arguments) throws StartupException {
        if (arguments.length == 0 || !arguments[0].equals(command)) {
            throw new StartupException(USAGE);
        }
        Optional<Path> configurationFile = Optional.empty();
        Optional<Path> definitionFolder = Optional.empty();
        boolean defaults = false;
        Optional<Integer> featureIssue = Optional.empty();
        Optional<String> featureBranch = Optional.empty();
        int index = 1;
        while (index < arguments.length) {
            if (arguments[index].equals(DEFAULTS_OPTION)) {
                defaults = acceptFlagOnce(defaults);
                index += 1;
                continue;
            }
            String value = readValue(arguments, index + 1);
            switch (arguments[index]) {
                case CONFIG_OPTION -> configurationFile = acceptOnce(configurationFile, Path.of(value));
                case DEFINITION_OPTION -> definitionFolder = acceptOnce(definitionFolder, Path.of(value));
                case FEATURE_OPTION -> featureIssue = acceptOnce(featureIssue, parseIssueNumber(value));
                case FEATURE_BRANCH_OPTION -> featureBranch = acceptOnce(featureBranch, value);
                default -> throw new StartupException(USAGE);
            }
            index += 2;
        }
        if (defaults && configurationFile.isPresent()) {
            throw new StartupException(USAGE);
        }
        return new RunOptions(configurationFile, definitionFolder, defaults,
                combineFeature(featureIssue, featureBranch));
    }

    private static int parseIssueNumber(String value) throws StartupException {
        try {
            int issueNumber = Integer.parseInt(value);
            if (issueNumber < 1) {
                throw new StartupException(USAGE);
            }
            return issueNumber;
        } catch (NumberFormatException exception) {
            throw new StartupException(USAGE);
        }
    }

    /** The options --feature and --feature-branch go together. */
    private static Optional<FeatureTarget> combineFeature(Optional<Integer> issueNumber, Optional<String> branch)
            throws StartupException {
        if (issueNumber.isPresent() != branch.isPresent()) {
            throw new StartupException(USAGE);
        }
        return issueNumber.map(number -> new FeatureTarget(number, branch.orElseThrow()));
    }

    private static boolean acceptFlagOnce(boolean earlier) throws StartupException {
        if (earlier) {
            throw new StartupException(USAGE);
        }
        return true;
    }

    /** A value that is empty or that is the next option is not a path. */
    private static String readValue(String[] arguments, int index) throws StartupException {
        if (index >= arguments.length || arguments[index].isEmpty() || arguments[index].startsWith(OPTION_PREFIX)) {
            throw new StartupException(USAGE);
        }
        return arguments[index];
    }

    private static <T> Optional<T> acceptOnce(Optional<T> earlier, T value) throws StartupException {
        if (earlier.isPresent()) {
            throw new StartupException(USAGE);
        }
        return Optional.of(value);
    }

    /** The file of --config. Without it, the worker.yaml of the clone in the current folder. */
    public Path findConfigurationFile(WorkerFileFinder finder) throws StartupException {
        if (configurationFile.isPresent()) {
            return configurationFile.get();
        }
        return finder.find();
    }

    /** The absolute path of the folder of --definition, after a check that the folder exists. */
    public Optional<Path> verifyDefinitionFolder() throws StartupException {
        if (definitionFolder.isEmpty()) {
            return Optional.empty();
        }
        Path folder = definitionFolder.get().toAbsolutePath();
        if (!Files.exists(folder)) {
            throw new StartupException("The definition folder " + folder + " does not exist.");
        }
        if (!Files.isDirectory(folder)) {
            throw new StartupException("The definition folder " + folder + " is not a folder.");
        }
        return Optional.of(folder);
    }
}
