package com.meterian.factory.container;

import java.nio.file.Path;
import java.util.List;

/**
 * The connection of the proxy to the networks of the issues. The issues run at the same time and share the proxy, so
 * only one thread at a time changes it.
 */
final class IssueNetworks {

    private static final System.Logger LOGGER = System.getLogger(IssueNetworks.class.getName());

    private final DockerCommand docker;
    private final Path workFolder;
    private final ContainerFinder finder;
    private final ProxyContainer proxy;
    private boolean isProxyOfThisWorker;

    IssueNetworks(DockerCommand docker, ContainerNames names, Path workFolder, List<AllowedHost> allowedHosts) {
        this.docker = docker;
        this.workFolder = workFolder;
        this.finder = new ContainerFinder(docker);
        this.proxy = new ProxyContainer(docker, names, workFolder, allowedHosts);
    }

    /**
     * Starts a new proxy, and connects it to the network of each issue: a live conversation can still use it. A
     * network that the proxy cannot join does not stop the other issues. The next prepare of its issue tries again,
     * and reports the failure only for this issue.
     */
    synchronized void startProxy() {
        isProxyOfThisWorker = false;
        proxy.replace();
        finder.findNetworks(workFolder).forEach(this::tryToConnectProxy);
        isProxyOfThisWorker = true;
    }

    private void tryToConnectProxy(String networkName) {
        try {
            proxy.connectTo(networkName);
        } catch (DockerException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The proxy cannot join the network {0}. The next action of its"
                    + " issue tries again: {1}", networkName, exception.getMessage());
        }
    }

    /** Connects the proxy to a network that is not of an issue, for example the network of the checks at start. */
    synchronized void connectProxyToOtherNetwork(String networkName) {
        proxy.connectTo(networkName);
    }

    /** This does nothing when the proxy is not in the network, or does not exist. */
    synchronized void disconnectProxyFrom(String networkName) {
        proxy.disconnectFrom(networkName);
    }

    /** An earlier worker can leave a proxy with other allowed hosts, so the first call starts a new proxy. */
    synchronized void connectProxy(String networkName) {
        if (!isProxyOfThisWorker || !proxy.isRunning()) {
            startProxy();
        }
        proxy.connectTo(networkName);
    }

    /** Docker does not remove a network with a connected container, so the proxy leaves it first. */
    synchronized void remove(String networkName) {
        verifyWorkFolder(networkName);
        proxy.disconnectFrom(networkName);
        docker.run(List.of("network", "rm", "--force", networkName));
    }

    /** Two factories of one repository on one machine give the same name, so the label tells the owner. */
    void verifyWorkFolder(String networkName) {
        finder.findWorkFolderOfNetwork(networkName)
                .filter(owner -> !owner.equals(workFolder.toString()))
                .ifPresent(owner -> {
                    throw new DockerException("The network " + networkName + " belongs to the work folder " + owner
                            + ".");
                });
    }
}
