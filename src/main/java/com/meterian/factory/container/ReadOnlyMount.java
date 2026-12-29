package com.meterian.factory.container;

import java.nio.file.Path;

/**
 * A folder of the host that a container can read and cannot change.
 *
 * @param hostFolder      the absolute path on the host
 * @param containerFolder the absolute path in the container
 */
public record ReadOnlyMount(Path hostFolder, String containerFolder) {

    /**
     * The value of the option --mount. Docker reads it as a line of a CSV file. Without bind-recursive=readonly, a
     * mount below the folder can stay writable. With it, Docker refuses the mount when the kernel cannot make all of
     * it read-only. Docker accepts this option only with the propagation rprivate, which is the default of a bind mount.
     */
    String toMountOption() {
        return "type=bind," + quote("source=" + hostFolder) + "," + quote("target=" + containerFolder)
                + ",readonly,bind-propagation=rprivate,bind-recursive=readonly";
    }

    private static String quote(String field) {
        return '"' + field.replace("\"", "\"\"") + '"';
    }
}
