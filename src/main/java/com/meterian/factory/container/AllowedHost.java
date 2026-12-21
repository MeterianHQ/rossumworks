package com.meterian.factory.container;

import java.util.List;
import java.util.regex.Pattern;

/**
 * A host that the containers can connect to through the proxy, only on port 443.
 *
 * @param name the full host name, without a wildcard, a protocol, or a port
 */
public record AllowedHost(String name) {

    /** The proxy always allows these hosts, because claude does not work without them. */
    static final List<AllowedHost> HOSTS_OF_CLAUDE =
            List.of(new AllowedHost("api.anthropic.com"), new AllowedHost("platform.claude.com"));

    private static final String HOST_NAME_PART = "[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?";
    private static final String HOST_NAME = HOST_NAME_PART + "(\\." + HOST_NAME_PART + ")*";

    public AllowedHost {
        if (!Pattern.matches(HOST_NAME, name)) {
            throw new IllegalArgumentException("The allowed host \"" + name + "\" is not a full host name. Write only"
                    + " the name, for example repo.maven.apache.org.");
        }
    }

    /**
     * The line of the host in the filter file. The proxy compares it with the complete target of a request. Only the
     * method CONNECT has a target of this form: the target of a plain HTTP request starts with http.
     */
    String toFilterPattern() {
        return "^" + name.replace(".", "\\.") + ":443$";
    }
}
