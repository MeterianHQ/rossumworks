package com.meterian.factory.container;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** The network interfaces of the machine of the worker, for example the bridge of a Docker network. */
@FunctionalInterface
interface HostInterfaces {

    /** @return empty when the machine has no interface with this name */
    Optional<List<InetAddress>> findAddresses(String interfaceName);

    /** The interfaces of this machine. */
    static HostInterfaces ofThisMachine() {
        return interfaceName -> {
            try {
                return Optional.ofNullable(NetworkInterface.getByName(interfaceName))
                        .map(found -> Collections.list(found.getInetAddresses()));
            } catch (SocketException exception) {
                throw new DockerException("The worker cannot read the network interface " + interfaceName + ": "
                        + exception.getMessage());
            }
        };
    }
}
