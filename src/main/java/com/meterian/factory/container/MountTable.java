package com.meterian.factory.container;

import java.util.List;
import java.util.Optional;

/**
 * The mount table of a container, from the file /proc/self/mountinfo. It proves that a read-only mount has no
 * writable file system below it. Without recursive read-only mounts, Docker and the kernel make only the top folder
 * read-only.
 */
final class MountTable {

    private static final int MOUNT_POINT_FIELD = 4;
    private static final int MOUNT_OPTIONS_FIELD = 5;
    private static final String READ_ONLY = "ro";

    /** One line of the file: the folder of the mount in the container, and the options of this mount. */
    private record Mount(String mountPoint, List<String> options) {
    }

    private final List<Mount> mounts;

    private MountTable(List<Mount> mounts) {
        this.mounts = mounts;
    }

    static MountTable parse(String mountInfo) {
        return new MountTable(mountInfo.lines()
                .map(line -> line.split(" "))
                .filter(fields -> fields.length > MOUNT_OPTIONS_FIELD)
                .map(fields -> new Mount(decode(fields[MOUNT_POINT_FIELD]),
                        List.of(fields[MOUNT_OPTIONS_FIELD].split(","))))
                .toList());
    }

    /**
     * The first mount at the folder or below it that a container can write.
     *
     * @return empty when each mount at the folder and below it is read-only. A missing mount is also a writable one.
     */
    Optional<String> findWritableMount(String folder) {
        List<Mount> mountsOfTheFolder = mounts.stream()
                .filter(mount -> mount.mountPoint().equals(folder) || mount.mountPoint().startsWith(folder + "/"))
                .toList();
        if (mountsOfTheFolder.stream().noneMatch(mount -> mount.mountPoint().equals(folder))) {
            return Optional.of(folder);
        }
        return mountsOfTheFolder.stream()
                .filter(mount -> !mount.options().contains(READ_ONLY))
                .map(Mount::mountPoint)
                .findFirst();
    }

    /** The kernel writes a space, a tab, a new line, and a backslash as an octal code, for example \040. */
    private static String decode(String field) {
        return field.replace("\\040", " ").replace("\\011", "\t").replace("\\012", "\n").replace("\\134", "\\");
    }
}
