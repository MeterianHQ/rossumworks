package com.meterian.factory.build;

import com.meterian.factory.environment.RunningCommand;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** The builds that run now, one for each worktree. A stop ends the processes of the build. */
final class RunningBuilds {

    private static final System.Logger LOGGER = System.getLogger(RunningBuilds.class.getName());

    private final Map<Path, RunningCommand> builds = new HashMap<>();
    private boolean refusesNewBuilds;

    /** Returns false when the builds stop: the caller must then not start the build. */
    synchronized boolean register(Path worktree, RunningCommand build) {
        if (refusesNewBuilds) {
            return false;
        }
        builds.put(toKey(worktree), build);
        return true;
    }

    synchronized void unregister(Path worktree) {
        builds.remove(toKey(worktree));
    }

    /** The stop can take some seconds, so it does not hold the lock. */
    void stop(Path worktree) {
        RunningCommand build;
        synchronized (this) {
            build = builds.get(toKey(worktree));
        }
        if (build != null) {
            build.requestStop();
        }
    }

    /** A stop that fails, for example with a Docker that does not answer, does not stop the other builds. */
    void stopAll() {
        Map<Path, RunningCommand> allBuilds;
        synchronized (this) {
            refusesNewBuilds = true;
            allBuilds = Map.copyOf(builds);
        }
        allBuilds.forEach(RunningBuilds::tryToStop);
    }

    private static void tryToStop(Path worktree, RunningCommand build) {
        try {
            build.requestStop();
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The build in {0} did not stop: {1}", worktree,
                    exception.getMessage());
        }
    }

    private static Path toKey(Path worktree) {
        return worktree.toAbsolutePath().normalize();
    }
}
