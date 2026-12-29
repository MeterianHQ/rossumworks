package com.meterian.factory.environment;

import java.io.IOException;

/** A tmux command that runs, with its output. The caller reads the output after the end of the process. */
public interface TmuxProcess extends AutoCloseable {

    Process process();

    String readOutput() throws IOException;

    /** The error text. A note on GitHub can show it, so a text that can come from the agent is code. */
    String readErrorText() throws IOException;

    @Override
    void close();
}
