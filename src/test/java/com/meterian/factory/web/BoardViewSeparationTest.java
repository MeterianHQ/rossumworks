package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** A change of one view must not change another view, so the views do not use each other. */
class BoardViewSeparationTest {

    private static final Path WEB_SOURCES = Path.of("src/main/java/com/meterian/factory/web");
    private static final Path FLOOR_SOURCES = WEB_SOURCES.resolve("floor");
    private static final Path RESOURCES = Path.of("src/main/resources/web");
    private static final List<String> COLUMN_CLASSES = List.of("CardRenderer", "ColumnsContent", "BoardColumns");

    @Test
    void theFactoryFloorDoesNotUseTheColumns() throws IOException {
        try (Stream<Path> sources = Files.list(FLOOR_SOURCES)) {
            for (Path source : sources.toList()) {
                assertThat(Files.readString(source)).as(source.toString()).doesNotContain(COLUMN_CLASSES);
            }
        }
    }

    @Test
    void theColumnsDoNotUseTheFactoryFloor() throws IOException {
        for (String columnClass : COLUMN_CLASSES) {
            assertThat(Files.readString(WEB_SOURCES.resolve(columnClass + ".java"))).doesNotContain("web.floor");
        }
    }

    @Test
    void theFilesOfThePageDoNotKnowTheFactoryFloor() throws IOException {
        assertThat(Files.readString(RESOURCES.resolve("page.css"))).doesNotContain("floor");
        assertThat(Files.readString(RESOURCES.resolve("page.js"))).doesNotContain("floor");
    }
}
