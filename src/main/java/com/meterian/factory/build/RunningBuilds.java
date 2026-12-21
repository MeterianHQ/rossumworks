package com.meterian.factory.build;

import com.meterian.factory.environment.RunningCommand;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The builds that run now, one for each worktree. A stop ends the processes of the build. */
final class RunningBuilds {

    private final Map<Path, RunningCommand> builds = new HashMap<>();
    private boolean refusesNewBuilds;

    /** Returns false when the builds stop: the caller must then end the process. */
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

    synchronized boolean refusesNewBuilds() {
        return refusesNewBuilds;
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

    void stopAll() {
        List<RunningCommand> allBuilds;
        synchronized (this) {
            refusesNewBuilds = true;
            allBuilds = List.copyOf(builds.values());
        }
        allBuilds.forEach(RunningCommand::requestStop);
    }

    private static Path toKey(Path worktree) {
        return worktree.toAbsolutePath().normalize();
    }
}
