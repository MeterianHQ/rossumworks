package com.meterian.factory.container;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A host that the containers can connect to through the proxy, only on port 443.
 *
 * @param name the full host name, without a wildcard, a protocol, or a port
 */
public record AllowedHost(String name) {

    private static final String HOST_NAME_PART = "[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?";
    /** Two parts or more: a name with one part, for example localhost, can be a name of the local network. */
    private static final String HOST_NAME = HOST_NAME_PART + "(\\." + HOST_NAME_PART + ")+";
    /** The last part of an IPv4 address has only digits. A real top-level domain always has a letter. */
    private static final Pattern NUMERIC_TOP_LEVEL_DOMAIN = Pattern.compile(".*\\.[0-9]+");
    /** These names point to this machine or to the host of Docker, for example host.docker.internal. */
    private static final List<String> LOCAL_SUFFIXES = List.of(".localhost", ".local", ".internal");

    /** The proxy always allows these hosts, because claude does not work without them. */
    static final List<AllowedHost> HOSTS_OF_CLAUDE =
            List.of(new AllowedHost("api.anthropic.com"), new AllowedHost("platform.claude.com"));

    public AllowedHost {
        if (!Pattern.matches(HOST_NAME, name)) {
            throw new IllegalArgumentException("The allowed host \"" + name + "\" is not a full host name. Write only"
                    + " the name, for example repo.maven.apache.org.");
        }
        if (NUMERIC_TOP_LEVEL_DOMAIN.matcher(name).matches()) {
            throw new IllegalArgumentException("The allowed host \"" + name + "\" is an IP address. Write the full"
                    + " host name, for example repo.maven.apache.org.");
        }
        if (isLocalName(name)) {
            throw new IllegalArgumentException("The allowed host \"" + name + "\" is a name of this machine or of"
                    + " the local network. A container must not connect to it.");
        }
    }

    private static boolean isLocalName(String name) {
        String lowerCaseName = name.toLowerCase(Locale.ROOT);
        return LOCAL_SUFFIXES.stream().anyMatch(lowerCaseName::endsWith);
    }

    /**
     * The line of the host in the filter file. The proxy compares it with the complete target of a request. Only the
     * method CONNECT has a target of this form: the target of a plain HTTP request starts with http.
     */
    String toFilterPattern() {
        return "^" + name.replace(".", "\\.") + ":443$";
    }
}
