package com.meterian.factory.container;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The container of the proxy: one for each factory. It is the only path from the containers to the internet. */
final class ProxyContainer {

    /** The name of the proxy in the network of each issue. */
    static final String HOST_NAME = "factory-proxy";
    /** The file tinyproxy.conf has the same port. */
    static final String PORT = "8888";

    private static final String WAIT_FOR_THE_PORT = """
            attempt=0
            until nc -z 127.0.0.1 "$1"; do
              attempt=$((attempt + 1))
              [ "$attempt" -lt 100 ] || exit 1
              sleep 0.1
            done
            """;

    private final DockerCommand docker;
    private final ContainerFinder finder;
    private final ProxyImage image;
    private final String name;
    private final Path workFolder;
    private final List<AllowedHost> allowedHosts;

    ProxyContainer(DockerCommand docker, ContainerNames names, Path workFolder, List<AllowedHost> allowedHosts) {
        this.docker = docker;
        this.finder = new ContainerFinder(docker);
        this.image = new ProxyImage(docker);
        this.name = names.nameProxyContainer(workFolder);
        this.workFolder = workFolder;
        this.allowedHosts = allowedHosts;
    }

    boolean isRunning() {
        return findOwn().map(ExistingContainer::isRunning).orElse(false);
    }

    /** Starts a new proxy with the current allowed hosts. The build of the image comes before the removal. */
    void replace() {
        Optional<ExistingContainer> earlierProxy = findOwn();
        image.buildWhenMissing();
        earlierProxy.ifPresent(proxy -> docker.run(List.of("container", "rm", "--force", "--volumes", name)));
        docker.run(createRunCommand());
        waitForTheStart();
    }

    /** This does nothing when the proxy is in the network. */
    void connectTo(String networkName) {
        if (!isIn(networkName)) {
            docker.run(List.of("network", "connect", "--alias", HOST_NAME, networkName, name));
        }
    }

    /** This does nothing when the proxy is not in the network. */
    void disconnectFrom(String networkName) {
        if (isIn(networkName)) {
            docker.run(List.of("network", "disconnect", "--force", networkName, name));
        }
    }

    private boolean isIn(String networkName) {
        return findOwn().map(proxy -> proxy.networks().contains(networkName)).orElse(false);
    }

    private Optional<ExistingContainer> findOwn() {
        Optional<ExistingContainer> proxy = finder.findContainer(name);
        proxy.ifPresent(container -> container.verifyWorkFolder(workFolder));
        return proxy;
    }

    /**
     * The container has no label of an issue, because the worker removes the containers of the issues by this label.
     * It is in the networks of all the issues, so it must not forward packets between them. An agent can fill the
     * log, so the log has a maximum size.
     */
    private List<String> createRunCommand() {
        List<String> command = new ArrayList<>(List.of("container", "run", "--detach", "--pull", "never",
                "--name", name, "--network", "bridge", "--init",
                "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--sysctl", "net.ipv4.ip_forward=0", "--memory", "256m", "--pids-limit", "1024",
                "--log-driver", "local", "--log-opt", "max-size=10m",
                "--label", ContainerLabels.WORK_FOLDER + "=" + workFolder));
        command.addAll(ProxyVariables.createEmptyOptions());
        command.add(ProxyImage.name());
        Stream.concat(AllowedHost.HOSTS_OF_CLAUDE.stream(), allowedHosts.stream())
                .map(AllowedHost::toFilterPattern)
                .forEach(command::add);
        return command;
    }

    private void waitForTheStart() {
        try {
            new ContainerShell(docker, name).run(WAIT_FOR_THE_PORT, PORT);
        } catch (DockerException exception) {
            throw new DockerException("The proxy does not start. Read its log with this command: docker logs " + name
                    + ". " + exception.getMessage(), exception.getCause());
        }
    }
}
