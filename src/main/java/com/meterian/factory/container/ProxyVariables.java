package com.meterian.factory.container;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * The proxy variables of a new container. The docker client copies them from ~/.docker/config.json of the owner, and
 * a value can contain a password. The client does not copy a variable that the command sets.
 */
final class ProxyVariables {

    private static final List<String> NAMES =
            List.of("HTTP_PROXY", "HTTPS_PROXY", "FTP_PROXY", "ALL_PROXY", "NO_PROXY");

    private ProxyVariables() {
    }

    /** The options of docker container run that make each variable empty. */
    static List<String> createEmptyOptions() {
        return NAMES.stream()
                .flatMap(name -> Stream.of(name, name.toLowerCase(Locale.ROOT)))
                .flatMap(name -> Stream.of("--env", name + "="))
                .toList();
    }
}
