package com.meterian.factory.environment;

import java.io.IOException;

/** Tells the worker about a new continue request of a live conversation, before the next poll. */
public interface ContinueRequestWatcher extends AutoCloseable {

    void start() throws IOException;

    @Override
    void close();
}
