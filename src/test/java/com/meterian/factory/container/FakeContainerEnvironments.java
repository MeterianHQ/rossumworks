package com.meterian.factory.container;

import com.meterian.factory.configuration.RepositoryName;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Creates a ContainerEnvironment on a fake docker, for the tests outside of this package. */
public final class FakeContainerEnvironments {

    private FakeContainerEnvironments() {
    }

    /**
     * The machine is Linux, and each bridge exists without an address, as with the gateway mode isolated.
     *
     * @param docker the fake docker, which must answer the commands of the checks at start
     */
    public static ContainerEnvironment createOnLinux(FakeDocker docker, RepositoryName repository, Path workFolder,
            ContainerSettings settings) {
        HostInterfaces bridgesWithoutAddress = interfaceName -> Optional.of(List.of());
        return new ContainerEnvironment(docker.command(), repository, workFolder, workFolder.resolve("repository"),
                settings, issueNumber -> false, bridgesWithoutAddress, "Linux");
    }
}
