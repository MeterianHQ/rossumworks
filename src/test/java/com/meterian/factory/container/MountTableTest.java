package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MountTableTest {

    private static final String ROOT = "609 547 0:52 / / rw,relatime master:288 - overlay overlay rw\n";
    private static final String TOOLS = "641 609 259:2 /opt/tools /opt/tools ro,relatime - ext4 /dev/nvme0n1p2 rw\n";

    @Test
    void aReadOnlyMountWithoutMountsBelowItIsReadOnly() {
        MountTable table = MountTable.parse(ROOT + TOOLS);

        assertThat(table.findWritableMount("/opt/tools")).isEmpty();
    }

    /** Without recursive read-only mounts, the kernel keeps the mount below the folder writable. */
    @Test
    void aWritableMountBelowTheFolderIsFound() {
        MountTable table = MountTable.parse(ROOT + TOOLS
                + "642 641 0:60 / /opt/tools/cache rw,nosuid,nodev - tmpfs tmpfs rw\n");

        assertThat(table.findWritableMount("/opt/tools")).contains("/opt/tools/cache");
    }

    @Test
    void aMountWithAnotherNameThatStartsTheSameIsNotBelowTheFolder() {
        MountTable table = MountTable.parse(ROOT + TOOLS
                + "643 609 0:61 / /opt/tools-cache rw,relatime - tmpfs tmpfs rw\n");

        assertThat(table.findWritableMount("/opt/tools")).isEmpty();
    }

    @Test
    void aMissingMountCountsAsWritable() {
        assertThat(MountTable.parse(ROOT).findWritableMount("/opt/tools")).contains("/opt/tools");
    }

    @Test
    void aSpaceInThePathComesAsAnOctalCode() {
        MountTable table = MountTable.parse(ROOT
                + "644 609 259:2 /opt/my\\040tools /opt/my\\040tools ro,relatime - ext4 /dev/nvme0n1p2 rw\n");

        assertThat(table.findWritableMount("/opt/my tools")).isEmpty();
    }
}
