package com.meterian.factory.container;

import java.io.IOException;
import java.io.UncheckedIOException;

/** Docker cannot do a step of the worker. The message goes to the owner. */
public final class DockerException extends UncheckedIOException {

    public DockerException(String message) {
        super(message, new IOException(message));
    }

    public DockerException(String message, IOException cause) {
        super(message, cause);
    }
}
