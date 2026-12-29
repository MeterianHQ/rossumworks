package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ReadOnlyMountTest {

    /** Without bind-recursive=readonly, a mount below the folder can stay writable. */
    @Test
    void theOptionMakesAllTheMountReadOnly() {
        assertThat(new ReadOnlyMount(Path.of("/opt/tools"), "/tools").toMountOption())
                .isEqualTo("type=bind,\"source=/opt/tools\",\"target=/tools\",readonly,bind-propagation=rprivate,"
                        + "bind-recursive=readonly");
    }

    /** Docker reads the option as a CSV line. Without the quotes, a comma in a path adds an option. */
    @Test
    void aSpecialCharacterStaysInThePath() {
        assertThat(new ReadOnlyMount(Path.of("/opt/a,b\"c"), "/tools").toMountOption())
                .isEqualTo("type=bind,\"source=/opt/a,b\"\"c\",\"target=/tools\",readonly,bind-propagation=rprivate,"
                        + "bind-recursive=readonly");
    }
}
