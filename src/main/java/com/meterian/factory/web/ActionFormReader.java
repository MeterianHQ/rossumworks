package com.meterian.factory.web;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

/**
 * Reads one field of a form in application/x-www-form-urlencoded. The reader reads at most 4 KiB. The value is not
 * decoded: a value with an escape is different from every fingerprint and every view.
 */
final class ActionFormReader {

    static final int MAXIMUM_BODY_BYTES = 4096;

    /** A body that is larger than the maximum. */
    static final class BodyTooLargeException extends Exception {

        BodyTooLargeException() {
            super("The body is larger than " + MAXIMUM_BODY_BYTES + " bytes.");
        }
    }

    Optional<String> readState(InputStream body) throws IOException, BodyTooLargeException {
        return readField(body, CardFingerprint.FIELD_NAME);
    }

    /** The value is not decoded: the fields of the forms of the page have only letters, digits, and hyphens. */
    Optional<String> readField(InputStream body, String name) throws IOException, BodyTooLargeException {
        String form = readBounded(body);
        String prefix = name + "=";
        return Arrays.stream(form.split("&"))
                .filter(field -> field.startsWith(prefix))
                .map(field -> field.substring(prefix.length()))
                .findFirst();
    }

    private static String readBounded(InputStream body) throws IOException, BodyTooLargeException {
        byte[] bytes = body.readNBytes(MAXIMUM_BODY_BYTES + 1);
        if (bytes.length > MAXIMUM_BODY_BYTES) {
            throw new BodyTooLargeException();
        }
        return new String(bytes, StandardCharsets.US_ASCII);
    }
}
