package com.meterian.factory.configuration;

import com.meterian.factory.container.ReadOnlyMount;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The folders that a container must never read: the secrets of the owner, the folders of the factory, and the
 * sockets of the agents and of Docker. The rules compare the real paths, after the symbolic links.
 */
final class ReadOnlyMountRules {

    private static final List<String> SECRET_FOLDERS_OF_THE_HOME =
            List.of(".ssh", ".gnupg", ".config/gh", ".docker", ".claude");
    private static final List<Path> DOCKER_SOCKETS = List.of(Path.of("/var/run/docker.sock"),
            Path.of("/run/docker.sock"));
    private static final List<String> FOLDERS_OF_THE_WORKER = List.of("/claude", "/workspace", "/tmp");
    private static final List<String> AGENT_SOCKET_VARIABLES = List.of("SSH_AUTH_SOCK", "XDG_RUNTIME_DIR");

    private final Path realHome;
    private final List<Path> protectedPaths;

    /**
     * @param home           the home folder of the owner
     * @param factoryFolders the work folder, the gatekeeper folder, and the live folder
     * @param environment    the environment of the worker, for the sockets of the SSH agent and of Docker
     */
    ReadOnlyMountRules(Path home, List<Path> factoryFolders, Map<String, String> environment) {
        this.realHome = findRealPath(home);
        List<Path> paths = new ArrayList<>();
        SECRET_FOLDERS_OF_THE_HOME.forEach(folder -> paths.add(findRealPath(home.resolve(folder))));
        factoryFolders.forEach(folder -> paths.add(findRealPath(folder)));
        DOCKER_SOCKETS.forEach(socket -> paths.add(findRealPath(socket)));
        AGENT_SOCKET_VARIABLES.stream()
                .map(name -> environment.getOrDefault(name, ""))
                .filter(value -> !value.isBlank())
                .forEach(value -> paths.add(findRealPath(Path.of(value))));
        this.protectedPaths = List.copyOf(paths);
    }

    void verify(ReadOnlyMount mount) throws ConfigurationException {
        verifyHostFolder(mount.hostFolder());
        verifyContainerFolder(mount.containerFolder());
    }

    private void verifyHostFolder(Path hostFolder) throws ConfigurationException {
        if (!hostFolder.isAbsolute()) {
            throw refuse(hostFolder, "is not an absolute path");
        }
        if (!Files.isDirectory(hostFolder)) {
            throw refuse(hostFolder, "is not a folder");
        }
        Path realFolder = findRealPath(hostFolder);
        if (realHome.startsWith(realFolder)) {
            throw refuse(hostFolder, "is the home folder or a folder above it");
        }
        for (Path protectedPath : protectedPaths) {
            if (realFolder.startsWith(protectedPath) || protectedPath.startsWith(realFolder)) {
                throw refuse(hostFolder, "is or contains " + protectedPath
                        + ". A container must not read the secrets of the owner or the folders of the factory");
            }
        }
    }

    private static void verifyContainerFolder(String containerFolder) throws ConfigurationException {
        Path folder = Path.of(containerFolder).normalize();
        if (!folder.isAbsolute() || folder.getNameCount() == 0) {
            throw new ConfigurationException("The container folder " + containerFolder + " of"
                    + " isolation.read-only-mounts must be an absolute path below /.");
        }
        for (String folderOfTheWorker : FOLDERS_OF_THE_WORKER) {
            Path workerPath = Path.of(folderOfTheWorker);
            if (folder.startsWith(workerPath) || workerPath.startsWith(folder)) {
                throw new ConfigurationException("The container folder " + containerFolder + " of"
                        + " isolation.read-only-mounts is or contains " + folderOfTheWorker
                        + ". The worker uses this folder.");
            }
        }
    }

    private static ConfigurationException refuse(Path hostFolder, String reason) {
        return new ConfigurationException("The host folder " + hostFolder + " of isolation.read-only-mounts "
                + reason + ".");
    }

    /**
     * For a path that does not exist, the real path of its nearest parent that exists, with the rest of the path.
     * Thus a link in a parent, for example /var on macOS, does not hide the path.
     */
    private static Path findRealPath(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        Path rest = absolute.getFileSystem().getPath("");
        for (Path existing = absolute; existing != null; existing = existing.getParent()) {
            try {
                return existing.toRealPath().resolve(rest);
            } catch (IOException exception) {
                rest = existing.getFileName().resolve(rest);
            }
        }
        return absolute;
    }
}
