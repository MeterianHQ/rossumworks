package com.meterian.factory;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.setup.WorkerFileFinder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The arguments of the command run: --config <file> or --defaults, and --definition <folder>, in any order.
 *
 * @param defaults true with --defaults: the worker uses the default configuration and reads no worker.yaml
 */
public record RunOptions(Optional<Path> configurationFile, Optional<Path> definitionFolder, boolean defaults) {

    public static final String USAGE = "Usage: rossumworks run [--config <file> | --defaults] "
            + "[--definition <folder>]";
    private static final String COMMAND = "run";
    private static final String CONFIG_OPTION = "--config";
    private static final String DEFINITION_OPTION = "--definition";
    private static final String DEFAULTS_OPTION = "--defaults";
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
        int index = 1;
        while (index < arguments.length) {
            if (arguments[index].equals(DEFAULTS_OPTION)) {
                defaults = acceptFlagOnce(defaults);
                index += 1;
                continue;
            }
            Path value = Path.of(readValue(arguments, index + 1));
            switch (arguments[index]) {
                case CONFIG_OPTION -> configurationFile = acceptOnce(configurationFile, value);
                case DEFINITION_OPTION -> definitionFolder = acceptOnce(definitionFolder, value);
                default -> throw new StartupException(USAGE);
            }
            index += 2;
        }
        if (defaults && configurationFile.isPresent()) {
            throw new StartupException(USAGE);
        }
        return new RunOptions(configurationFile, definitionFolder, defaults);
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

    private static Optional<Path> acceptOnce(Optional<Path> earlier, Path value) throws StartupException {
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
