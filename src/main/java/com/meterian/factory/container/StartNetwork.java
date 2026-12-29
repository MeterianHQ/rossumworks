package com.meterian.factory.container;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The network of the checks at start, of the usage session, and of the login of claude. It has the same options as
 * the network of an issue. An old Docker can accept the gateway mode isolated and not apply it, so the check proves
 * the effect: the bridge of the network has no IPv4 address on this machine.
 */
final class StartNetwork {

    private static final String BRIDGE_PREFIX = "br-";
    private static final int BRIDGE_ID_LENGTH = 12;

    private final DockerCommand docker;
    private final HostInterfaces hostInterfaces;
    private final String name;
    private final Path workFolder;

    StartNetwork(DockerCommand docker, HostInterfaces hostInterfaces, ContainerNames names, Path workFolder) {
        this.docker = docker;
        this.hostInterfaces = hostInterfaces;
        this.name = names.nameStartNetwork(workFolder);
        this.workFolder = workFolder;
    }

    String name() {
        return name;
    }

    /**
     * A new network each time: the options of an old one can be wrong. The caller disconnects the proxy first,
     * because Docker does not remove a network with a connected container.
     */
    void replace() {
        remove();
        List<String> command = new ArrayList<>(List.of("network", "create", "--internal", "--ipv6=false",
                "--opt", ContainerCreator.GATEWAY_MODE_OPTION, "--label", ContainerLabels.WORK_FOLDER + "=" + workFolder));
        command.add(name);
        docker.run(command);
    }

    /** A container that is still in the network belongs to the owner, so the worker does not stop or remove it. */
    private void remove() {
        try {
            docker.run(List.of("network", "rm", "--force", name));
        } catch (DockerException exception) {
            List<String> containerNames = findContainerNames();
            if (containerNames.isEmpty()) {
                throw exception;
            }
            throw new DockerException("The worker cannot replace the start network " + name + ", because a container"
                    + " is still in it: " + String.join(", ", containerNames) + ". When it is the container of the"
                    + " login of claude, close claude in it. Then start the worker again.", exception.getCause());
        }
    }

    /** Gives no name when Docker cannot read the network: the failure of the removal is then the message. */
    private List<String> findContainerNames() {
        try {
            return docker.run(List.of("network", "inspect", "--format",
                            "{{range .Containers}}{{println .Name}}{{end}}", name)).lines()
                    .filter(containerName -> !containerName.isBlank())
                    .toList();
        } catch (DockerException exception) {
            return List.of();
        }
    }

    /** The proxy is in the network, so the bridge exists and is up. */
    void verifyIsolation() {
        String bridge = BRIDGE_PREFIX + readId().substring(0, BRIDGE_ID_LENGTH);
        List<InetAddress> addresses = hostInterfaces.findAddresses(bridge).orElseThrow(() -> new DockerException(
                "The worker cannot find the bridge " + bridge + " of the network " + name + " on this machine. Thus"
                        + " it cannot prove that a container has no path to the services of this machine. The"
                        + " isolation mode container needs the Docker engine on this machine: not Docker Desktop,"
                        + " and not the rootless mode."));
        addresses.stream().filter(Inet4Address.class::isInstance).findFirst().ifPresent(address -> {
            throw new DockerException("The bridge " + bridge + " of the network " + name + " has the address "
                    + address.getHostAddress() + " on this machine. Thus Docker does not apply the gateway mode"
                    + " isolated, and a container can connect to the services of this machine. Update Docker to"
                    + " version 28 or later.");
        });
    }

    private String readId() {
        String id = docker.run(List.of("network", "inspect", "--format", "{{.Id}}", name)).strip();
        if (id.length() < BRIDGE_ID_LENGTH) {
            throw new DockerException("Docker gives no ID for the network " + name + ".");
        }
        return id;
    }
}
