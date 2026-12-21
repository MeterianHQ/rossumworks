package com.meterian.factory.environment;

import java.io.IOException;
import java.nio.file.Path;

/** The folder of the live files, at the place where the live conversations run. */
public interface LiveFolder {

    /** Makes the folder ready at the start of the worker. It throws an exception when the folder is not safe. */
    void prepare();

    /** Makes the folder ready for the live files of the issue, before each open of its live conversation. */
    void prepareIssue(int issueNumber) throws IOException;

    /** The path of the file, as the live conversation sees it. */
    Path resolve(String fileName);

    /** Writes a file that the live conversations of all issues use. */
    void writeShared(LiveFile file) throws IOException;

    /** Writes a file that the live conversation of the issue reads. */
    void write(int issueNumber, LiveFile file) throws IOException;

    /** Writes a file that only the worker reads. The issue can have no live conversation. */
    void writeForTheWorker(LiveFile file) throws IOException;

    /** True for a file that the worker wrote for itself, or that its watcher found. */
    boolean exists(int issueNumber, String fileName);

    /** A missing file is not a failure. */
    void delete(int issueNumber, String fileName) throws IOException;

    /** @param listener runs after each new continue request */
    ContinueRequestWatcher createContinueWatcher(Runnable listener);
}
