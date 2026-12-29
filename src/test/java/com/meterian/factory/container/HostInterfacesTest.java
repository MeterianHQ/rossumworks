package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostInterfacesTest {

    private static final String BRIDGE_WITHOUT_ADDRESS = "br-0000rossum0";

    @TempDir
    Path interfaceFolder;

    /** With IPv6 off, the bridge of an isolated network has no address, and Java does not find it. */
    @Test
    void anInterfaceWithoutAnAddressHasAnEmptyListOfAddresses() throws Exception {
        Files.createDirectory(interfaceFolder.resolve(BRIDGE_WITHOUT_ADDRESS));

        assertThat(HostInterfaces.ofMachine(interfaceFolder).findAddresses(BRIDGE_WITHOUT_ADDRESS))
                .contains(List.of());
    }

    @Test
    void aMissingInterfaceIsNotFound() {
        assertThat(HostInterfaces.ofMachine(interfaceFolder).findAddresses(BRIDGE_WITHOUT_ADDRESS)).isEmpty();
    }

    @Test
    void anInterfaceWithAnAddressGivesItsAddresses() throws Exception {
        assertThat(HostInterfaces.ofMachine(interfaceFolder).findAddresses("lo").orElseThrow())
                .contains(InetAddress.getByName("127.0.0.1"));
    }
}
