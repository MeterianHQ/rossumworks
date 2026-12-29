package com.meterian.factory.container;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The proxy variables of a new container. The docker client copies them from ~/.docker/config.json of the owner, and
 * a value can contain a password. The client does not copy a variable that the command sets.
 */
final class ProxyVariables {

    private static final List<String> NAMES =
            List.of("HTTP_PROXY", "HTTPS_PROXY", "FTP_PROXY", "ALL_PROXY", "NO_PROXY");
    private static final String FACTORY_PROXY = "http://" + ProxyContainer.HOST_NAME + ":" + ProxyContainer.PORT;
    /** Without NO_PROXY, a test of the project that uses a server in its own container goes to the proxy and fails. */
    private static final Map<String, String> FACTORY_VALUES = Map.of("HTTP_PROXY", FACTORY_PROXY,
            "HTTPS_PROXY", FACTORY_PROXY, "NO_PROXY", "localhost,127.0.0.1,::1");

    private ProxyVariables() {
    }

    /** The options of docker container run that make each variable empty. */
    static List<String> createEmptyOptions() {
        return createOptions(Map.of());
    }

    /** The options of docker container run that send the programs of the container to the proxy of the factory. */
    static List<String> createFactoryOptions() {
        return createOptions(FACTORY_VALUES);
    }

    private static List<String> createOptions(Map<String, String> values) {
        return NAMES.stream()
                .flatMap(name -> Stream.of(name, name.toLowerCase(Locale.ROOT))
                        .flatMap(form -> Stream.of("--env", form + "=" + values.getOrDefault(name, ""))))
                .toList();
    }
}
