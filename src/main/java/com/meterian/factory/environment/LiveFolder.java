package com.meterian.factory.environment;

import java.io.IOException;
import java.nio.file.Path;

/** The folder of the live files, at the place where the live conversations run. */
public interface LiveFolder {

    /** Makes the folder ready at the start of the worker. It throws an exception when the folder is not safe. */
    void prepare();

    /** The path of the file, as the live conversation sees it. */
    Path resolve(String fileName);

    /** Writes a file that the live conversations of all issues use. */
    void writeShared(LiveFile file) throws IOException;

    void write(int issueNumber, LiveFile file) throws IOException;

    boolean exists(int issueNumber, String fileName);

    /** A missing file is not a failure. */
    void delete(int issueNumber, String fileName) throws IOException;
}
