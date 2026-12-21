package com.meterian.factory.container;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** The files that Docker needs to build the image of the proxy. They are resources of the program. */
public final class ProxyImageFiles {

    private static final String RESOURCE_FOLDER = "/proxy/";
    private static final List<String> FILE_NAMES = List.of("Dockerfile", "tinyproxy.conf", "start-proxy.sh");
    private static final String ALGORITHM = "SHA-256";

    private ProxyImageFiles() {
    }

    public static void writeTo(Path folder) {
        for (String fileName : FILE_NAMES) {
            try {
                Files.write(folder.resolve(fileName), readResource(fileName));
            } catch (IOException exception) {
                throw new UncheckedIOException("Cannot write the file " + fileName + " of the proxy", exception);
            }
        }
    }

    /** A change of a file gives another hash, also when the version of the worker stays the same. */
    static String computeHash() {
        MessageDigest digest = createDigest();
        FILE_NAMES.forEach(fileName -> digest.update(readResource(fileName)));
        return HexFormat.of().formatHex(digest.digest());
    }

    private static byte[] readResource(String fileName) {
        try (InputStream source = ProxyImageFiles.class.getResourceAsStream(RESOURCE_FOLDER + fileName)) {
            if (source == null) {
                throw new IllegalStateException("The resource " + fileName + " of the proxy is missing");
            }
            return source.readAllBytes();
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the resource " + fileName + " of the proxy", exception);
        }
    }

    private static MessageDigest createDigest() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The JDK has no " + ALGORITHM + ".", exception);
        }
    }
}
