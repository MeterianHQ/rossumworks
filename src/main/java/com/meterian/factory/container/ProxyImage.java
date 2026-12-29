package com.meterian.factory.container;

import com.meterian.factory.events.FactoryVersion;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

/** The image of the proxy. The worker builds it one time for each version of the worker. */
final class ProxyImage {

    /** The first build downloads the base image and tinyproxy. */
    private static final Duration BUILD_TIMEOUT = Duration.ofMinutes(10);
    private static final int HASH_LENGTH = 12;

    private final DockerCommand docker;

    ProxyImage(DockerCommand docker) {
        this.docker = docker;
    }

    static String name() {
        return "rossumworks-proxy:" + FactoryVersion.current() + "-"
                + ProxyImageFiles.computeHash().substring(0, HASH_LENGTH);
    }

    void buildWhenMissing() {
        if (docker.run(List.of("image", "ls", "--quiet", name())).isBlank()) {
            build();
        }
    }

    /** Without --no-cache, the cache of the builder keeps an old tinyproxy after a removal of the image. */
    private void build() {
        try {
            Path folder = Files.createTempDirectory("factory-proxy");
            try {
                ProxyImageFiles.writeTo(folder);
                docker.withTimeout(BUILD_TIMEOUT)
                        .run(List.of("image", "build", "--quiet", "--no-cache", "--tag", name(), folder.toString()));
            } finally {
                deleteFolder(folder);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot write the files of the proxy image", exception);
        }
    }

    private static void deleteFolder(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.toList()) {
                Files.delete(file);
            }
        }
        Files.delete(folder);
    }
}
