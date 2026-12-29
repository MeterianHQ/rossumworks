package com.meterian.factory.container;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** The network interfaces of the machine of the worker, for example the bridge of a Docker network. */
@FunctionalInterface
interface HostInterfaces {

    /** The folder where Linux shows each network interface, also an interface without an address. */
    Path LINUX_INTERFACE_FOLDER = Path.of("/sys/class/net");

    /** @return empty when the machine has no interface with this name */
    Optional<List<InetAddress>> findAddresses(String interfaceName);

    /** The interfaces of this machine. */
    static HostInterfaces ofThisMachine() {
        return ofMachine(LINUX_INTERFACE_FOLDER);
    }

    /**
     * Java finds only an interface with an address. A bridge with the gateway mode isolated and with IPv6 off has no
     * address, so the folder of the interfaces tells that it exists.
     *
     * @param interfaceFolder the folder with one entry for each interface
     */
    static HostInterfaces ofMachine(Path interfaceFolder) {
        return interfaceName -> {
            try {
                NetworkInterface found = NetworkInterface.getByName(interfaceName);
                if (found != null) {
                    return Optional.of(Collections.list(found.getInetAddresses()));
                }
            } catch (SocketException exception) {
                throw new DockerException("The worker cannot read the network interface " + interfaceName + ": "
                        + exception.getMessage());
            }
            return Files.exists(interfaceFolder.resolve(interfaceName)) ? Optional.of(List.of()) : Optional.empty();
        };
    }
}
