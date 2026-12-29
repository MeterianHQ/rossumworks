package com.meterian.factory.container;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** The SHA-256 hash of the names, the labels, and the image of the proxy. */
final class Sha256 {

    private static final String ALGORITHM = "SHA-256";

    private Sha256() {
    }

    /** A digest for content that comes in parts. */
    static MessageDigest createDigest() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The JDK has no " + ALGORITHM + ".", exception);
        }
    }

    /** The hash of the content of the digest, in hexadecimal. */
    static String formatHash(MessageDigest digest) {
        return HexFormat.of().formatHex(digest.digest());
    }

    /** The hash of the text, in hexadecimal. */
    static String computeHash(String text) {
        MessageDigest digest = createDigest();
        digest.update(text.getBytes(StandardCharsets.UTF_8));
        return formatHash(digest);
    }
}
