package com.meterian.factory.container;

import java.nio.file.Path;
import java.util.List;

/**
 * The connection of the proxy to the networks of the issues. The issues run at the same time and share the proxy, so
 * only one thread at a time changes it.
 */
final class IssueNetworks {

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

    /** Starts a new proxy, and connects it to the network of each issue: a live conversation can still use it. */
    synchronized void startProxy() {
        isProxyOfThisWorker = false;
        proxy.replace();
        finder.findNetworks(workFolder).forEach(proxy::connectTo);
        isProxyOfThisWorker = true;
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
