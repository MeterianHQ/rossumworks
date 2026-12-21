package com.meterian.factory.container;

import java.nio.file.Path;

/**
 * A folder of the host that a container can read and cannot change.
 *
 * @param hostFolder      the absolute path on the host
 * @param containerFolder the absolute path in the container
 */
public record ReadOnlyMount(Path hostFolder, String containerFolder) {

    /** The value of the option --mount. Docker reads it as a line of a CSV file. */
    String toMountOption() {
        return "type=bind," + quote("source=" + hostFolder) + "," + quote("target=" + containerFolder) + ",readonly";
    }

    private static String quote(String field) {
        return '"' + field.replace("\"", "\"\"") + '"';
    }
}
