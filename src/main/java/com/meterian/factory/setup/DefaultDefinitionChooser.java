package com.meterian.factory.setup;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.definition.DefinitionChoice;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.GitException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The definition of the default mode. With .factory on the default branch, the worker reads it. Without it, the
 * worker uses the built-in definition, with the build of the repository, from a folder in the work folder.
 */
public final class DefaultDefinitionChooser {

    private static final String ORIGIN = "origin";
    private static final String FACTORY_FOLDER = ".factory";
    private static final String GENERATED_FOLDER = "default-definition";

    private final Git git;

    public DefaultDefinitionChooser(Git git) {
        this.git = git;
    }

    /**
     * Fetches the default branch, and selects the definition from its newest commit.
     *
     * @param clone         the clone of the worker
     * @param workDirectory the work folder, where the built-in definition goes
     * @throws StartupException when the fetch fails, or when the default branch has no .factory and no known build
     */
    public DefinitionChoice choose(Path clone, Path workDirectory) throws StartupException {
        String defaultBranch;
        String commit;
        try {
            defaultBranch = git.defaultBranch(clone);
            git.fetch(clone, ORIGIN, defaultBranch);
            commit = git.resolveCommit(clone, ORIGIN + "/" + defaultBranch);
            if (git.hasPath(clone, commit, FACTORY_FOLDER)) {
                return DefinitionChoice.ofDefaultBranch();
            }
        } catch (GitException exception) {
            throw new StartupException("The factory cannot read the default branch of the clone " + clone + ": "
                    + exception.getMessage());
        }
        RepositoryBuild build = findBuild(clone, commit, defaultBranch);
        Path folder = workDirectory.resolve(GENERATED_FOLDER);
        writeBuiltInDefinition(folder, build, defaultBranch);
        return new DefinitionChoice(Optional.of(folder),
                "built-in, with the build command " + build.command() + ", written to " + folder);
    }

    private RepositoryBuild findBuild(Path clone, String commit, String defaultBranch) throws StartupException {
        return BuildFinder.find(fileName -> git.hasPath(clone, commit, fileName)).orElseThrow(
                () -> new StartupException("The branch " + defaultBranch + " has no .factory, and the factory finds "
                        + "no build: no mvnw, gradlew, pom.xml, or package.json. Run "
                        + RunningProgram.findStartCommand() + " create, which asks for the build command."));
    }

    private static void writeBuiltInDefinition(Path folder, RepositoryBuild build, String defaultBranch)
            throws StartupException {
        try {
            deleteFolder(folder);
            Map<String, String> files = DefaultFactoryFolder.definitionFiles(build, defaultBranch);
            for (Map.Entry<String, String> file : files.entrySet()) {
                Path target = folder.resolve(file.getKey());
                Files.createDirectories(target.getParent());
                Files.writeString(target, file.getValue());
            }
        } catch (IOException exception) {
            throw new StartupException("The factory cannot write the built-in definition to " + folder + ": "
                    + exception.getMessage());
        }
    }

    private static void deleteFolder(Path folder) throws IOException {
        if (!Files.exists(folder)) {
            return;
        }
        List<Path> paths;
        try (Stream<Path> walk = Files.walk(folder)) {
            paths = walk.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path path : paths) {
            Files.delete(path);
        }
    }
}
